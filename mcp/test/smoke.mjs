// Prova del server avviato in locale (`npm run dev`): due utenti separati, collegamento OAuth completo come farebbe
// Claude (registrazione, pagina, conferma dall'app o codice, PKCE, token), strumenti MCP nelle due versioni del
// protocollo, richieste di scrittura, sola lettura, refresh, scollegamento e cancellazione.
// Uso: node test/smoke.mjs [indirizzo]

import { createHash, randomBytes } from "node:crypto";

const BASE = process.argv[2] ?? "http://127.0.0.1:8787";
const MCP = `${BASE}/mcp`;
const REDIRECT = "https://claude.ai/api/mcp/auth_callback";

let failures = 0;
function check(name, ok, extra) {
  console.log(`${ok ? "ok  " : "NO  "} ${name}${ok ? "" : " → " + JSON.stringify(extra)?.slice(0, 600)}`);
  if (!ok) failures++;
}

async function api(path, body, method = "POST", token) {
  const r = await fetch(BASE + path, {
    method,
    headers: { "Content-Type": "application/json", ...(token ? { Authorization: `Bearer ${token}` } : {}) },
    body: body ? JSON.stringify(body) : undefined,
  });
  return { status: r.status, json: r.headers.get("content-type")?.includes("json") ? await r.json() : await r.text() };
}

const b64url = (b) => b.toString("base64").replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");

/**
 * Collegamento completo di un'AI all'utente dell'app [appToken]; [via] = "app" (App Link, ritorno dalla pagina),
 * "handoff" (App Link sullo stesso telefono: il ritorno all'AI lo apre l'app) o "codice".
 */
async function connect(clientId, appToken, { via = "app", scope, readOnlyInApp = false } = {}) {
  const verifier = b64url(randomBytes(32));
  const challenge = b64url(createHash("sha256").update(verifier).digest());
  const state = "st-" + Math.random();
  const q = new URLSearchParams({
    response_type: "code", client_id: clientId, redirect_uri: REDIRECT, code_challenge: challenge,
    code_challenge_method: "S256", state, resource: MCP, ...(scope ? { scope } : {}),
  });
  const page = await fetch(`${BASE}/authorize?${q}`);
  const html = await page.text();
  const m = /var id="([^"]+)",k="([^"]+)"/.exec(html);
  if (!m) return { error: "pagina senza id", status: page.status, html: html.slice(0, 300) };
  const [, id, k] = m;
  let redirect;
  if (via === "app" || via === "handoff") {
    const info = await api(`/api/link/${id}`, null, "GET", appToken);
    if (info.status !== 200) return { error: "info", info };
    const ok = await api(
      `/api/link/${id}`,
      { approve: true, ...(readOnlyInApp ? { scope: "leggi" } : {}), ...(via === "handoff" ? { handoff: true } : {}) },
      "POST",
      appToken
    );
    if (ok.status !== 200) return { error: "approva", ok };
    if (via === "handoff") {
      if (!ok.json.redirect) return { error: "handoff senza ritorno", ok };
      redirect = ok.json.redirect;
    } else if (ok.json.redirect) return { error: "ritorno dato all'app senza handoff", ok };
  } else {
    const code = await api("/api/pair-code", {}, "POST", appToken);
    const r = await api("/collega/codice", { id, k, code: code.json.code.toLowerCase().replace(/(....)/, "$1-") });
    if (r.json.result !== "ok") return { error: "codice", r };
  }
  const st = await api("/collega/stato", { id, k });
  if (via === "handoff") {
    if (st.json.status !== "app" || st.json.redirect) return { error: "stato dopo handoff", st };
  } else {
    if (st.json.status !== "done") return { error: "stato", st };
    redirect = st.json.redirect;
  }
  const back = new URL(redirect);
  if (back.searchParams.get("state") !== state || back.searchParams.get("iss") !== BASE) return { error: "ritorno", back: back.toString() };
  const tok = await fetch(`${BASE}/token`, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "authorization_code", code: back.searchParams.get("code"), redirect_uri: REDIRECT,
      client_id: clientId, code_verifier: verifier, resource: MCP,
    }),
  });
  const t = await tok.json();
  return { ...t, code: back.searchParams.get("code"), verifier, id, k };
}

