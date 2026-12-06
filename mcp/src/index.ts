// UNICUM MCP. Due lati:
// - l'app: si registra (/api/register), manda una copia dei dati (/api/sync), prende le richieste dell'AI
//   (/api/writes, /api/writes/ack), conferma i collegamenti e li gestisce (/api/link, /api/links, /api/account);
// - le AI: OAuth 2.1 (/.well-known/*, /register, /authorize, /token) e poi /mcp con il token del collegamento.
// La pagina di collegamento aspetta la conferma dall'app: link /collega/<id> (App Link o QR) o codice dell'app.

import {
  OAuthError,
  allowed,
  authorizationServerMetadata,
  bearer,
  createLink,
  decideLink,
  getClient,
  ipKey,
  linkInfo,
  linkStatus,
  linkWithCode,
  listGrants,
  newPairCode,
  normalizeScope,
  ownerOfAppToken,
  protectedResourceMetadata,
  redirectMatches,
  registerClient,
  registerUser,
  resourceOf,
  revokeGrant,
  token as tokenEndpoint,
  verifyAccess,
} from "./auth";
import { handleMcp } from "./mcp";
import { PAGE_HEADERS, authorizePage, errorPage, linkFallbackPage } from "./page";
import { Env, Snapshot, ackWrites, cleanup, deleteOwner, listWrites, saveSnapshot } from "./store";

const MAX_SYNC_BYTES = 10_000_000;

/** Le AI conosciute che potrebbero chiamare /mcp da un browser; le altre chiamano dal loro server, senza Origin. */
const KNOWN_ORIGINS = [
  "https://claude.ai",
  "https://claude.com",
  "https://chatgpt.com",
  "https://chat.openai.com",
  "https://chat.mistral.ai",
  "https://gemini.google.com",
];

function originAllowed(env: Env, origin: string | null, self: string): boolean {
  if (origin === null) return true;
  if (origin === self || KNOWN_ORIGINS.includes(origin)) return true;
  if ((env.ALLOWED_ORIGINS ?? "").split(",").map((s) => s.trim()).includes(origin)) return true;
  // Strumenti di prova sul computer (es. MCP Inspector)
  return /^http:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/.test(origin);
}

const CORS_HEADERS = "Authorization, Content-Type, Accept, MCP-Protocol-Version, Mcp-Method, Mcp-Name";

function cors(origin: string | null): Record<string, string> {
  return origin
    ? {
        "Access-Control-Allow-Origin": origin,
        "Access-Control-Allow-Headers": CORS_HEADERS,
        "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
        "Access-Control-Expose-Headers": "WWW-Authenticate",
        Vary: "Origin",
      }
    : {};
}

