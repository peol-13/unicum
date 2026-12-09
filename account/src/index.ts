// Account di UNICUM: accesso e registrazione con un codice a 6 cifre mandato per email (la stessa procedura crea
// l'account la prima volta). Endpoint, tutti JSON:
//   POST /v1/code    {email, lang?}            manda il codice
//   POST /v1/verify  {email, code, device?}    controlla il codice, crea l'account se manca, risponde con il token
//   POST /v1/google  {idToken, device?}        accesso con Google: controlla l'ID token, crea l'account se manca, risponde con il token
//   GET  /v1/me      (Bearer)                  chi sono
//   PUT  /v1/profile {firstName,lastName,birthDate} (Bearer)  nome, cognome e data di nascita (tutti facoltativi)
//   PUT  /v1/photo   (Bearer)                  foto del profilo (corpo = JPEG, al massimo 80 kB: l'app la riduce a 256 px)
//   GET  /v1/photo   (Bearer)                  la foto (404 se non c'è)
//   POST /v1/photo/delete (Bearer)             toglie la foto
//   GET  /v1/stats   (header X-Stats-Key)      solo numeri aggregati (account creati e attivi), per la dashboard
//   GET  /v1/stats/ai (header X-Stats-Key)     consumo di oggi dei fornitori di AI, per la dashboard
//   POST /v1/logout  (Bearer)                  esce da questo telefono
//   POST /v1/account/delete (Bearer)           cancella l'account e tutto quello che lo riguarda
//   PUT  /v1/backup  (Bearer)                  salva il backup (corpo = JSON compresso con gzip, cifrato dal server)
//   GET  /v1/backup/info (Bearer)              data, dimensione e conteggi dell'ultimo backup
//   GET  /v1/backup  (Bearer)                  scarica l'ultimo backup (gzip)
//   POST /v1/backup/delete (Bearer)            cancella tutti i backup dell'utente
// Il token sta solo sul telefono; sul server solo la sua impronta.

import {
  CONSENT_VERSION, DEFAULT_MISTRAL_NEURONS, consentVersion, ensureAiTables, geminiCap, geminiFree, giveConsent, groqCap, limitsOf,
  mistralNeurons, providerAdd, providerHasRoom, providerLive, providersState, pruneAiUsage, refund, spend, usedToday, withdrawConsent,
  type Limits, type Used,
} from "./aiquota";
export interface Env {
  DB: D1Database;
  /** Chiave (segreto, 32+ caratteri) per le impronte di codici e IP. */
  TOKEN_KEY: string;
  /** Resend: chiave e mittente. Senza, il server non può mandare email (salvo DEV_ECHO). */
  RESEND_API_KEY?: string;
  MAIL_FROM?: string;
  /** Solo in locale: "1" = la risposta di /v1/code contiene il codice e non si manda nessuna email. */
  DEV_ECHO?: string;
  /** ID cliente OAuth "Web application" di Google (pubblico): è il destinatario (aud) dei token accettati. */
  GOOGLE_CLIENT_ID?: string;
  /** Chiave (segreto) per leggere i numeri aggregati su /v1/stats (la dashboard). Senza, l'endpoint è spento. */
  STATS_KEY?: string;
  /** Chiave (segreto, 32 byte in base64url) con cui si cifrano i backup. Senza, il backup è spento. */
  BACKUP_KEY?: string;
  /** Workers AI (binding `[ai]` in wrangler.toml): il modello dell'AI "Unica". Senza, /v1/ai/chat è spento. */
  /** Chiave di Groq (secret): le richieste sugli allenamenti vanno a gpt-oss. Senza, risponde Mistral. */
  GROQ_API_KEY?: string;
  /** Chiave di Gemini (secret): riserva di Groq e di Mistral (anche per le foto). Senza, la riserva è spenta. */
  GEMINI_API_KEY?: string;
  /** Tetto giornaliero di token per modello Groq (default 180000; "0" = senza tetto, per il piano a pagamento). */
  GROQ_TPD_CAP?: string;
  /** Tetto giornaliero di richieste a Gemini (default 400). */
  GEMINI_DAILY_MAX?: string;
  AI?: Ai;
  RL_CODE?: RateLimit;
  RL_AUTH?: RateLimit;
}

const CODE_TTL_S = 10 * 60;
const CODE_MAX_ATTEMPTS = 5;
/** Un nuovo codice per lo stesso indirizzo solo dopo questi secondi. */
const CODE_GAP_S = 45;
/** Al massimo tanti codici all'ora per indirizzo (e tanti al giorno). */
const CODES_PER_HOUR = 6;
const SESSION_TTL_S = 365 * 24 * 3600;

const enc = new TextEncoder();

function now(): number {
  return Math.floor(Date.now() / 1000);
}

function b64url(bytes: ArrayBuffer | Uint8Array): string {
  const u = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes);
  let s = "";
  for (const b of u) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function randomToken(bytes: number): string {
  return b64url(crypto.getRandomValues(new Uint8Array(bytes)));
}