let rpcId = 0;
async function rpc(token, method, params = {}, { modern = false, headers = {} } = {}) {
  const h = { "Content-Type": "application/json", Accept: "application/json, text/event-stream", Authorization: `Bearer ${token}`, ...headers };
  if (modern) {
    params = { ...params, _meta: { "io.modelcontextprotocol/protocolVersion": "2026-07-28", "io.modelcontextprotocol/clientCapabilities": {}, "io.modelcontextprotocol/clientInfo": { name: "test", version: "1" } } };
    h["MCP-Protocol-Version"] = h["MCP-Protocol-Version"] ?? "2026-07-28";
    h["Mcp-Method"] = h["Mcp-Method"] ?? method;
    if (method === "tools/call") h["Mcp-Name"] = h["Mcp-Name"] ?? params.name;
  }
  const r = await fetch(MCP, { method: "POST", headers: h, body: JSON.stringify({ jsonrpc: "2.0", id: ++rpcId, method, params }) });
  const body = r.headers.get("content-type")?.includes("json") ? await r.json() : null;
  return { status: r.status, ...body };
}

async function call(token, name, args = {}, opts) {
  const r = await rpc(token, "tools/call", { name, arguments: args }, opts);
  const text = r.result?.content?.[0]?.text;
  return { isError: !!r.result?.isError, text, data: r.result?.isError || !text ? null : JSON.parse(text), raw: r };
}

const snapshot = (name) => ({
  schema: 1,
  generatedAt: Date.now(),
  appVersion: "1.5.0-test",
  timeZone: "Europe/Rome",
  full: true,
  profile: { sesso: "M", eta: 21, pesoKg: 70, nome: name },
  plan: {
    source: "app",
    runs: [
      { id: "n-1", nome: "Facile 8 km", data: "2026-12-01", tipo: "Facile", stato: "Completata", km: 8, sport: "corsa" },
      { id: "n-2", nome: "Ripetute", data: "2026-12-05", tipo: "Intervalli", stato: "Da fare", struttura: "6x800 m" },
    ],
  },
  mealPlan: { days: { "2026-12-04": { Pranzo: [{ nome: "Riso", grammi: 80 }] } } },
  days: [
    { date: "2026-12-01", energia: { mangiateKcal: 2100 }, pasti: [{ pasto: "Pranzo", nome: "Pasta", grammi: 100, kcal: 350 }], sonno: { minuti: 450 } },
    { date: "2026-12-02", energia: { mangiateKcal: 2500 }, sonno: { minuti: 380 }, metriche: { hrv_night: 62 } },
    { date: "2001-01-01", energia: { mangiateKcal: 1 } },
  ],
  workouts: [{ id: "hc-abc", date: "2026-12-01", sport: "corsa", km: 8.1, minuti: 45, splits: [{ km: 1, ritmo: "5:30" }], hrZones: [1, 2, 3] }],
});

// ---- base e metadati ----
check("radice risponde", (await fetch(BASE + "/")).status === 200);
const prm = await (await fetch(`${BASE}/.well-known/oauth-protected-resource/mcp`)).json();
check("metadati risorsa", prm.resource === MCP && prm.authorization_servers?.[0] === BASE, prm);
const asm = await (await fetch(`${BASE}/.well-known/oauth-authorization-server`)).json();
check(
  "metadati autorizzazione",
  asm.issuer === BASE && asm.code_challenge_methods_supported?.includes("S256") && asm.client_id_metadata_document_supported === true &&
    asm.token_endpoint_auth_methods_supported?.includes("none"),
  asm
);
const noTok = await fetch(MCP, { method: "POST", headers: { "Content-Type": "application/json" }, body: "{}" });
check("mcp senza token = 401 con resource_metadata", noTok.status === 401 && /resource_metadata="[^"]+oauth-protected-resource/.test(noTok.headers.get("www-authenticate") ?? ""), noTok.status);
check("vecchio indirizzo segreto non esiste più", (await fetch(`${BASE}/mcp/prova-mcp`, { method: "POST", body: "{}" })).status === 404);
check("assetlinks.json risponde", (await fetch(`${BASE}/.well-known/assetlinks.json`)).status === 200);

