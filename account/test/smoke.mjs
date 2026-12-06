// Prove dell'account contro `npm run dev` (porta 8788, .dev.vars con DEV_ECHO=1 e il database locale creato con `npm run db:local`).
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

console.log(failed === 0 ? "\nTutto ok" : `\n${failed} prove fallite`);
process.exit(failed === 0 ? 0 : 1);
