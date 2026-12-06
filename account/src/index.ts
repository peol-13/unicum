// Account di UNICUM: accesso e registrazione con un codice a 6 cifre mandato per email (la stessa procedura crea
// l'account la prima volta). Endpoint, tutti JSON:
//   POST /v1/code    {email, lang?}            manda il codice
//   POST /v1/verify  {email, code, device?}    controlla il codice, crea l'account se manca, risponde con il token
//   POST /v1/google  {idToken, device?}        accesso con Google: controlla l'ID token, crea l'account se manca, risponde con il token
//   GET  /v1/me      (Bearer)                  chi sono
//   POST /v1/logout  (Bearer)                  esce da questo telefono
//   POST /v1/account/delete (Bearer)           cancella l'account e tutto quello che lo riguarda
// Il token sta solo sul telefono; sul server solo la sua impronta.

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
  const stmts = [
    env.DB.prepare("DELETE FROM sessions WHERE user_id = ?").bind(userId),
    env.DB.prepare("DELETE FROM users WHERE id = ?").bind(userId),
  ];
  if (u) stmts.push(env.DB.prepare("DELETE FROM login_codes WHERE email = ?").bind(u.email));
  await env.DB.batch(stmts);
}

async function cleanup(env: Env): Promise<void> {
  const t = now();
  await env.DB.batch([
    env.DB.prepare("DELETE FROM login_codes WHERE created_at < ?").bind(t - 86400),
    env.DB.prepare("DELETE FROM sessions WHERE expires_at < ?").bind(t),
  ]);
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

      if (path === "/v1/me" || path === "/v1/logout" || path === "/v1/account/delete") {
        if (!(await allowed(env.RL_AUTH, "auth:" + (await ipKey(env, request))))) return json({ error: "troppe richieste" }, 429);
        const s = await authenticate(env, request);
        if (!s) return new Response("Unauthorized", { status: 401 });
        if (path === "/v1/me" && request.method === "GET") return json({ email: s.email, createdAt: s.createdAt });
        if (path === "/v1/logout" && request.method === "POST") {
          await env.DB.prepare("DELETE FROM sessions WHERE token_hash = ?").bind(s.hash).run();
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
