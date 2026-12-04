// Prova veloce del server avviato in locale (`npm run dev`): manda dati di prova, usa gli strumenti MCP,
// fa una richiesta di scrittura e la conferma come farebbe l'app. Uso: node test/smoke.mjs [indirizzo]

const BASE = process.argv[2] ?? "http://127.0.0.1:8787";
const APP = "prova-app";
const MCP = `${BASE}/mcp/prova-mcp`;

let failures = 0;
function check(name, ok, extra) {
  console.log(`${ok ? "ok  " : "NO  "} ${name}${ok ? "" : " → " + JSON.stringify(extra)}`);
  if (!ok) failures++;
}

async function api(path, body, method = "POST", token = APP) {
  const r = await fetch(BASE + path, {
    method,
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${token}` },
    body: body ? JSON.stringify(body) : undefined,
  });
  return { status: r.status, json: r.headers.get("content-type")?.includes("json") ? await r.json() : await r.text() };
}

let rpcId = 0;
async function rpc(method, params) {
  const r = await fetch(MCP, {
    method: "POST",
    headers: { "Content-Type": "application/json", Accept: "application/json, text/event-stream" },
    body: JSON.stringify({ jsonrpc: "2.0", id: ++rpcId, method, params }),
  });
  return r.json();
}

async function call(name, args = {}) {
  const r = await rpc("tools/call", { name, arguments: args });
  const text = r.result?.content?.[0]?.text;
  return { isError: !!r.result?.isError, text, data: r.result?.isError ? null : JSON.parse(text) };
}

const snapshot = {
  schema: 1,
  generatedAt: Date.now(),
  appVersion: "1.5.0-test",
  full: true,
  profile: { sex: "M", age: 21, weightKg: 70, intakeGoalKcal: 2300 },
  plan: {
    source: "notion",
    runs: [
      { id: "n-1", name: "Facile 8 km", date: "2026-12-01", kind: "Facile", status: "Completata", km: 8, sport: "Corsa" },
      { id: "n-2", name: "Ripetute", date: "2026-12-05", kind: "Intervalli", status: "Da fare", structure: "6x800 m" },
    ],
  },
  mealPlan: { days: { "2026-12-04": { Pranzo: [{ food: { name: "Riso" }, grams: 80 }] } } },
  days: [
    { date: "2026-12-01", energia: { intakeKcal: 2100 }, pasti: [{ type: "Pranzo", name: "Pasta", grams: 100, kcal: 350 }], sonno: { minutes: 450 } },
    { date: "2026-12-02", energia: { intakeKcal: 2500 }, sonno: { minutes: 380 }, metriche: { hrvNight: 62 } },
  ],
  workouts: [
    { id: "hc-abc", date: "2026-12-01", sport: "Corsa", km: 8.1, minutes: 45, splits: [{ km: 1, pace: "5:30" }], hrZones: [1, 2, 3] },
  ],
};

check("radice risponde", (await fetch(BASE + "/")).status === 200);
check("sync senza token = 401", (await api("/api/sync", snapshot, "POST", "sbagliato")).status === 401);
check("mcp con segreto sbagliato = 404", (await fetch(`${BASE}/mcp/sbagliato`, { method: "POST", body: "{}" })).status === 404);

const s = await api("/api/sync", snapshot);
check("sync salva", s.status === 200 && s.json.stored?.days === 2 && s.json.stored?.workouts === 1, s);

const diff = await api("/api/sync", {
  schema: 1, generatedAt: Date.now(), full: false,
  days: [{ date: "2026-12-02", energia: { intakeKcal: 2600 } }], deletedDays: ["2026-12-01"], deletedWorkouts: ["nessuno"],
});
check("sync a differenze", diff.json.stored?.days === 1 && diff.json.stored?.deletedDays === 1, diff);
const s2 = await api("/api/sync", snapshot);
check("di nuovo tutto", s2.json.stored?.days === 2, s2);

const init = await rpc("initialize", { protocolVersion: "2025-06-18", capabilities: {}, clientInfo: { name: "test", version: "1" } });
check("initialize", init.result?.protocolVersion === "2025-06-18" && init.result?.capabilities?.tools, init);
const notif = await fetch(MCP, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ jsonrpc: "2.0", method: "notifications/initialized" }) });
check("notifica = 202", notif.status === 202);
const tl = await rpc("tools/list", {});
check("tools/list", tl.result?.tools?.length >= 10, tl);

const p = await call("panoramica");
check("panoramica", !p.isError && p.data.giorni.n === 2 && p.data.programma.fonte === "notion", p);
const g = await call("giorni", { dal: "2026-12-01", al: "2026-12-02", parti: ["sonno"] });
check("giorni con parti", !g.isError && g.data.giorni.length === 2 && !("pasti" in g.data.giorni[0]) && g.data.giorni[0].sonno, g);
const tooLong = await call("giorni", { dal: "2026-01-01", al: "2026-12-02" });
check("giorni: intervallo troppo lungo = errore", tooLong.isError, tooLong);
const a = await call("allenamenti", { dal: "2026-11-01", al: "2026-12-03" });
check("allenamenti senza dettagli pesanti", !a.isError && a.data.allenamenti.length === 1 && !("splits" in a.data.allenamenti[0]), a);
const d = await call("allenamento", { id: "hc-abc" });
check("allenamento con parziali", !d.isError && d.data.splits?.length === 1, d);
const pr = await call("programma", { dal: "2026-12-03" });
check("programma filtrato", !pr.isError && pr.data.sedute.length === 1 && pr.data.sedute[0].id === "n-2", pr);
const pp = await call("piano_pasti", { dal: "2026-12-01", al: "2026-12-10" });
check("piano pasti", !pp.isError && pp.data.giorni["2026-12-04"], pp);

const bad = await call("aggiungi_sedute", { sedute: [{ data: "2026-13-01", nome: "x" }] });
check("seduta con data sbagliata = errore", bad.isError, bad);
const add = await call("aggiungi_sedute", {
  sedute: [{ data: "2026-12-08", nome: "Lungo 14 km", tipo: "Lungo facile", km: 14, ritmo: "6:00" }],
});
check("aggiungi sedute", !add.isError && add.data.richiesta, add);
const meal = await call("aggiungi_pasti", { pasti: [{ data: "2026-12-03", pasto: "cena", nome: "Salmone", grammi: 150, kcal: 300, proteine: 30 }] });
check("aggiungi pasti", !meal.isError, meal);

const pending = await api("/api/writes", null, "GET");
check("l'app vede 2 richieste", pending.json.writes?.length === 2 && pending.json.writes[0].kind === "add_planned", pending);
const ack = await api("/api/writes/ack", { results: [{ id: add.data.richiesta, status: "applied" }, { id: meal.data.richiesta, status: "rejected", message: "scartata" }] });
check("conferma dall'app", ack.json.updated === 2, ack);
const r = await call("richieste");
check("stati aggiornati", r.data.richieste.some((w) => w.status === "applied") && r.data.richieste.some((w) => w.status === "rejected"), r);

console.log(failures === 0 ? "\nTutto ok" : `\n${failures} prove fallite`);
process.exit(failures === 0 ? 0 : 1);
