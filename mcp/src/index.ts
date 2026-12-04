// UNICUM MCP: l'app manda una copia dei dati (/api/sync), l'AI li legge e chiede scritture (/mcp/<segreto>),
// l'app prende le richieste, le fa confermare all'utente e dice com'è andata (/api/writes/ack).

import { handleMcp } from "./mcp";
import { Env, OWNER, Snapshot, ackWrites, listWrites, saveSnapshot } from "./store";

/** Confronto a tempo costante (i token non si indovinano un carattere alla volta). */
function same(a: string, b: string): boolean {
  const enc = new TextEncoder();
  const x = enc.encode(a);
  const y = enc.encode(b);
  if (x.byteLength !== y.byteLength) return false;
  return crypto.subtle.timingSafeEqual(x, y);
}

function bearer(request: Request): string {
  const h = request.headers.get("Authorization") ?? "";
  return h.startsWith("Bearer ") ? h.slice(7).trim() : "";
}

const MAX_SYNC_BYTES = 30_000_000;

async function handleApi(request: Request, env: Env, path: string): Promise<Response> {
  if (!env.APP_TOKEN || !same(bearer(request), env.APP_TOKEN)) return new Response("Unauthorized", { status: 401 });
  const owner = OWNER;

  if (path === "/api/sync" && request.method === "POST") {
    const len = Number(request.headers.get("Content-Length") ?? "0");
    if (len > MAX_SYNC_BYTES) return new Response("Payload Too Large", { status: 413 });
    let snap: Snapshot;
    try {
      snap = (await request.json()) as Snapshot;
    } catch {
      return new Response("Bad Request", { status: 400 });
    }
    if (!snap || snap.schema !== 1) return new Response("Unsupported schema", { status: 400 });
    const stored = await saveSnapshot(env, owner, snap);
    // Solo conteggi nei log (mai dati): servono a vedere quanto scrive ogni invio
    console.log(JSON.stringify({ sync: snap.full ? "completa" : "differenze", ...stored }));
    const writes = await listWrites(env, owner, "pending", 100);
    return Response.json({ ok: true, stored, writes: writes.reverse() });
  }

  if (path === "/api/writes" && request.method === "GET") {
    const writes = await listWrites(env, owner, "pending", 100);
    return Response.json({ writes: writes.reverse() });
  }

  if (path === "/api/writes/ack" && request.method === "POST") {
    let body: { results?: Array<{ id: string; status: "applied" | "rejected"; message?: string }> };
    try {
      body = await request.json();
    } catch {
      return new Response("Bad Request", { status: 400 });
    }
    const n = await ackWrites(env, owner, Array.isArray(body?.results) ? body.results : []);
    return Response.json({ ok: true, updated: n });
  }

  return new Response("Not Found", { status: 404 });
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);
    const path = url.pathname.replace(/\/+$/, "") || "/";

    if (path === "/") return new Response("UNICUM MCP", { headers: { "Content-Type": "text/plain; charset=utf-8" } });

    if (path.startsWith("/mcp/")) {
      const secret = decodeURIComponent(path.slice(5));
      if (!env.MCP_SECRET || !same(secret, env.MCP_SECRET)) return new Response("Not Found", { status: 404 });
      return handleMcp(request, env, OWNER);
    }

    if (path.startsWith("/api/")) return handleApi(request, env, path);

    return new Response("Not Found", { status: 404 });
  },
} satisfies ExportedHandler<Env>;
