// Accesso al database D1: la copia dei dati mandata dall'app e le richieste di scrittura dell'AI.

export interface Env {
  DB: D1Database;
  /** Chiave per firmare i token di accesso delle AI e le impronte degli IP nei limiti (segreto, almeno 32 caratteri). */
  TOKEN_KEY: string;
  /** Impronte SHA-256 della firma dell'APK, separate da virgola, per l'App Link (`/.well-known/assetlinks.json`). */
  APP_CERT_SHA256?: string;
  /** Origini in più ammesse sull'endpoint MCP (separate da virgola), oltre a quelle delle AI conosciute. */
  ALLOWED_ORIGINS?: string;
  /** Limiti di frequenza (binding di Cloudflare): auth = pagine e codici, app = invii dell'app, mcp = chiamate delle AI. */
  RL_AUTH?: RateLimit;
  RL_APP?: RateLimit;
  RL_MCP?: RateLimit;
  /** Solo per le prove: indirizzo della ricerca prodotti al posto di Open Food Facts. */
  OFF_SEARCH_URL?: string;
}

/** Giorni tenuti sul server: i più vecchi si cancellano (l'app ne manda al massimo 400). */
export const KEEP_DAYS = 450;
/** Dopo quanti giorni senza invii dall'app l'utente si cancella da solo (app disinstallata, telefono perso). */
export const IDLE_DAYS = 30;
/** Tetto di spazio per utente: oltre, gli invii si rifiutano finché i dati non scendono (pulizia di ogni notte). */
export const MAX_OWNER_BYTES = 25_000_000;
/** Un singolo giorno, allenamento o gruppo di dati generali non può superare questi byte. */
const MAX_DAY_BYTES = 100_000;
const MAX_WORKOUT_BYTES = 300_000;
const MAX_META_BYTES = 1_000_000;

/** Campi pesanti tolti dal riepilogo di un allenamento (restano nel dettaglio). */
const HEAVY = ["$.splits", "$.hrZones", "$.intervals", "$.exercises", "$.laps", "$.series"];

/** Un parametro di D1 può arrivare a 2 MB: gli elenchi si mandano a pezzi da ~1,5 MB. */
const CHUNK_BYTES = 1_500_000;

function chunks(items: unknown[]): string[] {
  const out: string[] = [];
  let cur: string[] = [];
  let size = 2;
  for (const it of items) {
    const s = JSON.stringify(it);
    if (cur.length > 0 && size + s.length + 1 > CHUNK_BYTES) {
      out.push("[" + cur.join(",") + "]");
      cur = [];
      size = 2;
    }
    cur.push(s);
    size += s.length + 1;
  }
  if (cur.length > 0) out.push("[" + cur.join(",") + "]");
  return out;
}

export interface Snapshot {
  schema: number;
  generatedAt: number;
  appVersion?: string;
  /** Fuso orario del telefono (es. Europe/Rome). */
  timeZone?: string;
  /** true = la copia è completa e sostituisce tutto quello che c'era (giorni e allenamenti). */
  full?: boolean;
  profile?: unknown;
  plan?: unknown;
  mealPlan?: unknown;
  goals?: unknown;
  shoes?: unknown;
  foods?: unknown;
  days?: Array<{ date: string } & Record<string, unknown>>;
  workouts?: Array<{ id: string; date: string; sport?: string } & Record<string, unknown>>;
  /** Invio solo delle differenze: giorni e allenamenti mandati prima che nell'app non ci sono più. */
  deletedDays?: string[];
  deletedWorkouts?: string[];
}

const DAY = /^\d{4}-\d{2}-\d{2}$/;

