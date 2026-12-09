// Limiti e consenso di Unica, contati sul server (l'app si può manomettere), e contatori dei fornitori di modelli.
// Le tabelle si creano da sole alla prima richiesta (CREATE TABLE IF NOT EXISTS), così il Worker si può pubblicare
// senza una migrazione a parte; lo stesso SQL sta anche in schema.sql.

export interface AiEnv {
  DB: D1Database;
  /** Token al giorno che si lasciano usare a ogni modello Groq (il tetto gratuito è 200K). "0" = senza tetto (piano a pagamento). */
  GROQ_TPD_CAP?: string;
  /** Richieste al giorno che si lasciano fare a Gemini (la riserva): un tetto nostro, sotto quello di Google. */
  GEMINI_DAILY_MAX?: string;
  /** "free" = chiave del progetto gratuito (solo per le prove dello sviluppatore: Gemini va davanti); "paid" (predefinito) = a pagamento, in fondo. */
  GEMINI_TIER?: string;
}

export interface Limits {
  plan: "free" | "premium" | "tester";
  photos: number;
  messages: number;
  /** Chiamate ai modelli in un giorno: un messaggio con strumenti ne fa più di una (lettura dei dati, poi risposta). */
  calls: number;
}

export const FREE_LIMITS: Limits = { plan: "free", photos: 2, messages: 5, calls: 30 };
export const PREMIUM_LIMITS: Limits = { plan: "premium", photos: 4, messages: 15, calls: 90 };
/** Lo sviluppatore che prova: nessun limite pratico (i contatori dei fornitori restano). */
export const TESTER_LIMITS: Limits = { plan: "tester", photos: 10_000, messages: 10_000, calls: 100_000 };
/** Versione del testo del consenso: se cambia in modo sostanziale si aumenta e l'app lo richiede di nuovo. */
export const CONSENT_VERSION = 1;

export const DEFAULT_GROQ_TPD = 180_000;
export const DEFAULT_GEMINI_DAILY = 400;

const TABLES = [
  `CREATE TABLE IF NOT EXISTS ai_usage (
     user_id TEXT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
     day TEXT NOT NULL,
     photos INTEGER NOT NULL DEFAULT 0,
     messages INTEGER NOT NULL DEFAULT 0,
     calls INTEGER NOT NULL DEFAULT 0,
     PRIMARY KEY (user_id, day))`,
  `CREATE TABLE IF NOT EXISTS ai_plans (
     email TEXT PRIMARY KEY,
     plan TEXT NOT NULL,
     until INTEGER NOT NULL,
     note TEXT)`,
  `CREATE TABLE IF NOT EXISTS ai_consent (
     user_id TEXT PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
     version INTEGER NOT NULL,
     at INTEGER NOT NULL)`,
  `CREATE TABLE IF NOT EXISTS ai_provider_live (
     provider TEXT PRIMARY KEY,
     at INTEGER NOT NULL,
     status INTEGER NOT NULL,
     remaining_requests INTEGER,
     remaining_tokens INTEGER,
     reset_requests TEXT,
     retry_after INTEGER)`,
  `CREATE TABLE IF NOT EXISTS ai_provider_usage (
     day TEXT NOT NULL,
     provider TEXT NOT NULL,
     requests INTEGER NOT NULL DEFAULT 0,
     tokens INTEGER NOT NULL DEFAULT 0,
     PRIMARY KEY (day, provider))`,
];

let ready: Promise<void> | null = null;
export function ensureAiTables(env: AiEnv): Promise<void> {
  if (!ready) {
    ready = env.DB.batch(TABLES.map((s) => env.DB.prepare(s))).then(() => undefined, (e) => { ready = null; throw e; });
  }
  return ready;
}

/** Il giorno dei limiti: ora italiana, come per l'utente (l'app usa quella del telefono). */
export function dayKey(date = new Date()): string {
  return new Intl.DateTimeFormat("en-CA", { timeZone: "Europe/Rome", year: "numeric", month: "2-digit", day: "2-digit" }).format(date);
}

const nowS = () => Math.floor(Date.now() / 1000);

export async function limitsOf(env: AiEnv, email: string): Promise<Limits> {
  await ensureAiTables(env);
  const row = await env.DB.prepare("SELECT plan FROM ai_plans WHERE email = ? AND until > ?").bind(email.toLowerCase(), nowS()).first<{ plan: string }>();
  return row?.plan === "tester" ? TESTER_LIMITS : row?.plan === "premium" ? PREMIUM_LIMITS : FREE_LIMITS;
}

export interface Used { photos: number; messages: number; calls: number }

export async function usedToday(env: AiEnv, userId: string): Promise<Used> {
  await ensureAiTables(env);
  const row = await env.DB.prepare("SELECT photos, messages, calls FROM ai_usage WHERE user_id = ? AND day = ?").bind(userId, dayKey()).first<Used>();
  return row ?? { photos: 0, messages: 0, calls: 0 };
}