// ---- utenti dell'app ----
const A = (await api("/api/register")).json.token;
const B = (await api("/api/register")).json.token;
check("due utenti registrati", A?.startsWith("uk_") && B?.startsWith("uk_") && A !== B, { A, B });
check("sync senza token = 401", (await api("/api/sync", snapshot("x"), "POST", "uk_sbagliato")).status === 401);
const sa = await api("/api/sync", snapshot("Anna"), "POST", A);
check("sync di A (giorno troppo vecchio scartato)", sa.status === 200 && sa.json.stored?.days === 2 && sa.json.stored?.workouts === 1, sa);
const sb = await api("/api/sync", { ...snapshot("Bruno"), days: [{ date: "2026-12-03", energia: { mangiateKcal: 1800 } }], workouts: [] }, "POST", B);
check("sync di B", sb.status === 200 && sb.json.stored?.days === 1, sb);
const diff = await api("/api/sync", { schema: 1, generatedAt: Date.now(), full: false, days: [{ date: "2026-12-02", energia: { mangiateKcal: 2600 } }], deletedDays: ["2026-12-01"] }, "POST", A);
check("sync a differenze", diff.json.stored?.days === 1 && diff.json.stored?.deletedDays === 1, diff);
await api("/api/sync", { ...snapshot("Anna"), foods: { lingua: "it", paese: "en:italy", elenco: [{ nome: "Mozzarella", kcal_100g: 253, origine: "database" }, { nome: "Mozzarelline panate Conad", codice: "8003170004610", kcal_100g: 250, origine: "mangiato", volte: 2 }] } }, "POST", A);

// ---- client OAuth ----
const reg = await api("/register", { client_name: "Claude", redirect_uris: [REDIRECT], token_endpoint_auth_method: "none" });
check("registrazione automatica del client (DCR)", reg.status === 201 && reg.json.client_id?.startsWith("dcr_"), reg);
const CLIENT = reg.json.client_id;
check("redirect non https rifiutato", (await api("/register", { redirect_uris: ["http://evil.example/cb"] })).status === 400);

const badRedirect = await fetch(`${BASE}/authorize?${new URLSearchParams({ response_type: "code", client_id: CLIENT, redirect_uri: "https://evil.example/cb", code_challenge: "x".repeat(43), code_challenge_method: "S256" })}`, { redirect: "manual" });
check("authorize con redirect non registrato = pagina d'errore, nessun rimando", badRedirect.status === 400 && !badRedirect.headers.get("location"), badRedirect.status);
const noPkce = await fetch(`${BASE}/authorize?${new URLSearchParams({ response_type: "code", client_id: CLIENT, redirect_uri: REDIRECT, state: "s" })}`, { redirect: "manual" });
check("authorize senza PKCE = ritorno con errore", noPkce.status === 302 && /error=invalid_request/.test(noPkce.headers.get("location") ?? ""), noPkce.status);
const page = await fetch(`${BASE}/authorize?${new URLSearchParams({ response_type: "code", client_id: CLIENT, redirect_uri: REDIRECT, code_challenge: "a".repeat(43), code_challenge_method: "S256" })}`, { headers: { "Accept-Language": "it-IT,it;q=0.9" } });
const pageHtml = await page.text();
check("pagina di collegamento in italiano, con QR e senza frame", /Collega <b>Claude<\/b> a UNICUM/.test(pageHtml) && pageHtml.includes("<svg") && page.headers.get("x-frame-options") === "DENY", pageHtml.slice(0, 200));

