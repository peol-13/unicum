// Accesso al database D1: la copia dei dati mandata dall'app e le richieste di scrittura dell'AI.

export interface Env {
  DB: D1Database;
  /** Token con cui l'app manda i dati e legge le richieste (header Authorization: Bearer ...). */
  APP_TOKEN: string;
  /** Parte segreta dell'indirizzo MCP da dare a Claude: /mcp/<MCP_SECRET>. */
  MCP_SECRET: string;
}

/** Nel prototipo c'è un solo utente; con l'apertura a tutti diventa l'id dell'utente collegato. */
export const OWNER = "owner";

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
  const days = (snap.days ?? []).filter((d) => d && typeof d.date === "string" && DAY.test(d.date));
  const workouts = (snap.workouts ?? []).filter(
    (w) => w && typeof w.id === "string" && w.id.length > 0 && typeof w.date === "string" && DAY.test(w.date)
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
  };
  for (const [key, value] of Object.entries(meta)) {
    if (value === undefined) continue;
    stmts.push(
      db
        .prepare("INSERT OR REPLACE INTO meta (owner, key, json, updated_at) VALUES (?1, ?2, ?3, ?4)")
        .bind(owner, key, JSON.stringify(value), now)
    );
  }
  stmts.push(
    db
      .prepare("INSERT OR REPLACE INTO meta (owner, key, json, updated_at) VALUES (?1, 'sync', ?2, ?3)")
      .bind(owner, JSON.stringify({ generatedAt: snap.generatedAt, receivedAt: now, appVersion: snap.appVersion ?? null, timeZone: snap.timeZone ?? null }), now)
  );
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

/** L'app dice com'è andata: applicata (confermata dall'utente) o scartata. */
export async function ackWrites(
  env: Env,
  owner: string,
  results: Array<{ id: string; status: "applied" | "rejected"; message?: string }>
): Promise<number> {
  const ok = results.filter((r) => r && typeof r.id === "string" && (r.status === "applied" || r.status === "rejected"));
  if (ok.length === 0) return 0;
  const now = Date.now();
  await env.DB.batch(
    ok.map((r) =>
      env.DB.prepare("UPDATE writes SET status = ?3, result = ?4, done_at = ?5 WHERE owner = ?1 AND id = ?2 AND status = 'pending'")
        .bind(owner, r.id, r.status, r.message ?? null, now)
    )
  );
  return ok.length;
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
