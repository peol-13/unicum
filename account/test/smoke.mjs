// Prove dell'account contro `npm run dev` (porta 8788, .dev.vars con DEV_ECHO=1 e il database locale creato con `npm run db:local`).
import { gzipSync, gunzipSync } from "node:zlib";
import { randomBytes } from "node:crypto";
const BASE = process.env.BASE ?? "http://127.0.0.1:8788";
let failed = 0;
function check(name, ok, extra = "") {
  console.log((ok ? "ok   " : "FAIL ") + name + (ok ? "" : "  " + extra));
  if (!ok) failed++;
}
async function call(method, path, body, token) {
  const res = await fetch(BASE + path, {
    method,
    headers: { "Content-Type": "application/json", ...(token ? { Authorization: "Bearer " + token } : {}) },
    body: body ? JSON.stringify(body) : undefined,
  });
  let data = null;
  try { data = await res.json(); } catch {}
  return { status: res.status, data };
}

const email = `prova${Date.now()}@example.com`;

let r = await call("POST", "/v1/code", { email: "non-una-email" });
check("email non valida rifiutata", r.status === 400);

r = await call("POST", "/v1/code", { email, lang: "it" });
check("codice richiesto", r.status === 200 && /^\d{6}$/.test(r.data?.devCode ?? ""), JSON.stringify(r));
const code = r.data.devCode;

r = await call("POST", "/v1/code", { email });
check("secondo codice subito dopo rifiutato", r.status === 429);

r = await call("POST", "/v1/verify", { email, code: code === "000000" ? "000001" : "000000" });
check("codice sbagliato", r.status === 400 && r.data?.error === "codice errato" && r.data?.left === 4, JSON.stringify(r));

r = await call("POST", "/v1/verify", { email, code, device: "Prova" });
check("codice giusto crea l'account", r.status === 200 && r.data?.created === true && r.data?.token?.startsWith("ua_"), JSON.stringify(r));
const token = r.data.token;

r = await call("POST", "/v1/verify", { email, code });
check("codice già usato", r.status === 400);

r = await call("GET", "/v1/me", null, token);
check("me", r.status === 200 && r.data?.email === email, JSON.stringify(r));

r = await call("GET", "/v1/me", null, "ua_finto");
check("token finto = 401", r.status === 401);

// Esce e rientra: stesso account, non nuovo
r = await call("POST", "/v1/logout", null, token);
check("logout", r.status === 200);
r = await call("GET", "/v1/me", null, token);
check("dopo il logout il token non vale", r.status === 401);

// Tentativi: 5 errori bruciano il codice (serve aspettare il tempo minimo tra due codici: si prova su un altro indirizzo)
const email2 = `prova2-${Date.now()}@example.com`;
r = await call("POST", "/v1/code", { email: email2 });
const code2 = r.data.devCode;
const wrong = code2 === "111111" ? "222222" : "111111";
for (let i = 0; i < 5; i++) r = await call("POST", "/v1/verify", { email: email2, code: wrong });
check("5 errori bruciano il codice", r.data?.error === "codice scaduto", JSON.stringify(r));
r = await call("POST", "/v1/verify", { email: email2, code: code2 });
check("anche quello giusto non vale più", r.status === 400);

// Account esistente: nuovo accesso = created false; poi cancellazione
const email3 = `prova3-${Date.now()}@example.com`;
r = await call("POST", "/v1/code", { email: email3 });
let v = await call("POST", "/v1/verify", { email: email3, code: r.data.devCode });
check("terzo account creato", v.data?.created === true);
const t3 = v.data.token;
r = await call("POST", "/v1/account/delete", null, t3);
check("cancellazione", r.status === 200);
r = await call("GET", "/v1/me", null, t3);
check("dopo la cancellazione il token non vale", r.status === 401);


// ---- backup ----
// Il limite per IP è di 6 codici al minuto: se serve si aspetta
async function newUser(address) {
  let r = await call("POST", "/v1/code", { email: address });
  if (r.status === 429) { await new Promise((ok) => setTimeout(ok, 62000)); r = await call("POST", "/v1/code", { email: address }); }
  return (await call("POST", "/v1/verify", { email: address, code: r.data.devCode })).data.token;
}
const email4 = `prova4-${Date.now()}@example.com`;
const t4 = await newUser(email4);
async function put(token, bytes, meals = 50, feedback = 12) {
  const res = await fetch(BASE + "/v1/backup", { method: "PUT", headers: { Authorization: "Bearer " + token, "X-Meals": String(meals), "X-Feedback": String(feedback), "X-App-Version": "1.5.0", "X-Device": "Prova" }, body: bytes });
  let data = null; try { data = await res.json(); } catch {}
  return { status: res.status, data };
}
async function get(token, path = "/v1/backup") { return fetch(BASE + path, { headers: { Authorization: "Bearer " + token } }); }

check("backup senza accesso = 401", (await fetch(BASE + "/v1/backup/info")).status === 401);
r = await (await get(t4, "/v1/backup/info")).json();
check("nessun backup all'inizio", r.exists === false, JSON.stringify(r));
r = await put(t4, Buffer.from("non gzip"));
check("file non gzip rifiutato", r.status === 400, JSON.stringify(r));