export type Spend = { ok: true; used: Used; spent: { photos: number; messages: number } } | { ok: false; kind: "foto" | "messaggi" };

/**
 * Conta una richiesta a Unica. Una foto o un messaggio nuovo (`newTurn`) conta 1 sul suo contatore; ogni chiamata
 * conta anche sul tetto delle chiamate. Atomico: un solo UPDATE con le condizioni dentro, nessuna gara tra due richieste.
 */
export async function spend(env: AiEnv, userId: string, limits: Limits, isPhoto: boolean, newTurn: boolean): Promise<Spend> {
  await ensureAiTables(env);
  const day = dayKey();
  await env.DB.prepare("INSERT OR IGNORE INTO ai_usage (user_id, day) VALUES (?, ?)").bind(userId, day).run();
  const photos = isPhoto && newTurn ? 1 : 0;
  const messages = !isPhoto && newTurn ? 1 : 0;
  const res = await env.DB.prepare(
    `UPDATE ai_usage SET photos = photos + ?1, messages = messages + ?2, calls = calls + 1
     WHERE user_id = ?3 AND day = ?4 AND photos + ?1 <= ?5 AND messages + ?2 <= ?6 AND calls + 1 <= ?7`,
  ).bind(photos, messages, userId, day, limits.photos, limits.messages, limits.calls).run();
  const used = await usedToday(env, userId);
  if (res.meta.changes === 1) return { ok: true, used, spent: { photos, messages } };
  return { ok: false, kind: isPhoto ? "foto" : "messaggi" };
}

/** Se nessun modello ha risposto non si paga: toglie quello che [spend] aveva contato. */
export async function refund(env: AiEnv, userId: string, spent: { photos: number; messages: number }): Promise<void> {
  await env.DB.prepare(
    "UPDATE ai_usage SET photos = MAX(0, photos - ?1), messages = MAX(0, messages - ?2), calls = MAX(0, calls - 1) WHERE user_id = ?3 AND day = ?4",
  ).bind(spent.photos, spent.messages, userId, dayKey()).run();
}

// ---- consenso ----

export async function consentVersion(env: AiEnv, userId: string): Promise<number> {
  await ensureAiTables(env);
  const row = await env.DB.prepare("SELECT version FROM ai_consent WHERE user_id = ?").bind(userId).first<{ version: number }>();
  return row?.version ?? 0;
}

export async function giveConsent(env: AiEnv, userId: string, version: number): Promise<void> {
  await ensureAiTables(env);
  await env.DB.prepare(
    "INSERT INTO ai_consent (user_id, version, at) VALUES (?, ?, ?) ON CONFLICT(user_id) DO UPDATE SET version = excluded.version, at = excluded.at",
  ).bind(userId, version, nowS()).run();
}

export async function withdrawConsent(env: AiEnv, userId: string): Promise<void> {
  await ensureAiTables(env);
  await env.DB.prepare("DELETE FROM ai_consent WHERE user_id = ?").bind(userId).run();
}

// ---- contatori dei fornitori ----

/**
 * Ogni fornitore azzera i limiti in un momento suo: Google a mezzanotte del Pacifico, Cloudflare (neuroni) a mezzanotte
 * UTC; per Groq il tetto è "nelle ultime 24 ore", che approssimiamo col giorno UTC. I contatori seguono quel giorno.
 */
export function providerDay(provider: string, date = new Date()): string {
  const tz = provider === "gemini" ? "America/Los_Angeles" : "UTC";
  return new Intl.DateTimeFormat("en-CA", { timeZone: tz, year: "numeric", month: "2-digit", day: "2-digit" }).format(date);
}

/** Neuroni di Workers AI per Mistral Small 3.1 (prezzi della pagina del modello: 0,351 $/M in, 0,555 $/M out; 0,011 $ ogni 1.000 neuroni). */
export function mistralNeurons(promptTokens: number, completionTokens: number): number {
  return (promptTokens * 0.351 + completionTokens * 0.555) / 0.011 / 1000;
}

/** I tetti dei piani gratuiti dei fornitori (per lo stato; il Worker si ferma prima, ai tetti nostri). */
export const PROVIDER_LIMITS: Record<string, { limit: number; unit: "token" | "richieste" | "neuroni" }> = {
  "groq:openai/gpt-oss-120b": { limit: 200_000, unit: "token" },
  "groq:openai/gpt-oss-20b": { limit: 200_000, unit: "token" },
  gemini: { limit: 500, unit: "richieste" },
  mistral: { limit: 10_000, unit: "neuroni" },
};
export const DEFAULT_MISTRAL_NEURONS = 9_500;

function cap(raw: string | undefined, fallback: number): number {
  const n = Number(raw);
  return raw !== undefined && raw.trim() !== "" && Number.isFinite(n) && n >= 0 ? n : fallback;
}

