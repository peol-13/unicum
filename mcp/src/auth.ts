// Identità e collegamenti: utenti dell'app (token casuale, sul server solo l'impronta) e OAuth 2.1 per le AI
// (Claude, ChatGPT, ...), secondo l'autorizzazione MCP: metadati della risorsa (RFC 9728) e del server (RFC 8414),
// client da documento pubblico (CIMD) o registrati da soli (DCR), PKCE S256, token validi solo per questo /mcp.
// Niente account: l'utente conferma il collegamento dall'app (App Link / QR) o con il codice mostrato dall'app.

import type { Env } from "./store";

export const SCOPES = ["leggi", "proponi"] as const;
export const DEFAULT_SCOPE = "leggi proponi";

const ACCESS_TTL_S = 3600;
const REFRESH_TTL_MS = 90 * 86_400_000;
const LINK_TTL_MS = 5 * 60_000;
const CODE_TTL_MS = 5 * 60_000;
const PAIR_TTL_MS = 10 * 60_000;
const MAX_LINK_ATTEMPTS = 5;
const CIMD_REFRESH_MS = 24 * 3_600_000;

// ---- piccoli strumenti ----

const enc = new TextEncoder();

function b64url(bytes: ArrayBuffer | Uint8Array): string {
  const b = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes);
  let s = "";
  for (const x of b) s += String.fromCharCode(x);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function fromB64url(s: string): Uint8Array {
  const pad = s.replace(/-/g, "+").replace(/_/g, "/") + "===".slice((s.length + 3) % 4);
  const bin = atob(pad);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

export function random(bytes = 32): string {
  return b64url(crypto.getRandomValues(new Uint8Array(bytes)));
}

export async function sha256(s: string): Promise<string> {
  return b64url(await crypto.subtle.digest("SHA-256", enc.encode(s)));
}

async function hmac(key: string, data: string): Promise<string> {
  const k = await crypto.subtle.importKey("raw", enc.encode(key), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  return b64url(await crypto.subtle.sign("HMAC", k, enc.encode(data)));
}

/** Confronto a tempo costante (i segreti non si indovinano un carattere alla volta). */
export function same(a: string, b: string): boolean {
  const x = enc.encode(a);
  const y = enc.encode(b);
  if (x.byteLength !== y.byteLength) return false;
  return crypto.subtle.timingSafeEqual(x, y);
}

export function bearer(request: Request): string {
  const h = request.headers.get("Authorization") ?? "";
  return /^bearer /i.test(h) ? h.slice(7).trim() : "";
}

/** Impronta dell'IP per i limiti di frequenza: l'indirizzo vero non si salva da nessuna parte. */
export async function ipKey(env: Env, request: Request): Promise<string> {
  return (await hmac(env.TOKEN_KEY, "ip:" + (request.headers.get("CF-Connecting-IP") ?? "local"))).slice(0, 22);
}

/** true = si può andare avanti; senza binding (prove) non limita. */
export async function allowed(rl: RateLimit | undefined, key: string): Promise<boolean> {
  if (!rl) return true;
  try {
    return (await rl.limit({ key })).success;
  } catch {
    return true;
  }
}

export function normalizeScope(asked: string | null | undefined): string {
  const set = new Set((asked ?? "").split(/\s+/).filter((s) => (SCOPES as readonly string[]).includes(s)));
  if (set.size === 0) return DEFAULT_SCOPE;
  set.add("leggi"); // proporre senza leggere non ha senso
  return SCOPES.filter((s) => set.has(s)).join(" ");
}

function intersectScope(a: string, b: string): string {
  const bs = new Set(b.split(" "));
  return normalizeScope(a.split(" ").filter((s) => bs.has(s)).join(" "));
}

/** L'indirizzo pubblico del server, da cui dipendono issuer e risorsa (`<origin>/mcp`). */
export function resourceOf(origin: string): string {
  return origin + "/mcp";
}

// ---- utenti dell'app ----

/** Nuovo utente: id e token casuali; sul server resta solo l'impronta del token. */
export async function registerUser(env: Env): Promise<{ token: string }> {
  const owner = "u_" + random(16);
  const token = "uk_" + random(32);
  const now = Date.now();
  await env.DB.prepare("INSERT INTO users (owner, token_hash, created_at, last_seen_at) VALUES (?1, ?2, ?3, ?3)")
    .bind(owner, await sha256(token), now)
    .run();
  return { token };
}

export async function ownerOfAppToken(env: Env, token: string): Promise<{ owner: string; blocked: boolean } | null> {
  if (!token.startsWith("uk_") || token.length > 100) return null;
  const row = await env.DB.prepare("SELECT owner, blocked FROM users WHERE token_hash = ?1")
    .bind(await sha256(token))
    .first<{ owner: string; blocked: number }>();
  return row ? { owner: row.owner, blocked: row.blocked === 1 } : null;
}

// ---- client OAuth ----

export interface Client {
  id: string;
  name: string;
  redirectUris: string[];
}

function validRedirect(u: unknown): u is string {
  if (typeof u !== "string" || u.length > 500) return false;
  try {
    const url = new URL(u);
    if (url.hash) return false;
    if (url.protocol === "https:") return true;
    // App sul computer (Claude Code e simili): solo loopback
    return url.protocol === "http:" && ["localhost", "127.0.0.1", "[::1]"].includes(url.hostname);
  } catch {
    return false;
  }
}

/** Confronto esatto dell'indirizzo di ritorno; per il loopback la porta può cambiare (RFC 8252). */
export function redirectMatches(client: Client, uri: string): boolean {
  if (client.redirectUris.includes(uri)) return true;
  try {
    const u = new URL(uri);
    if (u.protocol !== "http:" || !["localhost", "127.0.0.1", "[::1]"].includes(u.hostname)) return false;
    return client.redirectUris.some((r) => {
      const x = new URL(r);
      return x.protocol === u.protocol && x.hostname === u.hostname && x.pathname === u.pathname && x.search === u.search;
    });
  } catch {
    return false;
  }
}

function cleanName(s: unknown, fallback: string): string {
  const v = typeof s === "string" ? s.replace(/[\u0000-\u001f\u007f<>]/g, "").trim().slice(0, 60) : "";
  return v || fallback;
}

export class OAuthError extends Error {
  constructor(public code: string, message: string, public status = 400) {
    super(message);
  }
}

/** Registrazione automatica (RFC 7591): la usano le AI che non hanno un documento pubblico. */
export async function registerClient(env: Env, body: Record<string, unknown>): Promise<Record<string, unknown>> {
  const uris = body.redirect_uris;
  if (!Array.isArray(uris) || uris.length === 0 || uris.length > 10 || !uris.every(validRedirect)) {
    throw new OAuthError("invalid_redirect_uri", "redirect_uris: da 1 a 10 indirizzi https (o http di loopback)");
  }
  const id = "dcr_" + random(18);
  const name = cleanName(body.client_name, "AI");
  const now = Date.now();
  await env.DB.prepare(
    "INSERT INTO oauth_clients (client_id, kind, name, redirect_uris, created_at, fetched_at) VALUES (?1, 'dcr', ?2, ?3, ?4, ?4)"
  )
    .bind(id, name, JSON.stringify(uris), now)
    .run();
  return {
    client_id: id,
    client_id_issued_at: Math.floor(now / 1000),
    client_name: name,
    redirect_uris: uris,
    grant_types: ["authorization_code", "refresh_token"],
    response_types: ["code"],
    token_endpoint_auth_method: "none",
  };
}

/** Documento pubblico del client (CIMD): l'id è un indirizzo https che descrive l'AI e i suoi indirizzi di ritorno. */
async function fetchCimd(id: string): Promise<Client> {
  const url = new URL(id);
  if (url.protocol !== "https:" || url.pathname === "/" || url.hash || url.username || /^[\d.]+$|^\[/.test(url.hostname)) {
    throw new OAuthError("invalid_client", "client_id non valido");
  }
  const r = await fetch(id, {
    headers: { Accept: "application/json", "User-Agent": "UNICUM-MCP" },
    redirect: "manual", // "error" non esiste nei Worker: un rimando si rifiuta qui sotto
    signal: AbortSignal.timeout(5000),
  });
  if (r.status >= 300 && r.status < 400) throw new OAuthError("invalid_client", "il documento del client rimanda altrove");
  if (!r.ok) throw new OAuthError("invalid_client", `documento del client non disponibile (${r.status})`);
  const text = await r.text();
  if (text.length > 20_000) throw new OAuthError("invalid_client", "documento del client troppo grande");
  let doc: Record<string, unknown>;
  try {
    doc = JSON.parse(text);
  } catch {
    throw new OAuthError("invalid_client", "documento del client non valido");
  }
  if (doc.client_id !== id) throw new OAuthError("invalid_client", "client_id del documento diverso dall'indirizzo");
  const uris = doc.redirect_uris;
  if (!Array.isArray(uris) || uris.length === 0 || uris.length > 20 || !uris.every(validRedirect)) {
    throw new OAuthError("invalid_client", "redirect_uris del documento non validi");
  }
  return { id, name: cleanName(doc.client_name, url.hostname), redirectUris: uris };
}

export async function getClient(env: Env, id: string): Promise<Client> {
  if (!id || id.length > 500) throw new OAuthError("invalid_client", "client_id mancante");
  const row = await env.DB.prepare("SELECT kind, name, redirect_uris, fetched_at FROM oauth_clients WHERE client_id = ?1")
    .bind(id)
    .first<{ kind: string; name: string; redirect_uris: string; fetched_at: number }>();
  if (row && (row.kind === "dcr" || Date.now() - row.fetched_at < CIMD_REFRESH_MS)) {
    return { id, name: row.name, redirectUris: JSON.parse(row.redirect_uris) };
  }
  if (!id.startsWith("https://")) throw new OAuthError("invalid_client", "client sconosciuto");
  const c = await fetchCimd(id);
  const now = Date.now();
  await env.DB.prepare(
    `INSERT INTO oauth_clients (client_id, kind, name, redirect_uris, created_at, fetched_at) VALUES (?1, 'cimd', ?2, ?3, ?4, ?4)
     ON CONFLICT (client_id) DO UPDATE SET name = ?2, redirect_uris = ?3, fetched_at = ?4`
  )
    .bind(id, c.name, JSON.stringify(c.redirectUris), now)
    .run();
  return c;
}

// ---- richiesta di collegamento (pagina /authorize) ----

export interface LinkRequest {
  id: string;
  pageKey: string;
  clientName: string;
  redirectUri: string;
  scope: string;
  createdAt: number;
  expiresAt: number;
}

export async function createLink(
  env: Env,
  p: { client: Client; redirectUri: string; state: string | null; codeChallenge: string; scope: string; resource: string }
): Promise<LinkRequest> {
  const now = Date.now();
  const link: LinkRequest = {
    id: random(18),
    pageKey: random(24),
    clientName: p.client.name,
    redirectUri: p.redirectUri,
    scope: p.scope,
    createdAt: now,
    expiresAt: now + LINK_TTL_MS,
  };
  await env.DB.prepare(
    `INSERT INTO link_requests (id, page_key, client_id, client_name, redirect_uri, state, code_challenge, scope, resource,
       created_at, expires_at, status) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, 'pending')`
  )
    .bind(link.id, link.pageKey, p.client.id, p.client.name, p.redirectUri, p.state, p.codeChallenge, p.scope, p.resource, now, link.expiresAt)
    .run();
  return link;
}

interface LinkRow {
  id: string;
  page_key: string;
  client_id: string;
  client_name: string;
  redirect_uri: string;
  state: string | null;
  code_challenge: string;
  scope: string;
  resource: string;
  created_at: number;
  expires_at: number;
  status: string;
  owner: string | null;
  granted_scope: string | null;
  attempts: number;
}

async function linkRow(env: Env, id: string): Promise<LinkRow | null> {
  if (!/^[A-Za-z0-9_-]{10,60}$/.test(id)) return null;
  return env.DB.prepare("SELECT * FROM link_requests WHERE id = ?1").bind(id).first<LinkRow>();
}

/** Quello che l'app mostra prima di "Consenti": quale AI, cosa chiede, da quanti secondi. */
export async function linkInfo(env: Env, id: string) {
  const r = await linkRow(env, id);
  if (!r || r.status !== "pending" || r.expires_at < Date.now()) return null;
  return {
    client: r.client_name,
    redirectHost: new URL(r.redirect_uri).hostname,
    scope: r.scope.split(" "),
    ageSeconds: Math.max(0, Math.round((Date.now() - r.created_at) / 1000)),
    expiresInSeconds: Math.max(0, Math.round((r.expires_at - Date.now()) / 1000)),
  };
}

/** L'app conferma (o rifiuta) il collegamento per il suo utente. */
/**
 * Conferma o rifiuto dall'app. Con [handoff] (pagina aperta sullo stesso telefono) il ritorno all'AI lo fa l'app:
 * riceve lei l'indirizzo con il codice e lo apre, così Android porta all'app dell'AI (App Link) invece di restare nel
 * browser, dove il sito dell'AI chiederebbe di nuovo l'accesso. La pagina allora mostra solo "continua nell'app".
 */
export async function decideLink(
  env: Env, id: string, owner: string, approve: boolean, scope: string | undefined, handoff: boolean, issuer: string
): Promise<{ redirect?: string } | null> {
  const r = await linkRow(env, id);
  if (!r || r.status !== "pending" || r.expires_at < Date.now()) return null;
  const granted = approve ? intersectScope(r.scope, normalizeScope(scope ?? r.scope)) : null;
  const status = approve ? "approved" : "denied";
  const res = await env.DB.prepare(
    "UPDATE link_requests SET status = ?2, owner = ?3, granted_scope = ?4 WHERE id = ?1 AND status = 'pending'"
  )
    .bind(id, status, approve ? owner : null, granted)
    .run();
  if ((res.meta.changes ?? 0) === 0) return null;
  if (!handoff) return {};
  const redirect = await finishLink(env, { ...r, status, owner: approve ? owner : null, granted_scope: granted }, issuer, "app");
  return redirect ? { redirect } : {};
}

/** Codice di riserva che l'app mostra all'utente (8 caratteri senza quelli che si confondono, 10 minuti). */
export async function newPairCode(env: Env, owner: string): Promise<{ code: string; expiresInSeconds: number }> {
  const alphabet = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
  const bytes = crypto.getRandomValues(new Uint8Array(8));
  let code = "";
  for (const b of bytes) code += alphabet[b % alphabet.length];
  await env.DB.batch([
    env.DB.prepare("DELETE FROM pair_codes WHERE owner = ?1").bind(owner),
    env.DB.prepare("INSERT INTO pair_codes (code_hash, owner, expires_at) VALUES (?1, ?2, ?3)").bind(
      await sha256("pair:" + code),
      owner,
      Date.now() + PAIR_TTL_MS
    ),
  ]);
  return { code, expiresInSeconds: PAIR_TTL_MS / 1000 };
}

export type CodeResult = "ok" | "wrong" | "expired" | "too_many";

/** La pagina riceve il codice scritto dall'utente: se è giusto, il collegamento è confermato per chi l'ha generato. */
export async function linkWithCode(env: Env, id: string, pageKey: string, typed: string): Promise<CodeResult> {
  const r = await linkRow(env, id);
  if (!r || !same(r.page_key, pageKey)) return "expired";
  if (r.status !== "pending" || r.expires_at < Date.now()) return "expired";
  if (r.attempts >= MAX_LINK_ATTEMPTS) return "too_many";
  await env.DB.prepare("UPDATE link_requests SET attempts = attempts + 1 WHERE id = ?1").bind(id).run();
  const code = typed.toUpperCase().replace(/[^A-Z0-9]/g, "");
  if (code.length !== 8) return "wrong";
  const hash = await sha256("pair:" + code);
  const pc = await env.DB.prepare("SELECT owner, expires_at FROM pair_codes WHERE code_hash = ?1")
    .bind(hash)
    .first<{ owner: string; expires_at: number }>();
  if (!pc || pc.expires_at < Date.now()) return "wrong";
  await env.DB.prepare("DELETE FROM pair_codes WHERE code_hash = ?1").bind(hash).run();
  return (await decideLink(env, id, pc.owner, true, undefined, false, "")) ? "ok" : "expired";
}

export type LinkStatus =
  | { status: "pending"; expiresInSeconds: number }
  | { status: "expired" }
  | { status: "app" }
  | { status: "done"; redirect: string };

function withParams(uri: string, params: Record<string, string | null>): string {
  const u = new URL(uri);
  for (const [k, v] of Object.entries(params)) if (v !== null) u.searchParams.set(k, v);
  return u.toString();
}

/**
 * La pagina chiede com'è andata. Quando l'app ha confermato, crea il codice OAuth (una volta sola) e dà l'indirizzo
 * a cui tornare dall'AI; se l'utente ha rifiutato, torna con access_denied.
 */
export async function linkStatus(env: Env, id: string, pageKey: string, issuer: string): Promise<LinkStatus> {
  const r = await linkRow(env, id);
  if (!r || !same(r.page_key, pageKey)) return { status: "expired" };
  if (r.status === "pending") {
    if (r.expires_at < Date.now()) return { status: "expired" };
    return { status: "pending", expiresInSeconds: Math.round((r.expires_at - Date.now()) / 1000) };
  }
  if (r.status === "app") return { status: "app" };
  if (r.status === "denied" || r.status === "approved") {
    const redirect = await finishLink(env, r, issuer, "done");
    return redirect ? { status: "done", redirect } : { status: "expired" };
  }
  return { status: "expired" };
}

/**
 * Chiude la richiesta e prepara l'indirizzo di ritorno all'AI (con il codice, o con access_denied).
 * Chiude prima di creare il codice: se pagina e app chiedono insieme, uno solo lo riceve.
 */
async function finishLink(env: Env, r: LinkRow, issuer: string, closed: "done" | "app"): Promise<string | null> {
  const res = await env.DB.prepare("UPDATE link_requests SET status = ?3 WHERE id = ?1 AND status = ?2").bind(r.id, r.status, closed).run();
  if ((res.meta.changes ?? 0) === 0) return null;
  if (r.status === "denied") return withParams(r.redirect_uri, { error: "access_denied", state: r.state, iss: issuer });
  const code = random(32);
  await env.DB.prepare(
    `INSERT INTO auth_codes (code_hash, owner, client_id, client_name, redirect_uri, code_challenge, scope, resource, expires_at)
     VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9)`
  )
    .bind(await sha256(code), r.owner, r.client_id, r.client_name, r.redirect_uri, r.code_challenge, r.granted_scope ?? r.scope, r.resource, Date.now() + CODE_TTL_MS)
    .run();
  return withParams(r.redirect_uri, { code, state: r.state, iss: issuer });
}

// ---- token ----

interface AccessClaims {
  g: string; // id del collegamento
  o: string; // utente
  s: string; // permessi
  a: string; // risorsa (audience)
  e: number; // scadenza, secondi
}

async function signAccess(env: Env, c: AccessClaims): Promise<string> {
  const body = b64url(enc.encode(JSON.stringify(c)));
  return `ua1.${body}.${await hmac(env.TOKEN_KEY, "access:" + body)}`;
}

export interface AccessContext {
  owner: string;
  grantId: string;
  scope: string[];
}

/**
 * Token di accesso dell'AI: firma, scadenza, risorsa giusta (solo questo /mcp) e collegamento ancora attivo
 * (scollegato = token inutile subito, senza aspettare la scadenza).
 */
export async function verifyAccess(env: Env, token: string, resource: string): Promise<AccessContext | null> {
  const parts = token.split(".");
  if (parts.length !== 3 || parts[0] !== "ua1" || token.length > 1000) return null;
  if (!same(parts[2], await hmac(env.TOKEN_KEY, "access:" + parts[1]))) return null;
  let c: AccessClaims;
  try {
    c = JSON.parse(new TextDecoder().decode(fromB64url(parts[1])));
  } catch {
    return null;
  }
  if (typeof c.e !== "number" || c.e * 1000 < Date.now() || c.a !== resource) return null;
  const g = await env.DB.prepare("SELECT owner, scope FROM grants WHERE id = ?1").bind(c.g).first<{ owner: string; scope: string }>();
  if (!g || g.owner !== c.o) return null;
  return { owner: g.owner, grantId: c.g, scope: intersectScope(c.s, g.scope).split(" ") };
}

async function issueTokens(env: Env, g: { id: string; owner: string; scope: string; resource: string }, refresh: string) {
  return {
    access_token: await signAccess(env, { g: g.id, o: g.owner, s: g.scope, a: g.resource, e: Math.floor(Date.now() / 1000) + ACCESS_TTL_S }),
    token_type: "Bearer",
    expires_in: ACCESS_TTL_S,
    refresh_token: refresh,
    scope: g.scope,
  };
}

function base64urlSha256Matches(verifier: string, challenge: string): Promise<boolean> {
  return crypto.subtle.digest("SHA-256", enc.encode(verifier)).then((d) => same(b64url(d), challenge));
}

/** Endpoint /token: codice OAuth → token, oppure refresh token → token nuovi (il refresh cambia a ogni uso). */
export async function token(env: Env, form: URLSearchParams, resource: string): Promise<Record<string, unknown>> {
  const grantType = form.get("grant_type");
  const clientId = form.get("client_id") ?? "";
  const asked = form.get("resource");
  if (asked !== null && asked.replace(/\/$/, "") !== resource) throw new OAuthError("invalid_target", "resource diversa da questo server");

  if (grantType === "authorization_code") {
    const code = form.get("code") ?? "";
    const verifier = form.get("code_verifier") ?? "";
    if (!code || !/^[A-Za-z0-9._~-]{43,128}$/.test(verifier)) throw new OAuthError("invalid_request", "manca code o code_verifier");
    const hash = await sha256(code);
    // Il codice si cancella subito: una volta sola, anche se le prove dopo falliscono
    const row = await env.DB.prepare("DELETE FROM auth_codes WHERE code_hash = ?1 RETURNING *").bind(hash).first<{
      owner: string;
      client_id: string;
      client_name: string;
      redirect_uri: string;
      code_challenge: string;
      scope: string;
      resource: string;
      expires_at: number;
    }>();
    if (!row || row.expires_at < Date.now()) throw new OAuthError("invalid_grant", "codice non valido o scaduto");
    if (row.client_id !== clientId) throw new OAuthError("invalid_grant", "client diverso");
    if (form.get("redirect_uri") !== row.redirect_uri) throw new OAuthError("invalid_grant", "redirect_uri diverso");
    if (!(await base64urlSha256Matches(verifier, row.code_challenge))) throw new OAuthError("invalid_grant", "code_verifier sbagliato");
    if (row.resource !== resource) throw new OAuthError("invalid_grant", "risorsa diversa");
    const user = await env.DB.prepare("SELECT owner FROM users WHERE owner = ?1").bind(row.owner).first();
    if (!user) throw new OAuthError("invalid_grant", "utente non più esistente");
    const refresh = "ur_" + random(32);
    const now = Date.now();
    const g = { id: "g_" + random(12), owner: row.owner, scope: row.scope, resource };
    await env.DB.prepare(
      `INSERT INTO grants (id, owner, client_id, client_name, scope, resource, created_at, last_used_at, refresh_hash, refresh_expires_at)
       VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?7, ?8, ?9)`
    )
      .bind(g.id, g.owner, row.client_id, row.client_name, g.scope, resource, now, await sha256(refresh), now + REFRESH_TTL_MS)
      .run();
    return issueTokens(env, g, refresh);
  }

  if (grantType === "refresh_token") {
    const old = form.get("refresh_token") ?? "";
    if (!old.startsWith("ur_")) throw new OAuthError("invalid_grant", "refresh token non valido");
    const row = await env.DB.prepare("SELECT * FROM grants WHERE refresh_hash = ?1").bind(await sha256(old)).first<{
      id: string;
      owner: string;
      client_id: string;
      scope: string;
      resource: string;
      refresh_expires_at: number;
    }>();
    if (!row || row.refresh_expires_at < Date.now()) throw new OAuthError("invalid_grant", "refresh token non valido o scaduto");
    if (clientId && row.client_id !== clientId) throw new OAuthError("invalid_grant", "client diverso");
    const scope = form.get("scope") ? intersectScope(normalizeScope(form.get("scope")), row.scope) : row.scope;
    const refresh = "ur_" + random(32);
    const now = Date.now();
    const res = await env.DB.prepare(
      "UPDATE grants SET refresh_hash = ?3, refresh_expires_at = ?4, last_used_at = ?5, scope = ?6 WHERE id = ?1 AND refresh_hash = ?2"
    )
      .bind(row.id, await sha256(old), await sha256(refresh), now + REFRESH_TTL_MS, now, scope)
      .run();
    if ((res.meta.changes ?? 0) === 0) throw new OAuthError("invalid_grant", "refresh token già usato");
    return issueTokens(env, { id: row.id, owner: row.owner, scope, resource: row.resource }, refresh);
  }

  throw new OAuthError("unsupported_grant_type", "grant_type non supportato");
}

// ---- gestione dall'app ----

export async function listGrants(env: Env, owner: string) {
  const { results } = await env.DB.prepare(
    "SELECT id, client_name, scope, created_at, last_used_at FROM grants WHERE owner = ?1 ORDER BY created_at"
  )
    .bind(owner)
    .all<{ id: string; client_name: string; scope: string; created_at: number; last_used_at: number }>();
  return results.map((g) => ({ id: g.id, client: g.client_name, scope: g.scope.split(" "), createdAt: g.created_at, lastUsedAt: g.last_used_at }));
}

export async function revokeGrant(env: Env, owner: string, id: string): Promise<boolean> {
  const r = await env.DB.prepare("DELETE FROM grants WHERE owner = ?1 AND id = ?2").bind(owner, id).run();
  return (r.meta.changes ?? 0) > 0;
}

// ---- metadati ----

export function protectedResourceMetadata(origin: string) {
  return {
    resource: resourceOf(origin),
    authorization_servers: [origin],
    scopes_supported: [...SCOPES],
    bearer_methods_supported: ["header"],
    resource_name: "UNICUM",
    resource_documentation: "https://peol-13.github.io/unicum/",
  };
}

export function authorizationServerMetadata(origin: string) {
  return {
    issuer: origin,
    authorization_endpoint: origin + "/authorize",
    token_endpoint: origin + "/token",
    registration_endpoint: origin + "/register",
    scopes_supported: [...SCOPES],
    response_types_supported: ["code"],
    response_modes_supported: ["query"],
    grant_types_supported: ["authorization_code", "refresh_token"],
    token_endpoint_auth_methods_supported: ["none"],
    code_challenge_methods_supported: ["S256"],
    client_id_metadata_document_supported: true,
    authorization_response_iss_parameter_supported: true,
    service_documentation: "https://peol-13.github.io/unicum/",
  };
}