const PUBLIC_CORS = { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": CORS_HEADERS };

function json(value: unknown, status = 200, headers: Record<string, string> = {}): Response {
  return Response.json(value, { status, headers: { "Cache-Control": "no-store", ...headers } });
}

function oauthError(e: unknown): Response {
  if (e instanceof OAuthError) return json({ error: e.code, error_description: e.message }, e.status, PUBLIC_CORS);
  console.error("oauth", e instanceof Error ? e.message : "errore");
  return json({ error: "server_error" }, 500, PUBLIC_CORS);
}

async function readJson<T>(request: Request): Promise<T | null> {
  try {
    return (await request.json()) as T;
  } catch {
    return null;
  }
}

// ---- lato app ----

async function handleApi(request: Request, env: Env, path: string, origin: string): Promise<Response> {
  if (path === "/api/register" && request.method === "POST") {
    if (!(await allowed(env.RL_AUTH, "reg:" + (await ipKey(env, request))))) return json({ error: "troppe richieste" }, 429);
    return json(await registerUser(env), 201);
  }

  const user = await ownerOfAppToken(env, bearer(request));
  if (!user) return new Response("Unauthorized", { status: 401 });
  const owner = user.owner;
  if (!(await allowed(env.RL_APP, "app:" + owner))) return json({ error: "troppe richieste" }, 429);

  if (path === "/api/sync" && request.method === "POST") {
    if (user.blocked) return json({ error: "spazio esaurito" }, 413);
    const len = Number(request.headers.get("Content-Length") ?? "0");
    if (len > MAX_SYNC_BYTES) return new Response("Payload Too Large", { status: 413 });
    const text = await request.text();
    if (text.length > MAX_SYNC_BYTES) return new Response("Payload Too Large", { status: 413 });
    let snap: Snapshot;
    try {
      snap = JSON.parse(text) as Snapshot;
    } catch {
      return new Response("Bad Request", { status: 400 });
    }
    if (!snap || snap.schema !== 1) return new Response("Unsupported schema", { status: 400 });
    const stored = await saveSnapshot(env, owner, snap);
    // Solo conteggi nei log: mai dati né identificativi
    console.log(JSON.stringify({ sync: snap.full ? "completa" : "differenze", ...stored }));
    const writes = await listWrites(env, owner, "pending", 100);
    return json({ ok: true, stored, writes: writes.reverse() });
  }

  if (path === "/api/writes" && request.method === "GET") {
    const writes = await listWrites(env, owner, "pending", 100);
    return json({ writes: writes.reverse() });
  }

  if (path === "/api/writes/ack" && request.method === "POST") {
    const body = await readJson<{ results?: Array<{ id: string; status: "applied" | "rejected"; message?: string }> }>(request);
    if (!body) return new Response("Bad Request", { status: 400 });
    const n = await ackWrites(env, owner, Array.isArray(body.results) ? body.results.slice(0, 200) : []);
    return json({ ok: true, updated: n });
  }

  // Codice di riserva da scrivere nella pagina di collegamento
  if (path === "/api/pair-code" && request.method === "POST") return json(await newPairCode(env, owner));

  // Collegamento aperto dal link /collega/<id>: l'app mostra cosa chiede l'AI e poi conferma o rifiuta
  const link = /^\/api\/link\/([A-Za-z0-9_-]{10,60})$/.exec(path);
  if (link && request.method === "GET") {
    const info = await linkInfo(env, link[1]);
    return info ? json(info) : json({ error: "scaduto" }, 404);
  }
  if (link && request.method === "POST") {
    const body = await readJson<{ approve?: boolean; scope?: string; handoff?: boolean }>(request);
    if (!body || typeof body.approve !== "boolean") return new Response("Bad Request", { status: 400 });
    const done = await decideLink(
      env, link[1], owner, body.approve, typeof body.scope === "string" ? body.scope : undefined, body.handoff === true, origin
    );
    return done ? json({ ok: true, ...done }) : json({ error: "scaduto" }, 404);
  }

  // AI collegate: elenco e scollegamento di una
  if (path === "/api/links" && request.method === "GET") return json({ links: await listGrants(env, owner) });
  const grant = /^\/api\/links\/([A-Za-z0-9_-]{3,40})$/.exec(path);
  if (grant && request.method === "DELETE") return json({ ok: await revokeGrant(env, owner, grant[1]) });

  // "Scollega e cancella": via tutto, anche l'utente (il token dell'app smette di valere)
  if (path === "/api/account" && request.method === "DELETE") {
    await deleteOwner(env, owner);
    return json({ ok: true });
  }

  return new Response("Not Found", { status: 404 });
}

// ---- lato AI ----

function unauthorized(origin: string, extra: Record<string, string>): Response {
  return new Response("Unauthorized", {
    status: 401,
    headers: {
      ...extra,
      "WWW-Authenticate": `Bearer resource_metadata="${origin}/.well-known/oauth-protected-resource/mcp", scope="leggi proponi"`,
    },
  });
}

async function handleAuthorize(request: Request, env: Env, url: URL, origin: string): Promise<Response> {
  if (!(await allowed(env.RL_AUTH, "authz:" + (await ipKey(env, request))))) return errorPage(request, "Troppe richieste: riprova tra un minuto.", 429);
  const q = url.searchParams;
  const clientId = q.get("client_id") ?? "";
  const redirectUri = q.get("redirect_uri") ?? "";
  let client;
  try {
    client = await getClient(env, clientId);
  } catch (e) {
    // Solo l'id del client (pubblico, non dell'utente) e il motivo: serve a capire perché un'AI non si collega
    console.warn("authorize rifiutato", clientId.slice(0, 120), e instanceof Error ? e.message : "");
    return errorPage(request, e instanceof OAuthError ? e.message : "client non valido");
  }
  // Senza un indirizzo di ritorno registrato non si rimanda da nessuna parte (niente redirect aperti)
  if (!redirectMatches(client, redirectUri)) return errorPage(request, "redirect_uri non registrato per questo client");
  const state = q.get("state");
  const back = (error: string, description: string) => {
    const u = new URL(redirectUri);
    u.searchParams.set("error", error);
    u.searchParams.set("error_description", description);
    if (state !== null) u.searchParams.set("state", state);
    u.searchParams.set("iss", origin);
    return Response.redirect(u.toString(), 302);
  };
  if (q.get("response_type") !== "code") return back("unsupported_response_type", "solo response_type=code");
  const challenge = q.get("code_challenge") ?? "";
  if (q.get("code_challenge_method") !== "S256" || !/^[A-Za-z0-9_-]{43}$/.test(challenge)) {
    return back("invalid_request", "serve PKCE con S256");
  }
  const resource = resourceOf(origin);
  const asked = q.get("resource");
  if (asked !== null && asked.replace(/\/$/, "") !== resource) return back("invalid_target", "resource diversa da questo server");
  if (state !== null && state.length > 1000) return back("invalid_request", "state troppo lungo");
  const scope = normalizeScope(q.get("scope"));
  const link = await createLink(env, { client, redirectUri, state, codeChallenge: challenge, scope, resource });
  return authorizePage(request, {
    id: link.id,
    pageKey: link.pageKey,
    clientName: client.name,
    redirectHost: new URL(redirectUri).hostname,
    readOnly: !scope.includes("proponi"),
    appLink: `${origin}/collega/${link.id}`,
    expiresInSeconds: Math.round((link.expiresAt - Date.now()) / 1000),
  });
}

/** App Link: Android apre UNICUM per gli indirizzi /collega/* se questo file elenca la firma dell'app. */
function assetLinks(env: Env): Response {
  const certs = (env.APP_CERT_SHA256 ?? "").split(",").map((s) => s.trim()).filter(Boolean);
  return json(
    certs.length === 0
      ? []
      : [
          {
            relation: ["delegate_permission/common.handle_all_urls"],
            target: { namespace: "android_app", package_name: "io.github.peol13.unicum", sha256_cert_fingerprints: certs },
          },
        ],
    200,
    { "Cache-Control": "public, max-age=3600" }
  );
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);
    const origin = url.origin;
    const path = url.pathname.replace(/\/+$/, "") || "/";
    if (!env.TOKEN_KEY || env.TOKEN_KEY.length < 32) return new Response("Server non configurato", { status: 500 });

    try {
      if (path === "/") return new Response("UNICUM MCP", { headers: { "Content-Type": "text/plain; charset=utf-8" } });

      // ---- metadati OAuth (anche con il percorso della risorsa in coda, come vuole RFC 9728) ----
      if (path === "/.well-known/oauth-protected-resource" || path === "/.well-known/oauth-protected-resource/mcp") {
        return json(protectedResourceMetadata(origin), 200, { ...PUBLIC_CORS, "Cache-Control": "public, max-age=3600" });
      }
      if (
        path === "/.well-known/oauth-authorization-server" ||
        path === "/.well-known/openid-configuration" ||
        path === "/.well-known/oauth-authorization-server/mcp"
      ) {
        return json(authorizationServerMetadata(origin), 200, { ...PUBLIC_CORS, "Cache-Control": "public, max-age=3600" });
      }
      if (path === "/.well-known/assetlinks.json") return assetLinks(env);

      if (request.method === "OPTIONS") {
        const o = request.headers.get("Origin");
        if (!originAllowed(env, o, origin)) return new Response(null, { status: 403 });
        return new Response(null, { status: 204, headers: path === "/mcp" ? cors(o) : PUBLIC_CORS });
      }

      // ---- OAuth ----
      if (path === "/register" && request.method === "POST") {
        if (!(await allowed(env.RL_AUTH, "dcr:" + (await ipKey(env, request))))) return json({ error: "slow_down" }, 429, PUBLIC_CORS);
        const body = await readJson<Record<string, unknown>>(request);
        if (!body) return json({ error: "invalid_client_metadata" }, 400, PUBLIC_CORS);
        try {
          return json(await registerClient(env, body), 201, PUBLIC_CORS);
        } catch (e) {
          return oauthError(e);
        }
      }
      if (path === "/authorize" && request.method === "GET") return handleAuthorize(request, env, url, origin);
      if (path === "/token" && request.method === "POST") {
        const form = new URLSearchParams(await request.text());
        try {
          return json(await tokenEndpoint(env, form, resourceOf(origin)), 200, { ...PUBLIC_CORS, Pragma: "no-cache" });
        } catch (e) {
          return oauthError(e);
        }
      }

      // ---- pagina di collegamento ----
      if (path === "/collega/stato" && request.method === "POST") {
        const b = await readJson<{ id?: string; k?: string }>(request);
        if (!b || typeof b.id !== "string" || typeof b.k !== "string") return json({ status: "expired" }, 400);
        return json(await linkStatus(env, b.id, b.k, origin));
      }
      if (path === "/collega/codice" && request.method === "POST") {
        if (!(await allowed(env.RL_AUTH, "code:" + (await ipKey(env, request))))) return json({ result: "too_many" }, 429);
        const b = await readJson<{ id?: string; k?: string; code?: string }>(request);
        if (!b || typeof b.id !== "string" || typeof b.k !== "string" || typeof b.code !== "string") return json({ result: "expired" }, 400);
        return json({ result: await linkWithCode(env, b.id, b.k, b.code.slice(0, 20)) });
      }
      const collega = /^\/collega\/([A-Za-z0-9_-]{10,60})$/.exec(path);
      if (collega && request.method === "GET") {
        // Si arriva qui solo se il link non ha aperto l'app: spiega cosa fare
        return linkFallbackPage(request, (await linkInfo(env, collega[1])) !== null);
      }

      // ---- MCP ----
      if (path === "/mcp") {
        const o = request.headers.get("Origin");
        if (!originAllowed(env, o, origin)) return new Response("Forbidden", { status: 403 });
        const extra = cors(o);
        const ctx = await verifyAccess(env, bearer(request), resourceOf(origin));
        if (!ctx) return unauthorized(origin, extra);
        if (request.method !== "POST") {
          // Niente flusso SSE dal server né sessioni: GET e DELETE non servono
          return new Response("Method Not Allowed", { status: 405, headers: { ...extra, Allow: "POST" } });
        }
        if (!(await allowed(env.RL_MCP, "mcp:" + ctx.grantId))) return json({ error: "troppe richieste" }, 429, extra);
        return handleMcp(request, env, ctx, extra);
      }

      if (path.startsWith("/api/")) return handleApi(request, env, path, origin);

      return new Response("Not Found", { status: 404 });
    } catch (e) {
      console.error("errore", e instanceof Error ? e.message : "sconosciuto");
      return new Response("Errore interno", { status: 500 });
    }
  },

  async scheduled(_event: ScheduledController, env: Env): Promise<void> {
    console.log(JSON.stringify({ pulizia: await cleanup(env) }));
  },
} satisfies ExportedHandler<Env>;