/** Tetto giornaliero di token di un modello Groq (0 = nessuno). */
export function groqCap(env: AiEnv): number { return cap(env.GROQ_TPD_CAP, DEFAULT_GROQ_TPD); }
export function geminiFree(env: AiEnv): boolean { return (env.GEMINI_TIER ?? "").trim().toLowerCase() === "free"; }
/** Gratuito: il tetto è quello di Google (500), con un margine; a pagamento: il tetto nostro. */
export function geminiCap(env: AiEnv): number { return geminiFree(env) ? 480 : cap(env.GEMINI_DAILY_MAX, DEFAULT_GEMINI_DAILY); }

/** Il fornitore ha ancora margine oggi? `limit` 0 = senza tetto. */
export async function providerHasRoom(env: AiEnv, provider: string, limit: number, by: "tokens" | "requests"): Promise<boolean> {
  if (limit === 0) return true;
  await ensureAiTables(env);
  const row = await env.DB.prepare("SELECT requests, tokens FROM ai_provider_usage WHERE day = ? AND provider = ?").bind(providerDay(provider), provider).first<{ requests: number; tokens: number }>();
  const used = by === "tokens" ? row?.tokens ?? 0 : row?.requests ?? 0;
  return used < limit;
}

export async function providerAdd(env: AiEnv, provider: string, tokens: number): Promise<void> {
  await env.DB.prepare(
    `INSERT INTO ai_provider_usage (day, provider, requests, tokens) VALUES (?1, ?2, 1, ?3)
     ON CONFLICT(day, provider) DO UPDATE SET requests = requests + 1, tokens = tokens + ?3`,
  ).bind(providerDay(provider), provider, Math.max(0, Math.round(tokens))).run();
}

/** L'ultima risposta di un fornitore: stato HTTP e, per Groq, quello che resta secondo lui (richieste del giorno, token del minuto). */
export async function providerLive(env: AiEnv, provider: string, status: number, headers?: Headers): Promise<void> {
  await ensureAiTables(env);
  const num = (h: string) => { const v = headers?.get(h); const n = v == null ? NaN : Number(v); return Number.isFinite(n) ? Math.round(n) : null; };
  await env.DB.prepare(
    `INSERT INTO ai_provider_live (provider, at, status, remaining_requests, remaining_tokens, reset_requests, retry_after)
     VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7)
     ON CONFLICT(provider) DO UPDATE SET at = ?2, status = ?3,
       remaining_requests = COALESCE(?4, remaining_requests), remaining_tokens = COALESCE(?5, remaining_tokens),
       reset_requests = COALESCE(?6, reset_requests), retry_after = ?7`,
  ).bind(provider, nowS(), status, num("x-ratelimit-remaining-requests"), num("x-ratelimit-remaining-tokens"),
    headers?.get("x-ratelimit-reset-requests") ?? null, num("retry-after")).run();
}

/** Lo stato di tutti i fornitori oggi, per la pagina dei limiti. */
export async function providersState(env: AiEnv, enabled: Record<string, boolean>, caps: Record<string, number>): Promise<unknown[]> {
  await ensureAiTables(env);
  const out: unknown[] = [];
  for (const [provider, info] of Object.entries(PROVIDER_LIMITS)) {
    const day = providerDay(provider);
    const u = await env.DB.prepare("SELECT requests, tokens FROM ai_provider_usage WHERE day = ? AND provider = ?").bind(day, provider).first<{ requests: number; tokens: number }>();
    const live = await env.DB.prepare("SELECT at, status, remaining_requests, remaining_tokens, reset_requests, retry_after FROM ai_provider_live WHERE provider = ?")
      .bind(provider).first<{ at: number; status: number; remaining_requests: number | null; remaining_tokens: number | null; reset_requests: string | null; retry_after: number | null }>();
    const used = info.unit === "richieste" ? u?.requests ?? 0 : u?.tokens ?? 0;
    out.push({
      provider, unit: info.unit, day, used, requests: u?.requests ?? 0, providerLimit: info.limit, ourCap: caps[provider] ?? info.limit,
      enabled: enabled[provider] ?? false, live: live ?? null,
    });
  }
  return out;
}

/** Svuota quello che non serve più (tre giorni). Da chiamare dalla pulizia di ogni notte. */
export async function pruneAiUsage(env: AiEnv): Promise<void> {
  await ensureAiTables(env);
  const old = dayKey(new Date(Date.now() - 3 * 86400_000));
  await env.DB.batch([
    env.DB.prepare("DELETE FROM ai_usage WHERE day < ?").bind(old),
    env.DB.prepare("DELETE FROM ai_provider_usage WHERE day < ?").bind(old),
    env.DB.prepare("DELETE FROM ai_plans WHERE until < ?").bind(nowS() - 30 * 86400),
  ]);
}