export async function saveSnapshot(env: Env, owner: string, snap: Snapshot): Promise<{ days: number; workouts: number; deletedDays: number; deletedWorkouts: number }> {
  const db = env.DB;
  const now = Date.now();
  const stmts: D1PreparedStatement[] = [];
  // Solo date plausibili (niente giorni di 10 anni fa per riempire il database) e pezzi di dimensione ragionevole
  const oldest = new Date(now - KEEP_DAYS * 86_400_000).toISOString().slice(0, 10);
  const newest = new Date(now + 2 * 86_400_000).toISOString().slice(0, 10);
  const inWindow = (d: string) => DAY.test(d) && d >= oldest && d <= newest;
  const days = (Array.isArray(snap.days) ? snap.days : []).filter(
    (d) => d && typeof d.date === "string" && inWindow(d.date) && JSON.stringify(d).length <= MAX_DAY_BYTES
  );
  const workouts = (Array.isArray(snap.workouts) ? snap.workouts : []).filter(
    (w) =>
      w && typeof w.id === "string" && w.id.length > 0 && w.id.length <= 200 && typeof w.date === "string" &&
      inWindow(w.date) && JSON.stringify(w).length <= MAX_WORKOUT_BYTES
  );
  if (snap.full) {
    stmts.push(db.prepare("DELETE FROM days WHERE owner = ?1").bind(owner));
    stmts.push(db.prepare("DELETE FROM workouts WHERE owner = ?1").bind(owner));
  }
  const delDays = (snap.deletedDays ?? []).filter((d) => typeof d === "string" && DAY.test(d));
  const delWorkouts = (snap.deletedWorkouts ?? []).filter((id) => typeof id === "string" && id.length > 0);
  for (const part of chunks(delDays)) {
    stmts.push(db.prepare("DELETE FROM days WHERE owner = ?1 AND date IN (SELECT value FROM json_each(?2))").bind(owner, part));
  }
  for (const part of chunks(delWorkouts)) {
    stmts.push(db.prepare("DELETE FROM workouts WHERE owner = ?1 AND id IN (SELECT value FROM json_each(?2))").bind(owner, part));
  }
  for (const part of chunks(days)) {
    stmts.push(
      db
        .prepare(
          "INSERT OR REPLACE INTO days (owner, date, json) SELECT ?1, json_extract(value, '$.date'), json(value) FROM json_each(?2)"
        )
        .bind(owner, part)
    );
  }
  const heavy = HEAVY.map((p) => `'${p}'`).join(", ");
  for (const part of chunks(workouts)) {
    stmts.push(
      db
        .prepare(
          `INSERT OR REPLACE INTO workouts (owner, id, date, sport, summary, json)
           SELECT ?1, json_extract(value, '$.id'), json_extract(value, '$.date'), json_extract(value, '$.sport'),
                  json_remove(value, ${heavy}), json(value)
           FROM json_each(?2)`
        )
        .bind(owner, part)
    );
  }
  const meta: Record<string, unknown> = {
    profile: snap.profile,
    plan: snap.plan,
    mealPlan: snap.mealPlan,
    goals: snap.goals,
    shoes: snap.shoes,
    foods: snap.foods,
  };
  for (const [key, value] of Object.entries(meta)) {
    if (value === undefined) continue;
    const json = JSON.stringify(value);
    if (json.length > MAX_META_BYTES) continue;
    stmts.push(
      db
        .prepare("INSERT OR REPLACE INTO meta (owner, key, json, updated_at) VALUES (?1, ?2, ?3, ?4)")
        .bind(owner, key, json, now)
    );
  }
  const str = (v: unknown, max: number) => (typeof v === "string" ? v.slice(0, max) : null);
  stmts.push(
    db
      .prepare("INSERT OR REPLACE INTO meta (owner, key, json, updated_at) VALUES (?1, 'sync', ?2, ?3)")
      .bind(
        owner,
        JSON.stringify({
          generatedAt: typeof snap.generatedAt === "number" ? snap.generatedAt : null,
          receivedAt: now,
          appVersion: str(snap.appVersion, 30),
          timeZone: str(snap.timeZone, 60),
        }),
        now
      )
  );
  stmts.push(db.prepare("UPDATE users SET last_seen_at = ?2 WHERE owner = ?1").bind(owner, now));
  await db.batch(stmts);
  return { days: days.length, workouts: workouts.length, deletedDays: delDays.length, deletedWorkouts: delWorkouts.length };
}

export async function getMeta<T = unknown>(env: Env, owner: string, key: string): Promise<T | null> {
  const row = await env.DB.prepare("SELECT json FROM meta WHERE owner = ?1 AND key = ?2").bind(owner, key).first<{ json: string }>();
  return row ? (JSON.parse(row.json) as T) : null;
}