// ---- collegamento dall'app (App Link) ----
const ta = await connect(CLIENT, A);
check("A collega Claude dall'app: token", ta.access_token?.startsWith("ua1.") && ta.refresh_token?.startsWith("ur_") && ta.scope === "leggi proponi", ta);
const reuse = await fetch(`${BASE}/token`, { method: "POST", headers: { "Content-Type": "application/x-www-form-urlencoded" }, body: new URLSearchParams({ grant_type: "authorization_code", code: ta.code, redirect_uri: REDIRECT, client_id: CLIENT, code_verifier: ta.verifier }) });
check("codice OAuth usato due volte = invalid_grant", reuse.status === 400 && (await reuse.json()).error === "invalid_grant");
check("link già usato non si conferma più", (await api(`/api/link/${ta.id}`, { approve: true }, "POST", B)).status === 404);

// ---- App Link sullo stesso telefono: il ritorno all'AI lo apre l'app ----
{
  const C = (await api("/api/register", {})).json.token;
  const th = await connect(CLIENT, C, { via: "handoff" });
  check("handoff: l'app riceve il ritorno, la pagina dice di continuare nell'app, token ok", th.access_token?.startsWith("ua1."), th);
  await api("/api/account", null, "DELETE", C);
}

// ---- collegamento con il codice ----
const tb = await connect(CLIENT, B, { via: "codice" });
check("B collega Claude con il codice", tb.access_token?.startsWith("ua1."), tb);