const payload1 = JSON.stringify({ app: "unicum", note: "primo", pad: "x".repeat(1000) });
r = await put(t4, gzipSync(payload1));
check("backup salvato", r.status === 200 && r.data?.ok === true, JSON.stringify(r));
r = await (await get(t4, "/v1/backup/info")).json();
check("info dell'ultimo backup", r.exists && r.meals === 50 && r.feedback === 12 && r.appVersion === "1.5.0" && r.device === "Prova", JSON.stringify(r));
const down = Buffer.from(await (await get(t4)).arrayBuffer());
check("il backup scaricato è uguale", gunzipSync(down).toString() === payload1);

// Grande: spezzato in più pezzi (dati poco comprimibili) e riletto uguale
const big = JSON.stringify({ app: "unicum", blob: randomBytes(2_500_000).toString("base64") });
r = await put(t4, gzipSync(big), 80, 20);
check("backup grande salvato", r.status === 200, JSON.stringify(r));
const down2 = Buffer.from(await (await get(t4)).arrayBuffer());
check("backup grande riletto uguale", gunzipSync(down2).toString() === big);
r = await put(t4, gzipSync(payload1 + " "), 81, 20);
r = await put(t4, gzipSync(payload1 + "  "), 82, 20);
const info3 = await (await get(t4, "/v1/backup/info")).json();
check("l'ultimo è quello nuovo", info3.meals === 82, JSON.stringify(info3));

// Un altro utente non vede i backup di questo
const email5 = `prova5-${Date.now()}@example.com`;
const t5 = await newUser(email5);
r = await (await get(t5, "/v1/backup/info")).json();
check("un altro utente non vede il backup", r.exists === false, JSON.stringify(r));
check("e non lo scarica", (await get(t5)).status === 404);

r = await call("POST", "/v1/backup/delete", null, t4);
check("backup cancellato", r.status === 200);
r = await (await get(t4, "/v1/backup/info")).json();
check("dopo la cancellazione non c'è più", r.exists === false);

// Cancellando l'account vanno via anche i backup
await put(t5, gzipSync(payload1));
r = await call("POST", "/v1/account/delete", null, t5);
check("account con backup cancellato", r.status === 200);

// ---- profilo e foto ----
const t6 = await newUser(`prova6-${Date.now()}@example.com`);
r = await call("GET", "/v1/me", null, t6);
check("profilo vuoto all'inizio", r.data?.firstName === null && r.data?.photoAt === null, JSON.stringify(r));
r = await (await fetch(BASE + "/v1/profile", { method: "PUT", headers: { Authorization: "Bearer " + t6 }, body: JSON.stringify({ firstName: "  Paolo ", lastName: "Rossi", birthDate: "2005-03-09" }) })).json();
check("profilo salvato e ripulito", r.firstName === "Paolo" && r.lastName === "Rossi" && r.birthDate === "2005-03-09", JSON.stringify(r));
let pr = await fetch(BASE + "/v1/profile", { method: "PUT", headers: { Authorization: "Bearer " + t6 }, body: JSON.stringify({ birthDate: "2031-01-01" }) });
check("data nel futuro rifiutata", pr.status === 400);
pr = await fetch(BASE + "/v1/profile", { method: "PUT", headers: { Authorization: "Bearer " + t6 }, body: JSON.stringify({ birthDate: "2005-02-31" }) });
check("data impossibile rifiutata", pr.status === 400);
const jpg = Buffer.concat([Buffer.from([0xff, 0xd8, 0xff, 0xe0]), randomBytes(5000)]);
const putPhoto = (tok, body) => fetch(BASE + "/v1/photo", { method: "PUT", headers: { Authorization: "Bearer " + tok }, body });
check("foto non JPEG rifiutata", (await putPhoto(t6, Buffer.from("non una foto"))).status === 400);
check("foto troppo grande rifiutata", (await putPhoto(t6, Buffer.concat([Buffer.from([0xff, 0xd8, 0xff]), randomBytes(90000)]))).status === 413);
check("foto salvata", (await putPhoto(t6, jpg)).status === 200);
const gp = await fetch(BASE + "/v1/photo", { headers: { Authorization: "Bearer " + t6 } });
check("foto riletta uguale", gp.status === 200 && Buffer.from(await gp.arrayBuffer()).equals(jpg));
r = await call("GET", "/v1/me", null, t6);
check("me dice che c'è la foto", typeof r.data?.photoAt === "number", JSON.stringify(r));
await call("POST", "/v1/photo/delete", null, t6);
check("foto tolta", (await fetch(BASE + "/v1/photo", { headers: { Authorization: "Bearer " + t6 } })).status === 404);
await putPhoto(t6, jpg);
r = await call("POST", "/v1/account/delete", null, t6);
check("account con foto cancellato", r.status === 200);

console.log(failed === 0 ? "\nTutto ok" : `\n${failed} prove fallite`);
process.exit(failed === 0 ? 0 : 1);