export async function getDays(env: Env, owner: string, from: string, to: string): Promise<Record<string, unknown>[]> {
  const { results } = await env.DB.prepare("SELECT json FROM days WHERE owner = ?1 AND date BETWEEN ?2 AND ?3 ORDER BY date")
    .bind(owner, from, to)
    .all<{ json: string }>();
  return results.map((r) => JSON.parse(r.json));
}

export async function getWorkouts(env: Env, owner: string, from: string, to: string, sport?: string): Promise<unknown[]> {
  const sql = sport
    ? "SELECT summary FROM workouts WHERE owner = ?1 AND date BETWEEN ?2 AND ?3 AND lower(sport) = lower(?4) ORDER BY date"
    : "SELECT summary FROM workouts WHERE owner = ?1 AND date BETWEEN ?2 AND ?3 ORDER BY date";
  const stmt = sport ? env.DB.prepare(sql).bind(owner, from, to, sport) : env.DB.prepare(sql).bind(owner, from, to);
  const { results } = await stmt.all<{ summary: string }>();
  return results.map((r) => JSON.parse(r.summary));
}

export async function getWorkout(env: Env, owner: string, id: string): Promise<unknown | null> {
  const row = await env.DB.prepare("SELECT json FROM workouts WHERE owner = ?1 AND id = ?2").bind(owner, id).first<{ json: string }>();
  return row ? JSON.parse(row.json) : null;
}

export async function stats(env: Env, owner: string) {
  const d = await env.DB.prepare("SELECT count(*) AS n, min(date) AS first, max(date) AS last FROM days WHERE owner = ?1")
    .bind(owner)
    .first<{ n: number; first: string | null; last: string | null }>();
  const w = await env.DB.prepare("SELECT count(*) AS n, min(date) AS first, max(date) AS last FROM workouts WHERE owner = ?1")
    .bind(owner)
    .first<{ n: number; first: string | null; last: string | null }>();
  const p = await env.DB.prepare("SELECT count(*) AS n FROM writes WHERE owner = ?1 AND status = 'pending'")
    .bind(owner)
    .first<{ n: number }>();
  return { days: d, workouts: w, pendingWrites: p?.n ?? 0 };
}

// ---- richieste di scrittura ----

export interface WriteRow {
  id: string;
  createdAt: number;
  kind: string;
  payload: unknown;
  status: string;
  result: string | null;
  doneAt: number | null;
}

export async function addWrite(env: Env, owner: string, kind: string, payload: unknown): Promise<string> {
  const id = "w-" + crypto.randomUUID().slice(0, 8);
  await env.DB.prepare("INSERT INTO writes (owner, id, created_at, kind, json, status) VALUES (?1, ?2, ?3, ?4, ?5, 'pending')")
    .bind(owner, id, Date.now(), kind, JSON.stringify(payload))
    .run();
  return id;
}

export async function listWrites(env: Env, owner: string, status?: string, limit = 50): Promise<WriteRow[]> {
  const stmt = status
    ? env.DB.prepare("SELECT * FROM writes WHERE owner = ?1 AND status = ?2 ORDER BY created_at DESC LIMIT ?3").bind(owner, status, limit)
    : env.DB.prepare("SELECT * FROM writes WHERE owner = ?1 ORDER BY created_at DESC LIMIT ?2").bind(owner, limit);
  const { results } = await stmt.all<Record<string, unknown>>();
  return results.map((r) => ({
    id: r.id as string,
    createdAt: r.created_at as number,
    kind: r.kind as string,
    payload: JSON.parse(r.json as string),
    status: r.status as string,
    result: (r.result as string | null) ?? null,
    doneAt: (r.done_at as number | null) ?? null,
  }));
}

/** L'app dice com'è andata: applicata o scartata. */
export async function ackWrites(
  env: Env,
  owner: string,
  results: Array<{ id: string; status: "applied" | "rejected"; message?: string }>
): Promise<number> {
  const ok = results.filter((r) => r && typeof r.id === "string" && (r.status === "applied" || r.status === "rejected"));
  if (ok.length === 0) return 0;
  const now = Date.now();
  const res = await env.DB.batch(
    ok.map((r) =>
      env.DB.prepare("UPDATE writes SET status = ?3, result = ?4, done_at = ?5 WHERE owner = ?1 AND id = ?2 AND status = 'pending'")
        .bind(owner, r.id, r.status, typeof r.message === "string" ? r.message.slice(0, 500) : null, now)
    )
  );
  // Quante richieste sono cambiate davvero (quelle di altri utenti o già chiuse non contano)
  return res.reduce((n, r) => n + (r.meta.changes ?? 0), 0);
}