// codice sbagliato: al massimo 5 tentativi
{
  const verifier = b64url(randomBytes(32));
  const q = new URLSearchParams({ response_type: "code", client_id: CLIENT, redirect_uri: REDIRECT, code_challenge: b64url(createHash("sha256").update(verifier).digest()), code_challenge_method: "S256" });
  const [, id, k] = /var id="([^"]+)",k="([^"]+)"/.exec(await (await fetch(`${BASE}/authorize?${q}`)).text());
  const results = [];
  for (let i = 0; i < 6; i++) results.push((await api("/collega/codice", { id, k, code: "ABCD2345" })).json.result);
  check("codice sbagliato: 5 tentativi poi basta", results.slice(0, 5).every((r) => r === "wrong") && results[5] === "too_many", results);
  check("chiave della pagina sbagliata = niente", (await api("/collega/stato", { id, k: "sbagliata" })).json.status === "expired");
}

// ---- MCP, vecchia specifica ----
const init = await rpc(ta.access_token, "initialize", { protocolVersion: "2025-06-18", capabilities: {}, clientInfo: { name: "test", version: "1" } });
check("initialize", init.result?.protocolVersion === "2025-06-18" && init.result?.capabilities?.tools, init);
const notif = await fetch(MCP, { method: "POST", headers: { "Content-Type": "application/json", Authorization: `Bearer ${ta.access_token}` }, body: JSON.stringify({ jsonrpc: "2.0", method: "notifications/initialized" }) });
check("notifica = 202", notif.status === 202);
const tl = await rpc(ta.access_token, "tools/list");
check("tools/list con le scritture", tl.result?.tools?.length >= 14 && tl.result.tools.every((t) => t.annotations?.title && typeof t.annotations.readOnlyHint === "boolean"), tl.result?.tools?.length);

// ---- utenti separati ----
const pa = await call(ta.access_token, "panoramica");
const pb = await call(tb.access_token, "panoramica");
check("A vede solo i suoi dati", pa.data?.profilo?.nome === "Anna" && pa.data.giorni.n === 2, pa.data?.profilo);
check("B vede solo i suoi dati", pb.data?.profilo?.nome === "Bruno" && pb.data.giorni.n === 1 && pb.data.allenamenti.n === 0, pb.data?.profilo);
check("B non trova l'allenamento di A", (await call(tb.access_token, "allenamento", { id: "hc-abc" })).isError);

// ---- strumenti ----
const g = await call(ta.access_token, "giorni", { dal: "2026-12-01", al: "2026-12-02", parti: ["sonno"] });
check("giorni con parti", !g.isError && g.data.giorni.length === 2 && !("pasti" in g.data.giorni[0]) && g.data.giorni[0].sonno, g);
check("giorni: intervallo troppo lungo = errore", (await call(ta.access_token, "giorni", { dal: "2026-01-01", al: "2026-12-02" })).isError);
const a = await call(ta.access_token, "allenamenti", { dal: "2026-11-01", al: "2026-12-03" });
check("allenamenti senza dettagli pesanti", !a.isError && a.data.allenamenti.length === 1 && !("splits" in a.data.allenamenti[0]), a);
check("allenamento con parziali", (await call(ta.access_token, "allenamento", { id: "hc-abc" })).data?.splits?.length === 1);
const pr = await call(ta.access_token, "programma", { dal: "2026-12-03" });
check("programma filtrato", !pr.isError && pr.data.sedute.length === 1 && pr.data.sedute[0].id === "n-2", pr);

const f = await call(ta.access_token, "cerca_alimenti", { nomi: ["mozzarelline panate", "Mozzarella"] });
check("cerca_alimenti tra i suoi", !f.isError && f.data.risultati[0].trovati[0].codice === "8003170004610" && f.data.risultati[1].trovati.some((x) => x.nome === "Mozzarella" && !x.soloInParte), f);

// ---- MCP, specifica 2026-07-28 ----
const disc = await rpc(ta.access_token, "server/discover", {}, { modern: true });
check("server/discover", disc.status === 200 && disc.result?.resultType === "complete" && disc.result.supportedVersions?.includes("2026-07-28"), disc);
const mtl = await rpc(ta.access_token, "tools/list", {}, { modern: true });
check("tools/list moderno", mtl.result?.resultType === "complete" && mtl.result.tools?.length >= 14, mtl.status);
const mcall = await call(ta.access_token, "panoramica", {}, { modern: true });
check("tools/call moderno", mcall.raw.result?.resultType === "complete" && mcall.data?.profilo?.nome === "Anna", mcall.raw);
const mis = await rpc(ta.access_token, "tools/list", {}, { modern: true, headers: { "Mcp-Method": "tools/call" } });
check("header Mcp-Method diverso = 400 / -32020", mis.status === 400 && mis.error?.code === -32020, mis);
const misName = await call(ta.access_token, "panoramica", {}, { modern: true, headers: { "Mcp-Name": "giorni" } });
check("header Mcp-Name diverso = 400 / -32020", misName.raw.status === 400 && misName.raw.error?.code === -32020, misName.raw);
const badVer = await rpc(ta.access_token, "tools/list", { _meta: { "io.modelcontextprotocol/protocolVersion": "1900-01-01" } }, { headers: { "MCP-Protocol-Version": "1900-01-01", "Mcp-Method": "tools/list" } });
check("versione sconosciuta = 400 / -32022", badVer.status === 400 && badVer.error?.code === -32022 && badVer.error.data?.supported?.length > 0, badVer);
const unk = await rpc(ta.access_token, "boh/qualcosa", {}, { modern: true });
check("metodo sconosciuto = 404", unk.status === 404 && unk.error?.code === -32601, unk);
const evil = await fetch(MCP, { method: "POST", headers: { "Content-Type": "application/json", Authorization: `Bearer ${ta.access_token}`, Origin: "https://evil.example" }, body: "{}" });
check("Origin sconosciuta = 403", evil.status === 403);

// ---- scritture ----
const add = await call(ta.access_token, "aggiungi_sedute", { sedute: [{ data: "2026-12-08", nome: "Lungo 14 km", tipo: "Lungo facile", km: 14, ritmo: "6:00" }] });
check("aggiungi sedute", !add.isError && add.data.richiesta, add);
const meal = await call(ta.access_token, "aggiungi_pasti", { pasti: [{ data: "2026-12-03", pasto: "cena", nome: "Salmone", grammi: 150, kcal: 300, codice: "8003170004610" }] });
check("aggiungi pasti", !meal.isError, meal);
check("codice a barre non valido = errore", (await call(ta.access_token, "aggiungi_pasti", { pasti: [{ data: "2026-12-03", pasto: "cena", nome: "X", grammi: 1, kcal: 1, codice: "abc" }] })).isError);
const pendA = await api("/api/writes", null, "GET", A);
const pendB = await api("/api/writes", null, "GET", B);
check("le richieste arrivano solo ad A", pendA.json.writes?.length === 2 && pendB.json.writes?.length === 0, { a: pendA.json, b: pendB.json });
check("B non può confermare le richieste di A", (await api("/api/writes/ack", { results: [{ id: add.data.richiesta, status: "applied" }] }, "POST", B)).json.updated === 0);
await api("/api/writes/ack", { results: [{ id: add.data.richiesta, status: "applied" }, { id: meal.data.richiesta, status: "rejected", message: "scartata" }] }, "POST", A);
const r = await call(ta.access_token, "richieste");
check("stati aggiornati", r.data.richieste.some((w) => w.status === "applied") && r.data.richieste.some((w) => w.status === "rejected"), r);

// ---- sola lettura ----
const ro = await connect(CLIENT, A, { readOnlyInApp: true });
check("collegamento in sola lettura scelto nell'app", ro.scope === "leggi", ro);
const rotl = await rpc(ro.access_token, "tools/list");
check("sola lettura: niente strumenti di scrittura", rotl.result?.tools?.every((t) => t.annotations.readOnlyHint), rotl.result?.tools?.map((t) => t.name));
check("sola lettura: scrittura rifiutata", (await call(ro.access_token, "aggiungi_pasti", { pasti: [] })).isError);

// ---- refresh ----
const rf = async (refresh) => (await fetch(`${BASE}/token`, { method: "POST", headers: { "Content-Type": "application/x-www-form-urlencoded" }, body: new URLSearchParams({ grant_type: "refresh_token", refresh_token: refresh, client_id: CLIENT }) })).json();
const r1 = await rf(ta.refresh_token);
check("refresh dà token nuovi", r1.access_token && r1.refresh_token && r1.refresh_token !== ta.refresh_token, r1);
check("refresh vecchio non vale più", (await rf(ta.refresh_token)).error === "invalid_grant");
check("token nuovo funziona", !(await call(r1.access_token, "panoramica")).isError);

// ---- gestione: elenco, scollegamento, cancellazione ----
const links = await api("/api/links", null, "GET", A);
check("A vede le sue 2 AI collegate", links.json.links?.length === 2 && links.json.links[0].client === "Claude", links.json);
const revoke = await api(`/api/links/${links.json.links[1].id}`, null, "DELETE", A);
check("scollega una AI", revoke.json.ok === true);
check("token della AI scollegata = 401", (await rpc(ro.access_token, "tools/list")).status === 401);
check("B non può scollegare le AI di A", (await api(`/api/links/${links.json.links[0].id}`, null, "DELETE", B)).json.ok === false);
check("A ancora collegata con l'altra AI", !(await call(r1.access_token, "panoramica")).isError);

const del = await api("/api/account", null, "DELETE", A);
check("scollega e cancella", del.json.ok === true);
check("dopo la cancellazione il token dell'AI non vale", (await rpc(r1.access_token, "tools/list")).status === 401);
check("dopo la cancellazione il token dell'app non vale", (await api("/api/writes", null, "GET", A)).status === 401);
check("B non è stato toccato", (await call(tb.access_token, "panoramica")).data?.profilo?.nome === "Bruno");

// ---- token manomesso ----
const [h, body, sig] = tb.access_token.split(".");
const forged = JSON.parse(Buffer.from(body, "base64url").toString());
forged.o = "u_altro";
check("token manomesso = 401", (await rpc(`${h}.${Buffer.from(JSON.stringify(forged)).toString("base64url")}.${sig}`, "tools/list")).status === 401);

console.log(failures === 0 ? "\nTutto ok" : `\n${failures} prove fallite`);
process.exit(failures === 0 ? 0 : 1);