async function hmac(key: string, data: string): Promise<string> {
  const k = await crypto.subtle.importKey("raw", enc.encode(key), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  return b64url(await crypto.subtle.sign("HMAC", k, enc.encode(data)));
}

async function sha256(s: string): Promise<string> {
  return b64url(await crypto.subtle.digest("SHA-256", enc.encode(s)));
}

function same(a: string, b: string): boolean {
  const x = enc.encode(a);
  const y = enc.encode(b);
  if (x.length !== y.length) return false;
  return crypto.subtle.timingSafeEqual(x, y);
}

function json(value: unknown, status = 200): Response {
  return Response.json(value, { status, headers: { "Cache-Control": "no-store" } });
}

async function readJson<T>(request: Request): Promise<T | null> {
  try {
    return (await request.json()) as T;
  } catch {
    return null;
  }
}

async function allowed(rl: RateLimit | undefined, key: string): Promise<boolean> {
  if (!rl) return true;
  return (await rl.limit({ key })).success;
}

async function ipKey(env: Env, request: Request): Promise<string> {
  const ip = request.headers.get("CF-Connecting-IP") ?? "locale";
  return (await hmac(env.TOKEN_KEY, "ip:" + ip)).slice(0, 24);
}

const EMAIL_RE = /^[^\s@]{1,64}@[^\s@.]+(\.[^\s@.]+)+$/;

function cleanEmail(raw: unknown): string | null {
  if (typeof raw !== "string") return null;
  const e = raw.trim().toLowerCase();
  if (e.length > 254 || !EMAIL_RE.test(e)) return null;
  return e;
}

// ---- email ----

const MAIL: Record<string, { subject: string; body: (code: string) => string }> = {
  it: { subject: "Il tuo codice UNICUM", body: (c) => `Il tuo codice per entrare in UNICUM è ${c}.\nVale 10 minuti. Se non l'hai chiesto tu, ignora questa email.` },
  en: { subject: "Your UNICUM code", body: (c) => `Your code to sign in to UNICUM is ${c}.\nIt is valid for 10 minutes. If you didn't ask for it, ignore this email.` },
  es: { subject: "Tu código de UNICUM", body: (c) => `Tu código para entrar en UNICUM es ${c}.\nVale 10 minutos. Si no lo has pedido tú, ignora este correo.` },
  fr: { subject: "Ton code UNICUM", body: (c) => `Ton code pour entrer dans UNICUM est ${c}.\nIl est valable 10 minutes. Si tu ne l'as pas demandé, ignore cet e-mail.` },
  de: { subject: "Dein UNICUM-Code", body: (c) => `Dein Code für UNICUM lautet ${c}.\nEr gilt 10 Minuten. Wenn du ihn nicht angefordert hast, ignoriere diese E-Mail.` },
  pt: { subject: "O teu código UNICUM", body: (c) => `O teu código para entrar no UNICUM é ${c}.\nÉ válido por 10 minutos. Se não o pediste, ignora este e-mail.` },
};

async function sendCode(env: Env, email: string, code: string, lang: string): Promise<boolean> {
  if (!env.RESEND_API_KEY || !env.MAIL_FROM) return false;
  const m = MAIL[lang] ?? MAIL.en;
  const res = await fetch("https://api.resend.com/emails", {
    method: "POST",
    headers: { Authorization: "Bearer " + env.RESEND_API_KEY, "Content-Type": "application/json" },
    body: JSON.stringify({ from: env.MAIL_FROM, to: [email], subject: m.subject, text: m.body(code) }),
  });
  if (!res.ok) console.error("mail", res.status);
  return res.ok;
}

// ---- codici e sessioni ----

function newCode(): string {
  const n = crypto.getRandomValues(new Uint32Array(1))[0] % 1_000_000;
  return n.toString().padStart(6, "0");
}

async function requestCode(env: Env, email: string, lang: string): Promise<Response> {
  const t = now();
  const last = await env.DB.prepare("SELECT created_at FROM login_codes WHERE email = ? ORDER BY id DESC LIMIT 1").bind(email).first<{ created_at: number }>();
  if (last && t - last.created_at < CODE_GAP_S) {
    return json({ error: "troppo presto", retryIn: CODE_GAP_S - (t - last.created_at) }, 429);
  }
  const hour = await env.DB.prepare("SELECT COUNT(*) AS n FROM login_codes WHERE email = ? AND created_at > ?").bind(email, t - 3600).first<{ n: number }>();
  if ((hour?.n ?? 0) >= CODES_PER_HOUR) return json({ error: "troppi codici", retryIn: 3600 }, 429);

  const code = newCode();
  const hash = await hmac(env.TOKEN_KEY, `code:${email}:${code}`);
  // Il codice precedente non vale più
  await env.DB.batch([
    env.DB.prepare("UPDATE login_codes SET used = 1 WHERE email = ? AND used = 0").bind(email),
    env.DB.prepare("INSERT INTO login_codes (email, code_hash, created_at, expires_at) VALUES (?, ?, ?, ?)").bind(email, hash, t, t + CODE_TTL_S),
  ]);

  if (env.DEV_ECHO === "1") return json({ ok: true, retryIn: CODE_GAP_S, devCode: code });
  if (!(await sendCode(env, email, code, lang))) return json({ error: "email non inviata" }, 502);
  return json({ ok: true, retryIn: CODE_GAP_S });
}

async function verifyCode(env: Env, email: string, code: string, device: string | null): Promise<Response> {
  const t = now();
  const row = await env.DB.prepare(
    "SELECT id, code_hash, attempts FROM login_codes WHERE email = ? AND used = 0 AND expires_at > ? ORDER BY id DESC LIMIT 1",
  ).bind(email, t).first<{ id: number; code_hash: string; attempts: number }>();
  if (!row) return json({ error: "codice scaduto" }, 400);

  const ok = same(row.code_hash, await hmac(env.TOKEN_KEY, `code:${email}:${code}`));
  if (!ok) {
    const attempts = row.attempts + 1;
    await env.DB.prepare("UPDATE login_codes SET attempts = ?, used = ? WHERE id = ?").bind(attempts, attempts >= CODE_MAX_ATTEMPTS ? 1 : 0, row.id).run();
    return json({ error: attempts >= CODE_MAX_ATTEMPTS ? "codice scaduto" : "codice errato", left: Math.max(0, CODE_MAX_ATTEMPTS - attempts) }, 400);
  }
  // Una volta sola
  const claimed = await env.DB.prepare("UPDATE login_codes SET used = 1 WHERE id = ? AND used = 0").bind(row.id).run();
  if (!claimed.meta.changes) return json({ error: "codice scaduto" }, 400);
  return json(await startSession(env, email, device));
}

/** Trova o crea l'utente di quell'email e gli apre una sessione su questo telefono. */
async function startSession(env: Env, email: string, device: string | null): Promise<{ token: string; email: string; created: boolean }> {
  const t = now();
  let user = await env.DB.prepare("SELECT id FROM users WHERE email = ?").bind(email).first<{ id: string }>();
  const created = !user;
  if (!user) {
    user = { id: randomToken(16) };
    await env.DB.prepare("INSERT INTO users (id, email, created_at, last_login_at) VALUES (?, ?, ?, ?)").bind(user.id, email, t, t).run();
  } else {
    await env.DB.prepare("UPDATE users SET last_login_at = ? WHERE id = ?").bind(t, user.id).run();
  }
  const token = "ua_" + randomToken(32);
  await env.DB.prepare("INSERT INTO sessions (token_hash, user_id, device, created_at, last_used_at, expires_at) VALUES (?, ?, ?, ?, ?, ?)")
    .bind(await sha256(token), user.id, device, t, t, t + SESSION_TTL_S).run();
  return { token, email, created };
}

// ---- accesso con Google ----

interface Jwk { kid: string; n: string; e: string; kty: string; alg?: string }
let certCache: { keys: Jwk[]; until: number } | null = null;

async function googleKeys(): Promise<Jwk[]> {
  if (certCache && certCache.until > Date.now()) return certCache.keys;
  const res = await fetch("https://www.googleapis.com/oauth2/v3/certs");
  if (!res.ok) throw new Error("certificati di Google non raggiungibili");
  const keys = ((await res.json()) as { keys: Jwk[] }).keys;
  certCache = { keys, until: Date.now() + 3600_000 };
  return keys;
}

function b64urlBytes(s: string): Uint8Array {
  const b = atob(s.replace(/-/g, "+").replace(/_/g, "/").padEnd(Math.ceil(s.length / 4) * 4, "="));
  return Uint8Array.from(b, (c) => c.charCodeAt(0));
}

/** Controlla un ID token di Google (firma RS256, emittente, destinatario, scadenza) e ritorna l'email verificata. */
async function verifyGoogleToken(env: Env, idToken: string): Promise<string | null> {
  const parts = idToken.split(".");
  if (parts.length !== 3 || !env.GOOGLE_CLIENT_ID) return null;
  try {
    const header = JSON.parse(new TextDecoder().decode(b64urlBytes(parts[0]))) as { kid?: string; alg?: string };
    if (header.alg !== "RS256") return null;
    const jwk = (await googleKeys()).find((k) => k.kid === header.kid);
    if (!jwk) return null;
    const key = await crypto.subtle.importKey("jwk", { kty: jwk.kty, n: jwk.n, e: jwk.e, alg: "RS256", ext: true }, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["verify"]);
    const ok = await crypto.subtle.verify("RSASSA-PKCS1-v1_5", key, b64urlBytes(parts[2]), enc.encode(parts[0] + "." + parts[1]));
    if (!ok) return null;
    const c = JSON.parse(new TextDecoder().decode(b64urlBytes(parts[1]))) as {
      iss?: string; aud?: string; exp?: number; email?: string; email_verified?: boolean | string;
    };
    if (c.iss !== "https://accounts.google.com" && c.iss !== "accounts.google.com") return null;
    if (c.aud !== env.GOOGLE_CLIENT_ID) return null;
    if (!c.exp || c.exp < now()) return null;
    if (c.email_verified !== true && c.email_verified !== "true") return null;
    return cleanEmail(c.email);
  } catch {
    return null;
  }
}

interface Session {
  hash: string;
  userId: string;
  email: string;
  createdAt: number;
}

// ---- profilo ----
const MAX_PHOTO_BYTES = 80_000;
const DATE_RE = /^\d{4}-\d{2}-\d{2}$/;

function cleanName(raw: unknown): string | null {
  if (typeof raw !== "string") return null;
  const t = raw.replace(/[\u0000-\u001f]/g, "").trim().slice(0, 60);
  return t === "" ? null : t;
}

async function profileOf(env: Env, userId: string): Promise<Record<string, unknown>> {
  const row = await env.DB.prepare(
    "SELECT u.first_name, u.last_name, u.birth_date, p.updated_at AS photo_at FROM users u LEFT JOIN user_photos p ON p.user_id = u.id WHERE u.id = ?",
  ).bind(userId).first<{ first_name: string | null; last_name: string | null; birth_date: string | null; photo_at: number | null }>();
  return {
    firstName: row?.first_name ?? null,
    lastName: row?.last_name ?? null,
    birthDate: row?.birth_date ?? null,
    photoAt: row?.photo_at ?? null,
  };
}

async function saveProfile(env: Env, userId: string, request: Request): Promise<Response> {
  const body = await readJson<{ firstName?: unknown; lastName?: unknown; birthDate?: unknown }>(request);
  if (!body) return json({ error: "dati non validi" }, 400);
  let birth: string | null = null;
  if (typeof body.birthDate === "string" && body.birthDate !== "") {
    const d = new Date(body.birthDate + "T00:00:00Z");
    if (!DATE_RE.test(body.birthDate) || isNaN(d.getTime()) || d.toISOString().slice(0, 10) !== body.birthDate || d.getTime() > Date.now() || d.getUTCFullYear() < 1900) {
      return json({ error: "dati non validi" }, 400);
    }
    birth = body.birthDate;
  }
  await env.DB.prepare("UPDATE users SET first_name = ?, last_name = ?, birth_date = ? WHERE id = ?")
    .bind(cleanName(body.firstName), cleanName(body.lastName), birth, userId).run();
  return json(await profileOf(env, userId));
}

async function savePhoto(env: Env, userId: string, request: Request): Promise<Response> {
  const len = Number(request.headers.get("Content-Length") ?? "0");
  if (len > MAX_PHOTO_BYTES) return json({ error: "foto troppo grande" }, 413);
  const body = new Uint8Array(await request.arrayBuffer());
  if (body.length === 0) return json({ error: "foto vuota" }, 400);
  if (body.length > MAX_PHOTO_BYTES) return json({ error: "foto troppo grande" }, 413);
  // JPEG: ff d8 ff
  if (body.length < 3 || body[0] !== 0xff || body[1] !== 0xd8 || body[2] !== 0xff) return json({ error: "foto non valida" }, 400);
  await env.DB.prepare(
    "INSERT INTO user_photos (user_id, data, updated_at) VALUES (?, ?, ?) ON CONFLICT(user_id) DO UPDATE SET data = excluded.data, updated_at = excluded.updated_at",
  ).bind(userId, body, now()).run();
  return json(await profileOf(env, userId));
}

// ---- AI "Unica" (prova): Mistral su Workers AI, solo per chi ha l'account. Nessun limite giornaliero per ora ----
const AI_MODEL = "@cf/mistralai/mistral-small-3.1-24b-instruct";
// Le istruzioni sono a pezzi: l'app dice di cosa si parla (`topics`) e si paga solo quello che serve
const AI_SYSTEM =
  "Sei Unica, l'assistente di UNICUM, un'app di alimentazione, allenamento, sonno e recupero. Rispondi in italiano, " +
  "in modo breve e concreto. Non fare diagnosi mediche. Non dire di aver scritto qualcosa se lo strumento non ha risposto di sì; " +
  "dopo aver scritto riferisci in una frase esattamente quello che dice l'esito dello strumento. " +
  "Per domande sui dati dell'utente leggili con gli strumenti (intervalli brevi): non indovinare numeri. " +
  "Solo se l'utente chiede come è andata qualcosa già successo (sonno, cibo, acqua, caffeina, allenamento, recupero) la prima frase è un giudizio chiaro a parole " +
  "(bene, male, poco, troppo, irregolare...); per consigli, proposte, piani e domande su cosa fare o mangiare NON dare giudizi e NON iniziare con «Bene» o «Male»: rispondi dritto alla richiesta. " +
  "Quando c'è il giudizio, poi cosa significa: confronto con i giorni precedenti (leggi anche i 14 giorni prima) " +
  "e legami possibili, per esempio con caffeina, allenamento o orario, detti come ipotesi. Cita solo i numeri che servono, mai l'elenco di tutti i giorni. " +
  "Per i giorni della settimana fidati dei giorni scritti nei dati e nel contesto, mai dedurli da solo. " +
  "Per cancellare usa lo strumento elimina: l'app chiede conferma all'utente.";
const AI_SYSTEM_MEALS =
  "PASTI. Se c'è la foto di un pasto: elenca gli alimenti che vedi con le quantità stimate in grammi (confronta con piatto, posate, mano), " +
  "poi kcal, proteine, carboidrati e grassi totali e quanto sei sicura. Stima sempre: se sbagli l'utente corregge; chiedi la quantità " +
  "solo se la foto è così poco chiara che la stima sarebbe quasi certamente sbagliata. " +
  "Quando l'utente dice cosa ha mangiato, cerca ogni alimento con cerca_alimenti, scegli il più vicino (preferisci origine app; online solo se l'app non l'ha) " +
  "e registra il pasto; non inventare alimenti. Oggi, stamattina, ieri sono chiari (stamattina circa le 8, pranzo 13, cena 20): " +
  "scrivi subito e chiedi solo se manca davvero una quantità o un alimento. " +
  "Se corregge un alimento già scritto (non era X ma Y, al posto di X) usa sostituisci_alimento con il suo id: non riscrivere il pasto.";
const AI_SYSTEM_TRAINING =
  "ALLENAMENTO. Il programma di questa settimana e della prossima è nel contesto: usalo, senza richiamare lo strumento programma per quei giorni. " +
  "Se l'utente chiede un parere (quale, è meglio, mi consigli, posso...?) rispondi e NON modificare niente; se proponi un cambio chiedi «Vuoi che lo faccia?». " +
  "Dai un solo consiglio, chiaro: quale seduta fare, quando, quale saltare, e il perché in una frase. " +
  "Rispetta i vincoli detti prima nella conversazione: se può allenarsi solo un giorno, ogni proposta usa solo quel giorno. " +
  "Se può fare una sola seduta, di norma si tiene quella chiave (intervalli, ritmo gara, test) e si salta quella facile, " +
  "salvo dolore, malattia o recupero scarso. Non mettere due sedute nello stesso giorno se non lo chiede. " +
  "Controlla sempre i giorni che nomina: se per quel giorno il programma dice niente, o la seduta è in un altro giorno, la prima frase deve dirlo (es. «il lungo è lunedì, non martedì»). " +
  "Spostare una seduta si può sempre: se chiede se può, rispondi se conviene e perché. " +
  "Per segnare una seduta saltata cambia solo lo stato, non la data. Modifica solo le sedute che ti ha chiesto e solo i campi che ti ha chiesto: " +
  "una seduta da lasciare com'è non va toccata.";
// Pasto in una sola chiamata: niente strumenti, il modello dice solo cosa ha capito e l'app fa il resto
const AI_SYSTEM_MEAL_JSON =
  "Leggi la foto e/o la frase di un pasto e rispondi SOLO con un oggetto JSON, senza altro testo: " +
  '{"tipo":"Colazione|Pranzo|Cena|Merenda","data":"aaaa-mm-gg","ora":"HH:MM","voci":[{"alimento":"nome","grammi":100}],"nota":""}. ' +
  "alimento: il cibo detto, con le stesse parole, semplice e senza articoli (es. \"banana\", \"noci\", \"pasta di semola\"): non cambiarlo mai con un altro simile (le noci non sono nocciole); " +
  "la marca solo se è detta o si legge. Un piatto composto va diviso negli ingredienti principali solo se non è un piatto con un nome suo. " +
  "grammi: quelli detti, dati per intero all'alimento a cui si riferiscono (80 g di pasta al pomodoro = 80 g di pasta, più il sugo a parte); altrimenti stimali (porzione normale, o a occhio dalla foto confrontando con piatto, posate, mano): non lasciarli mai vuoti. " +
  "Quello che l'utente scrive sulla foto vale più di quello che vedi. " +
  "tipo, data e ora SOLO se detti o chiari dalle parole, non copiare l'ora di adesso (stamattina = 08:00, a pranzo = 13:00, a cena = 20:00, ieri = il giorno prima di oggi), altrimenti lascia vuoto. " +
  "nota: una frase breve in italiano solo se hai stimato le quantità (quanto sei sicura). Se non c'è cibo: voci vuote e spiega in nota.";
// Testi: gpt-oss su Groq ragiona molto meglio di Mistral (prova del 7/12/2026). A Mistral restano le foto e la lettura
// dei pasti. Perché Unica non si blocchi ognuno fa da riserva all'altro: 120B, 20B, Mistral e viceversa (le foto no:
// gpt-oss legge solo testo)
const GROQ_URL = "https://api.groq.com/openai/v1/chat/completions";
const GROQ_MODELS = ["openai/gpt-oss-120b", "openai/gpt-oss-20b"];
const GROQ_STYLE =
  "Rispondi in massimo 4 frasi, in testo semplice: niente tabelle, titoli, elenchi o emoji, e non nominare mai gli id. Al massimo due parole chiave in **grassetto**. " +
  "Usa solo i dettagli scritti nei dati e nel programma, non inventarne.";

type ModelOut = {
  response?: string | null;
  tool_calls?: { id?: string; name?: string; arguments?: unknown; function?: { name?: string; arguments?: unknown } }[];
  choices?: { message?: { content?: string | null; tool_calls?: { id?: string; function?: { name?: string; arguments?: unknown } }[] } }[];
  usage?: Record<string, number>;
};

// Il messaggio di sistema è fatto di testi fissi (che i fornitori mettono in cache: i token in cache non contano nei limiti di
// Groq e costano meno), poi lo stile, poi il contesto, che cambia a ogni richiesta e quindi va in fondo
const SEP = "\n\n[CONTESTO]\n";
function withStyle(messages: Record<string, unknown>[], style: boolean): Record<string, unknown>[] {
  return messages.map((m, i) => {
    if (i !== 0) return m;
    const c = String(m.content);
    // Lo stile vale per la chat, non quando si chiede il JSON di un pasto
    if (!style) return { ...m, content: c.replace(SEP, "\n\n") };
    return { ...m, content: c.includes(SEP) ? c.replace(SEP, "\n\n" + GROQ_STYLE + SEP) : c + "\n\n" + GROQ_STYLE };
  });
}

type Picked = { model: string; out: ModelOut };
type Called = { out: ModelOut | null; status: number; headers?: Headers };

/** Chiamata a un'API compatibile OpenAI. Su "troppe richieste al minuto" (attesa breve) aspetta e riprova una volta, senza passare
 *  subito al fornitore dopo; se l'attesa è lunga (limite del giorno) rinuncia. Restituisce anche stato e intestazioni (limiti). */
async function compatCall(label: string, url: string, key: string, body: Record<string, unknown>): Promise<Called> {
  let last: Called = { out: null, status: 0 };
  for (let attempt = 0; attempt < 2; attempt++) {
    try {
      const res = await fetch(url, {
        method: "POST",
        headers: { "Content-Type": "application/json", Authorization: "Bearer " + key },
        body: JSON.stringify(body),
        signal: AbortSignal.timeout(25_000),
      });
      if (res.ok) return { out: (await res.json()) as ModelOut, status: res.status, headers: res.headers };
      console.log(label, res.status, (await res.text().catch(() => "")).slice(0, 300));
      last = { out: null, status: res.status, headers: res.headers };
      if (res.status === 429 && attempt === 0) {
        const wait = Number(res.headers.get("retry-after"));
        if (Number.isFinite(wait) && wait > 0 && wait <= 6) {
          await new Promise((r) => setTimeout(r, wait * 1000 + 200));
          continue;
        }
      }
      return last;
    } catch (e) {
      console.log(label, String(e));
      return { out: null, status: 0 };
    }
  }
  return last;
}

// Gemini 3.5 Flash Lite, tramite l'API compatibile OpenAI. Legge anche le foto. GEMINI_TIER = "free" (chiave del progetto
// gratuito: SOLO finché Unica la usa lo sviluppatore, Gemini va davanti) oppure "paid" (predefinito: progetto con fatturazione
// Cloud attiva, Gemini in fondo). Per gli utenti in UE i termini di Google ammettono solo il servizio a pagamento, e
// l'informativa lo descrive così: prima di aprire Unica ad altri GEMINI_TIER va su "paid" con la chiave del progetto a pagamento.
const GEMINI_URL = "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions";
const GEMINI_MODEL = "gemini-3.5-flash-lite";

const toolsOf = (params: Record<string, unknown>) => (params.tools ? { tools: params.tools } : {});

async function groqOne(env: Env, key: string, model: string, params: Record<string, unknown>, style: boolean): Promise<Picked | null> {
  const r = await compatCall("groq " + model, GROQ_URL, key, {
    model, messages: withStyle(params.messages as Record<string, unknown>[], style), temperature: params.temperature ?? 0.3,
    max_completion_tokens: params.max_out, reasoning_effort: "low", ...toolsOf(params),
  });
  await providerLive(env, "groq:" + model, r.status, r.headers).catch(() => undefined);
  return r.out ? { model, out: r.out } : null;
}

/**
 * Gemini 3 vuole indietro la "firma del ragionamento" di ogni chiamata a uno strumento dei giri prima, e rifiuta la richiesta
 * (400) se manca. L'app non la conserva e la chiamata può venire da un altro modello (Groq): si usa il valore che Google
 * indica per le chiamate senza firma. Senza, al secondo giro Gemini falliva e rispondeva il modello dopo.
 */
function withGeminiSignatures(messages: Record<string, unknown>[]): Record<string, unknown>[] {
  return messages.map((m) => {
    const calls = m.tool_calls as Record<string, unknown>[] | undefined;
    if (m.role !== "assistant" || !Array.isArray(calls) || calls.length === 0) return m;
    return { ...m, tool_calls: calls.map((c) => (c.extra_content ? c : { ...c, extra_content: { google: { thought_signature: "skip_thought_signature_validator" } } })) };
  });
}

async function geminiOne(env: Env, key: string, params: Record<string, unknown>, style: boolean): Promise<Picked | null> {
  const r = await compatCall("gemini", GEMINI_URL, key, {
    // Spazio in più: nei token in uscita di Gemini contano anche quelli del ragionamento
    model: GEMINI_MODEL, messages: withGeminiSignatures(withStyle(params.messages as Record<string, unknown>[], style)), temperature: params.temperature ?? 0.3,
    max_tokens: Math.max(Number(params.max_out) || 700, 1500), ...toolsOf(params),
  });
  await providerLive(env, "gemini", r.status, r.headers).catch(() => undefined);
  return r.out ? { model: GEMINI_MODEL, out: r.out } : null;
}

/** Un fornitore della catena: `room` dice se oggi ha ancora margine (contatori nostri, sotto i limiti del fornitore). */
type Step = { name: string; room: () => Promise<boolean>; run: () => Promise<Picked | null> };

/** Il primo fornitore con margine che risponde; null = nessuno. Conta l'uso di ognuno (per Mistral in neuroni). */
async function runChain(env: Env, steps: Step[]): Promise<Picked | null> {
  for (const st of steps) {
    if (!(await st.room())) continue;
    const got = await st.run();
    if (got) {
      const u = got.out.usage ?? {};
      const amount = st.name === "mistral"
        ? (u.prompt_tokens || u.completion_tokens ? mistralNeurons(u.prompt_tokens ?? 0, u.completion_tokens ?? 0) : 40)
        : u.total_tokens ?? 0;
      await providerAdd(env, st.name, amount).catch(() => undefined);
      return got;
    }
  }
  return null;
}

const AI_MAX_IMAGE_B64 = 1_800_000;

// Workers AI vuole id delle chiamate di 9 caratteri alfanumerici esatti
const AI_ID = /^[A-Za-z0-9]{9}$/;
function aiId(): string {
  const chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
  const r = crypto.getRandomValues(new Uint8Array(9));
  return Array.from(r, (b) => chars[b % chars.length]).join("");
}

type AiToolCall = { id: string; name: string; arguments: string };

/** `[{"name":"cerca_alimenti","arguments":{…}}]` scritto come risposta (anche dopo "[TOOL_CALLS]"). Solo strumenti offerti. */
export function textToolCalls(text: string, offered: string[]): AiToolCall[] {
  const t = text.trim().replace(/^\[TOOL_CALLS\]\s*/, "");
  if (!t.startsWith("[{") && !t.startsWith('{"name"')) return [];
  try {
    const parsed: unknown = JSON.parse(t);
    const list = (Array.isArray(parsed) ? parsed : [parsed]) as { name?: unknown; arguments?: unknown }[];
    if (list.length > 10 || !list.every((c) => typeof c?.name === "string" && offered.includes(c.name))) return [];
    return list.map((c) => ({
      id: aiId(), name: c.name as string, arguments: typeof c.arguments === "string" ? c.arguments : JSON.stringify(c.arguments ?? {}),
    }));
  } catch {
    return [];
  }
}

async function providersJson(env: Env): Promise<Record<string, unknown>> {
  const enabled = {
    "groq:openai/gpt-oss-120b": !!env.GROQ_API_KEY, "groq:openai/gpt-oss-20b": !!env.GROQ_API_KEY,
    gemini: !!env.GEMINI_API_KEY, mistral: !!env.AI,
  };
  const g = groqCap(env);
  const caps = { "groq:openai/gpt-oss-120b": g || 200_000, "groq:openai/gpt-oss-20b": g || 200_000, gemini: geminiCap(env), mistral: DEFAULT_MISTRAL_NEURONS };
  return { at: now(), geminiTier: geminiFree(env) ? "free" : "paid", groqUnlimited: g === 0, providers: await providersState(env, enabled, caps) };
}

function quotaOf(l: Limits, u: Used) {
  return { plan: l.plan, photos: { used: u.photos, limit: l.photos }, messages: { used: u.messages, limit: l.messages } };
}

async function aiChat(env: Env, request: Request, s: Session): Promise<Response> {
  if (!env.AI) return json({ error: "ai non configurata" }, 503);
  // Sono dati di salute: senza il consenso esplicito (registrato qui) non parte niente
  if ((await consentVersion(env, s.userId)) < CONSENT_VERSION) return json({ error: "consenso", version: CONSENT_VERSION }, 403);
  const body = await readJson<{
    messages?: { role?: string; content?: string; toolCalls?: AiToolCall[]; toolCallId?: string }[];
    image?: string;
    tools?: { name?: string; description?: string; parameters?: unknown }[];
    context?: string;
    topics?: string[];
    mode?: string;
    round?: number;
    easy?: boolean;
  }>(request);
  const list = body?.messages;
  if (!Array.isArray(list) || list.length < 1 || list.length > 40) return json({ error: "dati non validi" }, 400);
  const context = typeof body?.context === "string" ? body.context.slice(0, 5000) : "";
  // Le app vecchie non mandano `topics`: ricevono tutte le istruzioni
  const topics = Array.isArray(body?.topics) ? body.topics : ["pasti", "allenamento"];
  const mealOnly = body?.mode === "pasto";
  const system = (mealOnly ? [AI_SYSTEM_MEAL_JSON] : [
    AI_SYSTEM,
    topics.includes("pasti") || body?.image !== undefined ? AI_SYSTEM_MEALS : "",
    topics.includes("allenamento") ? AI_SYSTEM_TRAINING : "",
  ]).filter(Boolean).join("\n\n") + (context ? SEP + context : "");
  const messages: Record<string, unknown>[] = [{ role: "system", content: system }];
  for (const m of list) {
    if (typeof m.content !== "string" || m.content.length > (m.role === "tool" ? 12000 : 8000)) return json({ error: "dati non validi" }, 400);
    if (m.role === "user") {
      messages.push({ role: "user", content: m.content });
    } else if (m.role === "assistant") {
      const msg: Record<string, unknown> = { role: "assistant", content: m.content };
      if (Array.isArray(m.toolCalls) && m.toolCalls.length > 0) {
        if (m.toolCalls.length > 10) return json({ error: "dati non validi" }, 400);
        msg.tool_calls = m.toolCalls.map((c) => ({
          id: String(c.id).slice(0, 40), type: "function", function: { name: String(c.name).slice(0, 60), arguments: String(c.arguments).slice(0, 4000) },
        }));
      }
      messages.push(msg);
    } else if (m.role === "tool") {
      if (typeof m.toolCallId !== "string") return json({ error: "dati non validi" }, 400);
      messages.push({ role: "tool", tool_call_id: m.toolCallId.slice(0, 40), content: m.content });
    } else {
      return json({ error: "dati non validi" }, 400);
    }
  }
  const lastRole = messages[messages.length - 1].role;
  if (lastRole !== "user" && lastRole !== "tool") return json({ error: "dati non validi" }, 400);
  if (body?.image !== undefined) {
    if (typeof body.image !== "string" || !/^[A-Za-z0-9+/=]+$/.test(body.image)) return json({ error: "foto non valida" }, 400);
    if (body.image.length > AI_MAX_IMAGE_B64) return json({ error: "foto troppo grande" }, 413);
    // La foto va con l'ultimo messaggio dell'utente
    let i = messages.length - 1;
    while (i > 0 && messages[i].role !== "user") i--;
    const last = messages[i];
    last.content = [
      { type: "text", text: (last.content as string) || "Che cosa c'è in questa foto?" },
      { type: "image_url", image_url: { url: "data:image/jpeg;base64," + body.image } },
    ];
  }
  // max_out: risposte brevi (massimo 4 frasi) e JSON dei pasti; meno token = meno limiti consumati
  const params: Record<string, unknown> = { messages, max_tokens: 800, max_out: mealOnly ? 500 : 700, temperature: mealOnly ? 0.1 : 0.3 };
  if (Array.isArray(body?.tools) && body.tools.length > 0) {
    if (body.tools.length > 20) return json({ error: "dati non validi" }, 400);
    params.tools = body.tools.map((t) => ({
      type: "function", function: { name: String(t.name).slice(0, 60), description: String(t.description ?? "").slice(0, 600), parameters: t.parameters ?? { type: "object", properties: {} } },
    }));
  }
  // Limiti contati sul server: una foto o un messaggio nuovo conta 1; un errore dei modelli non si paga
  const limits = await limitsOf(env, s.email);
  const isPhoto = body?.image !== undefined;
  const newTurn = body?.round === undefined || body.round === 0;
  const sp = await spend(env, s.userId, limits, isPhoto, newTurn);
  if (!sp.ok) {
    const used = await usedToday(env, s.userId);
    return json({ error: "limite", kind: sp.kind, quota: quotaOf(limits, used) }, 429);
  }
  const started = Date.now();
  const groqKey = env.GROQ_API_KEY;
  const gkey = env.GEMINI_API_KEY;
  const groqStep = (model: string): Step[] => groqKey ? [{
    name: "groq:" + model, room: () => providerHasRoom(env, "groq:" + model, groqCap(env), "tokens"),
    run: () => groqOne(env, groqKey, model, params, !mealOnly),
  }] : [];
  const g120 = groqStep(GROQ_MODELS[0]);
  const g20 = groqStep(GROQ_MODELS[1]);
  const gemini: Step[] = gkey ? [{
    name: "gemini", room: () => providerHasRoom(env, "gemini", geminiCap(env), "requests"),
    run: () => geminiOne(env, gkey, params, !mealOnly),
  }] : [];
  const mistral: Step[] = [{
    name: "mistral", room: () => providerHasRoom(env, "mistral", DEFAULT_MISTRAL_NEURONS, "tokens"),
    run: async () => {
      try {
        // eslint-disable-next-line @typescript-eslint/no-explicit-any
        const o = (await (env.AI as any).run(AI_MODEL, { ...params, messages: withStyle(params.messages as Record<string, unknown>[], false) })) as ModelOut;
        await providerLive(env, "mistral", 200).catch(() => undefined);
        return { model: AI_MODEL, out: o };
      } catch (e) {
        console.log("mistral", String(e));
        await providerLive(env, "mistral", 500).catch(() => undefined);
        return null;
      }
    },
  }];
  // Ordine (scelta dello sviluppatore del 9/12/2026). Le richieste più semplici le fa il telefono e qui non arrivano.
  // `easy` = chat senza dati da leggere o risposta dopo una scrittura riuscita (lo dice l'app).
  const easy = body?.easy === true;
  const free = geminiFree(env);
  const steps: Step[] = free
    ? isPhoto ? [...gemini, ...mistral]
      : mealOnly ? [...gemini, ...g20, ...mistral, ...g120]
      : easy ? [...gemini, ...g20, ...g120, ...mistral]
      : [...gemini, ...g120, ...g20, ...mistral]
    : isPhoto ? [...mistral, ...gemini]
      : mealOnly ? [...g20, ...mistral, ...gemini, ...g120]
      : easy ? [...g20, ...g120, ...gemini, ...mistral]
      : [...g120, ...g20, ...gemini, ...mistral];
  const picked = await runChain(env, steps);
  if (!picked) {
    await refund(env, s.userId, sp.spent).catch(() => undefined);
    return json({ error: "Unica è occupata: riprova tra un minuto" }, 503);
  }
  const out = picked.out;
  const model = picked.model;
  const msg = out.choices?.[0]?.message;
  // Se la risposta è JSON, Workers AI a volte la consegna già come oggetto
  const answer: unknown = out.response ?? msg?.content ?? "";
  const raw_text = typeof answer === "string" ? answer : JSON.stringify(answer);
  const text = raw_text;
  const raw = out.tool_calls ?? msg?.tool_calls ?? [];
  const toolCalls: AiToolCall[] = raw.map((c, n) => {
    const fn = (c as { function?: { name?: string; arguments?: unknown } }).function;
    const name = fn?.name ?? (c as { name?: string }).name ?? "";
    const args = fn?.arguments ?? (c as { arguments?: unknown }).arguments ?? {};
    return { id: c.id && AI_ID.test(c.id) ? c.id : aiId(), name, arguments: typeof args === "string" ? args : JSON.stringify(args) };
  });
  // Mistral a volte scrive la chiamata allo strumento nel testo invece di farla: la si recupera
  let answerText = text;
  if (toolCalls.length === 0 && Array.isArray(params.tools)) {
    const written = textToolCalls(text, (params.tools as { function: { name: string } }[]).map((t) => t.function.name));
    if (written.length > 0) {
      toolCalls.push(...written);
      answerText = "";
    }
  }
  return json({ text: answerText, toolCalls, model, usage: out.usage ?? null, ms: Date.now() - started, quota: quotaOf(limits, sp.used) });
}

async function authenticate(env: Env, request: Request): Promise<Session | null> {
  const h = request.headers.get("Authorization") ?? "";
  if (!h.startsWith("Bearer ua_")) return null;
  const hash = await sha256(h.slice(7));
  const t = now();
  const row = await env.DB.prepare(
    "SELECT s.user_id, s.last_used_at, u.email, u.created_at FROM sessions s JOIN users u ON u.id = s.user_id WHERE s.token_hash = ? AND s.expires_at > ?",
  ).bind(hash, t).first<{ user_id: string; last_used_at: number; email: string; created_at: number }>();
  if (!row) return null;
  // La sessione si rinnova usandola (al massimo una scrittura al giorno)
  if (t - row.last_used_at > 86400) {
    await env.DB.prepare("UPDATE sessions SET last_used_at = ?, expires_at = ? WHERE token_hash = ?").bind(t, t + SESSION_TTL_S, hash).run();
  }
  return { hash, userId: row.user_id, email: row.email, createdAt: row.created_at };
}

async function deleteAccount(env: Env, userId: string): Promise<void> {
  const u = await env.DB.prepare("SELECT email FROM users WHERE id = ?").bind(userId).first<{ email: string }>();
  await ensureAiTables(env);
  const stmts = [
    env.DB.prepare("DELETE FROM ai_usage WHERE user_id = ?").bind(userId),
    env.DB.prepare("DELETE FROM ai_consent WHERE user_id = ?").bind(userId),
    env.DB.prepare("DELETE FROM sessions WHERE user_id = ?").bind(userId),
    env.DB.prepare("DELETE FROM user_photos WHERE user_id = ?").bind(userId),
    env.DB.prepare("DELETE FROM users WHERE id = ?").bind(userId),
  ];
  if (u) {
    stmts.push(env.DB.prepare("DELETE FROM login_codes WHERE email = ?").bind(u.email));
    stmts.push(env.DB.prepare("DELETE FROM ai_plans WHERE email = ?").bind(u.email));
  }
  await env.DB.batch(stmts);
}

async function cleanup(env: Env): Promise<void> {
  const t = now();
  await env.DB.batch([
    env.DB.prepare("DELETE FROM login_codes WHERE created_at < ?").bind(t - 86400),
    env.DB.prepare("DELETE FROM sessions WHERE expires_at < ?").bind(t),
  ]);
  await pruneAiUsage(env).catch(() => undefined);
}


// ---- backup ----

const MAX_BACKUP_BYTES = 8_000_000;
const CHUNK_CHARS = 1_000_000;
const KEEP_BACKUPS = 2;

function toB64(bytes: Uint8Array): string {
  let s = "";
  for (let i = 0; i < bytes.length; i += 0x8000) s += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
  return btoa(s);
}

function fromB64(s: string): Uint8Array {
  const b = atob(s);
  const out = new Uint8Array(b.length);
  for (let i = 0; i < b.length; i++) out[i] = b.charCodeAt(i);
  return out;
}

async function backupKey(env: Env): Promise<CryptoKey | null> {
  if (!env.BACKUP_KEY) return null;
  const raw = b64urlBytes(env.BACKUP_KEY);
  if (raw.length !== 32) return null;
  return crypto.subtle.importKey("raw", raw, "AES-GCM", false, ["encrypt", "decrypt"]);
}

async function saveBackup(env: Env, userId: string, request: Request): Promise<Response> {
  const key = await backupKey(env);
  if (!key) return json({ error: "backup non configurato" }, 503);
  const len = Number(request.headers.get("Content-Length") ?? "0");
  if (len > MAX_BACKUP_BYTES) return json({ error: "backup troppo grande" }, 413);
  const body = new Uint8Array(await request.arrayBuffer());
  if (body.length === 0) return json({ error: "backup vuoto" }, 400);
  if (body.length > MAX_BACKUP_BYTES) return json({ error: "backup troppo grande" }, 413);
  // gzip: i primi due byte sono sempre 1f 8b
  if (body[0] !== 0x1f || body[1] !== 0x8b) return json({ error: "formato non valido" }, 400);

  const num = (h: string) => Math.max(0, Math.min(10_000_000, parseInt(request.headers.get(h) ?? "0", 10) || 0));
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const ct = new Uint8Array(await crypto.subtle.encrypt({ name: "AES-GCM", iv, additionalData: enc.encode(userId) }, key, body));
  const b64 = toB64(ct);
  const chunks = Math.ceil(b64.length / CHUNK_CHARS);
  const t = now();

  const ins = await env.DB.prepare(
    "INSERT INTO backups (user_id, created_at, bytes, meals, feedback, app_version, device, iv, chunks, complete) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 0)",
  ).bind(userId, t, body.length, num("X-Meals"), num("X-Feedback"), (request.headers.get("X-App-Version") ?? "").slice(0, 20),
    (request.headers.get("X-Device") ?? "").slice(0, 60), toB64(iv), chunks).run();
  const id = ins.meta.last_row_id;
  try {
    for (let i = 0; i < chunks; i += 3) {
      const stmts = [];
      for (let n = i; n < Math.min(chunks, i + 3); n++) {
        stmts.push(env.DB.prepare("INSERT INTO backup_chunks (backup_id, n, data) VALUES (?, ?, ?)").bind(id, n, b64.slice(n * CHUNK_CHARS, (n + 1) * CHUNK_CHARS)));
      }
      await env.DB.batch(stmts);
    }
    await env.DB.prepare("UPDATE backups SET complete = 1 WHERE id = ?").bind(id).run();
  } catch (e) {
    await env.DB.prepare("DELETE FROM backups WHERE id = ?").bind(id).run();
    throw e;
  }
  // Restano gli ultimi KEEP_BACKUPS completi; anche i tentativi rimasti a metà vanno via
  await env.DB.prepare(
    "DELETE FROM backups WHERE user_id = ? AND id NOT IN (SELECT id FROM backups WHERE user_id = ? AND complete = 1 ORDER BY id DESC LIMIT ?)",
  ).bind(userId, userId, KEEP_BACKUPS).run();
  return json({ ok: true, createdAt: t, bytes: body.length });
}

interface BackupRow { id: number; created_at: number; bytes: number; meals: number; feedback: number; app_version: string | null; device: string | null; iv: string; chunks: number }

async function latestBackup(env: Env, userId: string): Promise<BackupRow | null> {
  return env.DB.prepare(
    "SELECT id, created_at, bytes, meals, feedback, app_version, device, iv, chunks FROM backups WHERE user_id = ? AND complete = 1 ORDER BY id DESC LIMIT 1",
  ).bind(userId).first<BackupRow>();
}

async function backupInfo(env: Env, userId: string): Promise<Response> {
  const b = await latestBackup(env, userId);
  if (!b) return json({ exists: false });
  return json({ exists: true, createdAt: b.created_at, bytes: b.bytes, meals: b.meals, feedback: b.feedback, appVersion: b.app_version, device: b.device });
}

async function downloadBackup(env: Env, userId: string): Promise<Response> {
  const key = await backupKey(env);
  if (!key) return json({ error: "backup non configurato" }, 503);
  const b = await latestBackup(env, userId);
  if (!b) return json({ error: "nessun backup" }, 404);
  const rows = await env.DB.prepare("SELECT data FROM backup_chunks WHERE backup_id = ? ORDER BY n").bind(b.id).all<{ data: string }>();
  if (rows.results.length !== b.chunks) return json({ error: "backup incompleto" }, 500);
  const ct = fromB64(rows.results.map((r) => r.data).join(""));
  const plain = await crypto.subtle.decrypt({ name: "AES-GCM", iv: fromB64(b.iv), additionalData: enc.encode(userId) }, key, ct);
  return new Response(plain, { headers: { "Content-Type": "application/octet-stream", "Cache-Control": "no-store" } });
}

// ---- instradamento ----

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);
    const path = url.pathname;
    if (path === "/" || path === "/health") return json({ ok: true, service: "unicum-account" });
    if (!path.startsWith("/v1/")) return new Response("Not Found", { status: 404 });
    if (!env.TOKEN_KEY || env.TOKEN_KEY.length < 32) return json({ error: "server non configurato" }, 500);

    try {
      if (path === "/v1/code" && request.method === "POST") {
        if (!(await allowed(env.RL_CODE, "code:" + (await ipKey(env, request))))) return json({ error: "troppe richieste" }, 429);
        const body = await readJson<{ email?: string; lang?: string }>(request);
        const email = cleanEmail(body?.email);
        if (!email) return json({ error: "email non valida" }, 400);
        return await requestCode(env, email, typeof body?.lang === "string" ? body.lang : "en");
      }

      if (path === "/v1/verify" && request.method === "POST") {
        if (!(await allowed(env.RL_AUTH, "verify:" + (await ipKey(env, request))))) return json({ error: "troppe richieste" }, 429);
        const body = await readJson<{ email?: string; code?: string; device?: string }>(request);
        const email = cleanEmail(body?.email);
        const code = typeof body?.code === "string" ? body.code.replace(/\s/g, "") : "";
        if (!email || !/^\d{6}$/.test(code)) return json({ error: "dati non validi" }, 400);
        const device = typeof body?.device === "string" ? body.device.slice(0, 60) : null;
        return await verifyCode(env, email, code, device);
      }

      if (path === "/v1/google" && request.method === "POST") {
        if (!(await allowed(env.RL_AUTH, "google:" + (await ipKey(env, request))))) return json({ error: "troppe richieste" }, 429);
        if (!env.GOOGLE_CLIENT_ID) return json({ error: "google non configurato" }, 503);
        const body = await readJson<{ idToken?: string; device?: string }>(request);
        const email = typeof body?.idToken === "string" ? await verifyGoogleToken(env, body.idToken) : null;
        if (!email) return json({ error: "accesso google non valido" }, 401);
        const device = typeof body?.device === "string" ? body.device.slice(0, 60) : null;
        return json(await startSession(env, email, device));
      }

      if (path === "/v1/stats/ai" && request.method === "GET") {
        // Stato dei fornitori di AI per la dashboard (script del Foglio, ogni minuto), con la stessa chiave delle statistiche
        const k = request.headers.get("X-Stats-Key") ?? "";
        if (!env.STATS_KEY || env.STATS_KEY.length < 24 || !same(await sha256(k), await sha256(env.STATS_KEY.trim()))) return new Response("Unauthorized", { status: 401 });
        return json(await providersJson(env));
      }

      if (path === "/v1/stats" && request.method === "GET") {
        if (!(await allowed(env.RL_AUTH, "auth:" + (await ipKey(env, request))))) return json({ error: "troppe richieste" }, 429);
        const k = request.headers.get("X-Stats-Key") ?? "";
        if (!env.STATS_KEY || env.STATS_KEY.length < 24 || !same(await sha256(k), await sha256(env.STATS_KEY.trim()))) return new Response("Unauthorized", { status: 401 });
        const t = now();
        const row = await env.DB.prepare(
          `SELECT
             (SELECT COUNT(*) FROM users) AS created,
             (SELECT COUNT(DISTINCT user_id) FROM sessions WHERE last_used_at > ?) AS active7,
             (SELECT COUNT(DISTINCT user_id) FROM sessions WHERE last_used_at > ?) AS active30,
             (SELECT COUNT(DISTINCT user_id) FROM backups WHERE complete = 1) AS with_backup,
             (SELECT COUNT(*) FROM users WHERE first_name IS NOT NULL AND last_name IS NOT NULL AND birth_date IS NOT NULL) AS with_profile,
             (SELECT COUNT(*) FROM users WHERE created_at > ?) AS new7`,
        ).bind(t - 7 * 86400, t - 30 * 86400, t - 7 * 86400).first<Record<string, number>>();
        return json({
          created: row?.created ?? 0, active7: row?.active7 ?? 0, active30: row?.active30 ?? 0,
          withBackup: row?.with_backup ?? 0, withProfile: row?.with_profile ?? 0, new7: row?.new7 ?? 0,
        });
      }

      if (path === "/v1/me" || path === "/v1/profile" || path.startsWith("/v1/photo") || path === "/v1/logout" || path.startsWith("/v1/ai/") || path === "/v1/account/delete" || path.startsWith("/v1/backup")) {
        if (!(await allowed(env.RL_AUTH, "auth:" + (await ipKey(env, request))))) return json({ error: "troppe richieste" }, 429);
        const s = await authenticate(env, request);
        if (!s) return new Response("Unauthorized", { status: 401 });
        if (path === "/v1/me" && request.method === "GET") return json({ email: s.email, createdAt: s.createdAt, ...(await profileOf(env, s.userId)) });
        if (path === "/v1/profile" && request.method === "PUT") return await saveProfile(env, s.userId, request);
        if (path === "/v1/photo" && request.method === "PUT") return await savePhoto(env, s.userId, request);
        if (path === "/v1/photo" && request.method === "GET") {
          const row = await env.DB.prepare("SELECT data FROM user_photos WHERE user_id = ?").bind(s.userId).first<{ data: ArrayBuffer | number[] }>();
          if (!row) return json({ error: "nessuna foto" }, 404);
          const bytes = row.data instanceof ArrayBuffer ? new Uint8Array(row.data) : new Uint8Array(row.data);
          return new Response(bytes, { headers: { "Content-Type": "image/jpeg", "Cache-Control": "private, no-store" } });
        }
        if (path === "/v1/photo/delete" && request.method === "POST") {
          await env.DB.prepare("DELETE FROM user_photos WHERE user_id = ?").bind(s.userId).run();
          return json(await profileOf(env, s.userId));
        }
        if (path === "/v1/logout" && request.method === "POST") {
          await env.DB.prepare("DELETE FROM sessions WHERE token_hash = ?").bind(s.hash).run();
          return json({ ok: true });
        }
        if (path === "/v1/ai/chat" && request.method === "POST") return await aiChat(env, request, s);
        if (path === "/v1/ai/state" && request.method === "GET") {
          const limits = await limitsOf(env, s.email);
          return json({ consent: (await consentVersion(env, s.userId)) >= CONSENT_VERSION, consentVersion: CONSENT_VERSION, quota: quotaOf(limits, await usedToday(env, s.userId)) });
        }
        if (path === "/v1/ai/providers" && request.method === "GET") {
          // Solo per chi prova (piano "tester" nella tabella ai_plans): consumo dei fornitori di oggi e ultimo stato
          if ((await limitsOf(env, s.email)).plan !== "tester") return json({ error: "non autorizzato" }, 403);
          return json(await providersJson(env));
        }
        if (path === "/v1/ai/consent" && request.method === "POST") {
          const body = await readJson<{ version?: number }>(request);
          if (body?.version !== CONSENT_VERSION) return json({ error: "versione non valida" }, 400);
          await giveConsent(env, s.userId, CONSENT_VERSION);
          return json({ ok: true });
        }
        if (path === "/v1/ai/consent/withdraw" && request.method === "POST") {
          await withdrawConsent(env, s.userId);
          return json({ ok: true });
        }
        if (path === "/v1/backup" && request.method === "PUT") return await saveBackup(env, s.userId, request);
        if (path === "/v1/backup" && request.method === "GET") return await downloadBackup(env, s.userId);
        if (path === "/v1/backup/info" && request.method === "GET") return await backupInfo(env, s.userId);
        if (path === "/v1/backup/delete" && request.method === "POST") {
          await env.DB.prepare("DELETE FROM backups WHERE user_id = ?").bind(s.userId).run();
          return json({ ok: true });
        }
        if (path === "/v1/account/delete" && request.method === "POST") {
          await deleteAccount(env, s.userId);
          return json({ ok: true });
        }
      }
      return new Response("Not Found", { status: 404 });
    } catch (e) {
      console.error("errore", e instanceof Error ? e.message : "sconosciuto");
      return json({ error: "errore del server" }, 500);
    }
  },

  async scheduled(_event: ScheduledController, env: Env): Promise<void> {
    await cleanup(env);
  },
};