/** "Scollega e cancella": tutti i dati, le richieste e i collegamenti dell'utente. */
export async function deleteOwner(env: Env, owner: string): Promise<void> {
  const tables = ["meta", "days", "workouts", "writes", "grants", "auth_codes", "pair_codes", "link_requests", "users"];
  await env.DB.batch(tables.map((t) => env.DB.prepare(`DELETE FROM ${t} WHERE owner = ?1`).bind(owner)));
}

/**
 * Pulizia di ogni notte (cron): utenti fermi da 30 giorni, richieste e codici scaduti, giorni troppo vecchi,
 * richieste chiuse da un mese, client registrati e mai usati; poi blocca chi supera il tetto di spazio.
 */
export async function cleanup(env: Env): Promise<Record<string, number>> {
  const now = Date.now();
  const db = env.DB;
  const idle = now - IDLE_DAYS * 86_400_000;
  const { results: gone } = await db.prepare("SELECT owner FROM users WHERE last_seen_at < ?1 LIMIT 500").bind(idle).all<{ owner: string }>();
  for (const g of gone) await deleteOwner(env, g.owner);
  const oldest = new Date(now - KEEP_DAYS * 86_400_000).toISOString().slice(0, 10);
  const month = now - 30 * 86_400_000;
  const res = await db.batch([
    db.prepare("DELETE FROM link_requests WHERE expires_at < ?1").bind(now - 3_600_000),
    db.prepare("DELETE FROM pair_codes WHERE expires_at < ?1").bind(now),
    db.prepare("DELETE FROM auth_codes WHERE expires_at < ?1").bind(now),
    db.prepare("DELETE FROM grants WHERE refresh_expires_at < ?1").bind(now),
    db.prepare("DELETE FROM days WHERE date < ?1").bind(oldest),
    db.prepare("DELETE FROM workouts WHERE date < ?1").bind(oldest),
    db.prepare("DELETE FROM writes WHERE status != 'pending' AND done_at < ?1").bind(month),
    db.prepare("DELETE FROM writes WHERE status = 'pending' AND created_at < ?1").bind(month),
    db.prepare(
      "DELETE FROM oauth_clients WHERE created_at < ?1 AND client_id NOT IN (SELECT client_id FROM grants)"
    ).bind(month),
    // Spazio di ognuno: chi è sopra il tetto non può più mandare dati finché non scende
    db.prepare(
      `UPDATE users SET blocked = CASE WHEN COALESCE((SELECT sum(length(json)) FROM days WHERE days.owner = users.owner), 0)
         + COALESCE((SELECT sum(length(json) + length(summary)) FROM workouts WHERE workouts.owner = users.owner), 0)
         + COALESCE((SELECT sum(length(json)) FROM meta WHERE meta.owner = users.owner), 0) > ?1 THEN 1 ELSE 0 END`
    ).bind(MAX_OWNER_BYTES),
  ]);
  const names = ["link", "pair", "codes", "grants", "days", "workouts", "writesDone", "writesOld", "clients", "spaceChecked"];
  const out: Record<string, number> = { idleUsers: gone.length };
  res.forEach((r, i) => (out[names[i]] = r.meta.changes ?? 0));
  return out;
}

/** Una richiesta ancora in attesa si può ritirare (l'AI ha sbagliato o l'utente ha cambiato idea). */
export async function cancelWrite(env: Env, owner: string, id: string): Promise<boolean> {
  const r = await env.DB.prepare(
    "UPDATE writes SET status = 'rejected', result = 'ritirata dall''AI', done_at = ?3 WHERE owner = ?1 AND id = ?2 AND status = 'pending'"
  )
    .bind(owner, id, Date.now())
    .run();
  return (r.meta.changes ?? 0) > 0;
}
