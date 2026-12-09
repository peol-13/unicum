// Prova della logica dei limiti di Unica (src/aiquota.ts) senza server: un finto D1 sopra node:sqlite.
// `node --experimental-strip-types test/aiquota.test.mjs` (Node 22.6+; da Node 23 basta `node test/aiquota.test.mjs`).
import { DatabaseSync } from "node:sqlite";
import assert from "node:assert/strict";
import {
  CONSENT_VERSION, FREE_LIMITS, PREMIUM_LIMITS, consentVersion, giveConsent, groqCap, geminiCap as geminiCapImpl, limitsOf, providerAdd,
  providerHasRoom, refund, spend, usedToday, withdrawConsent, dayKey, pruneAiUsage, providerDay, mistralNeurons, geminiFree,
  TESTER_LIMITS, providerLive, providersState, PROVIDER_LIMITS,
} from "../src/aiquota.ts";

const sql = new DatabaseSync(":memory:");
sql.exec("PRAGMA foreign_keys = ON");
sql.exec("CREATE TABLE users (id TEXT PRIMARY KEY, email TEXT)");
sql.exec("INSERT INTO users VALUES ('u1', 'a@b.it'), ('u2', 'c@d.it')");

function stmt(text, params = []) {
  return {
    bind: (...p) => stmt(text, p),
    async run() { const r = sql.prepare(text).run(...params); return { meta: { changes: Number(r.changes) } }; },
    async first() { return sql.prepare(text).get(...params) ?? null; },
  };
}
const DB = {
  prepare: (t) => stmt(t),
  async batch(list) { const out = []; for (const s of list) out.push(await s.run()); return out; },
};
const env = { DB };
const geminiCap = (e) => geminiCapImpl(e);

let n = 0;
async function t(name, fn) { await fn(); n++; console.log("ok -", name); }

await t("giorno in ora italiana", () => {
  assert.equal(dayKey(new Date("2026-12-09T23:30:00Z")), "2026-12-10"); // 00:30 a Roma
  assert.equal(dayKey(new Date("2026-12-09T22:30:00Z")), "2026-12-09");
});

await t("gratuito: 5 messaggi, il sesto è negato e non consuma", async () => {
  assert.deepEqual(await limitsOf(env, "a@b.it"), FREE_LIMITS);
  for (let i = 0; i < 5; i++) assert.equal((await spend(env, "u1", FREE_LIMITS, false, true)).ok, true);
  const r = await spend(env, "u1", FREE_LIMITS, false, true);
  assert.deepEqual(r, { ok: false, kind: "messaggi" });
  assert.equal((await usedToday(env, "u1")).messages, 5);
});

await t("le foto hanno il loro contatore (2) e non toccano i messaggi", async () => {
  assert.equal((await spend(env, "u1", FREE_LIMITS, true, true)).ok, true);
  assert.equal((await spend(env, "u1", FREE_LIMITS, true, true)).ok, true);
  assert.deepEqual(await spend(env, "u1", FREE_LIMITS, true, true), { ok: false, kind: "foto" });
  assert.equal((await usedToday(env, "u1")).photos, 2);
});

await t("i giri successivi di uno stesso messaggio contano solo come chiamate", async () => {
  // u2: un messaggio nuovo + 3 giri (strumenti): 1 messaggio, 4 chiamate
  assert.equal((await spend(env, "u2", FREE_LIMITS, false, true)).ok, true);
  for (let i = 0; i < 3; i++) assert.equal((await spend(env, "u2", FREE_LIMITS, false, false)).ok, true);
  const u = await usedToday(env, "u2");
  assert.equal(u.messages, 1);
  assert.equal(u.calls, 4);
});

await t("il tetto delle chiamate ferma chi salta il conteggio dei messaggi", async () => {
  let denied = null;
  for (let i = 0; i < 40 && !denied; i++) {
    const r = await spend(env, "u2", FREE_LIMITS, false, false);
    if (!r.ok) denied = r;
  }
  assert.deepEqual(denied, { ok: false, kind: "messaggi" });
  assert.equal((await usedToday(env, "u2")).calls, FREE_LIMITS.calls);
});

await t("rimborso: se i modelli non rispondono non si paga", async () => {
  const before = await usedToday(env, "u1");
  await refund(env, "u1", { photos: 1, messages: 0 });
  const after = await usedToday(env, "u1");
  assert.equal(after.photos, before.photos - 1);
  assert.equal(after.calls, before.calls - 1);
  await refund(env, "u1", { photos: 9, messages: 9 }); // mai sotto zero
  assert.ok((await usedToday(env, "u1")).photos >= 0);
});

await t("piano premium per email, a tempo", async () => {
  const future = Math.floor(Date.now() / 1000) + 3600;
  await DB.prepare("INSERT INTO ai_plans (email, plan, until, note) VALUES (?, 'premium', ?, 'regalo')").bind("a@b.it", future).run();
  assert.deepEqual(await limitsOf(env, "A@B.it"), PREMIUM_LIMITS);
  await DB.prepare("UPDATE ai_plans SET until = ? WHERE email = ?").bind(Math.floor(Date.now() / 1000) - 5, "a@b.it").run();
  assert.deepEqual(await limitsOf(env, "a@b.it"), FREE_LIMITS);
});

await t("premium: 15 messaggi e 4 foto", async () => {
  // u2 ha già 1 messaggio usato sopra: ne restano 14, il sedicesimo totale è negato
  for (let i = 0; i < 14; i++) assert.equal((await spend(env, "u2", { ...PREMIUM_LIMITS, calls: 1000 }, false, true)).ok, true);
  assert.equal((await spend(env, "u2", { ...PREMIUM_LIMITS, calls: 1000 }, false, true)).ok, false);
});

await t("consenso: dato, ritirato, versione", async () => {
  assert.equal(await consentVersion(env, "u1"), 0);
  await giveConsent(env, "u1", CONSENT_VERSION);
  assert.equal(await consentVersion(env, "u1"), CONSENT_VERSION);
  await withdrawConsent(env, "u1");
  assert.equal(await consentVersion(env, "u1"), 0);
});

await t("contatori dei fornitori: tetto, nessun tetto con 0", async () => {
  assert.equal(groqCap({ DB }), 180000);
  assert.equal(groqCap({ DB, GROQ_TPD_CAP: "0" }), 0);
  assert.equal(groqCap({ DB, GROQ_TPD_CAP: "abc" }), 180000);
  assert.equal(geminiCap({ DB }), 400);
  assert.equal(await providerHasRoom(env, "groq:x", 1000, "tokens"), true);
  await providerAdd(env, "groq:x", 600);
  assert.equal(await providerHasRoom(env, "groq:x", 1000, "tokens"), true);
  await providerAdd(env, "groq:x", 600);
  assert.equal(await providerHasRoom(env, "groq:x", 1000, "tokens"), false);
  assert.equal(await providerHasRoom(env, "groq:x", 0, "tokens"), true); // 0 = senza tetto
  await providerAdd(env, "gemini", 0);
  assert.equal(await providerHasRoom(env, "gemini", 1, "requests"), false);
});

await t("cancellando l'utente spariscono i suoi conteggi e il consenso", async () => {
  await giveConsent(env, "u2", CONSENT_VERSION);
  sql.exec("DELETE FROM users WHERE id = 'u2'");
  assert.equal(sql.prepare("SELECT COUNT(*) AS c FROM ai_usage WHERE user_id = 'u2'").get().c, 0);
  assert.equal(sql.prepare("SELECT COUNT(*) AS c FROM ai_consent WHERE user_id = 'u2'").get().c, 0);
});

await t("pulizia: via i giorni vecchi", async () => {
  sql.exec("INSERT INTO ai_provider_usage VALUES ('2020-01-01', 'old', 1, 1)");
  await pruneAiUsage(env);
  assert.equal(sql.prepare("SELECT COUNT(*) AS c FROM ai_provider_usage WHERE day = '2020-01-01'").get().c, 0);
});

await t("giorno di ogni fornitore: Gemini sul Pacifico, gli altri UTC", () => {
  const d = new Date("2026-12-10T05:00:00Z"); // 21:00 del 9 in California
  assert.equal(providerDay("gemini", d), "2026-12-09");
  assert.equal(providerDay("mistral", d), "2026-12-10");
  assert.equal(providerDay("groq:openai/gpt-oss-120b", d), "2026-12-10");
});

await t("neuroni di Mistral: una foto da ~1.000 token fa ~37 neuroni (misura del 7/12)", () => {
  const n = mistralNeurons(1000, 100);
  assert.ok(n > 33 && n < 40, String(n));
});

await t("interruttore di Gemini: predefinito a pagamento, gratuito solo se scritto", () => {
  assert.equal(geminiFree({ DB }), false);
  assert.equal(geminiFree({ DB, GEMINI_TIER: "Free " }), true);
  assert.equal(geminiCap({ DB, GEMINI_TIER: "free" }), 480);
  assert.equal(geminiCap({ DB, GEMINI_TIER: "paid", GEMINI_DAILY_MAX: "50" }), 50);
});

await t("piano tester: nessun limite pratico", async () => {
  const far = Math.floor(Date.now() / 1000) + 365 * 86400;
  await DB.prepare("INSERT OR REPLACE INTO ai_plans (email, plan, until, note) VALUES (?, 'tester', ?, 'sviluppatore')").bind("t@t.it", far).run();
  assert.deepEqual(await limitsOf(env, "t@t.it"), TESTER_LIMITS);
});

await t("stato dei fornitori: consumo, tetti e ultima risposta", async () => {
  const h = new Headers({ "x-ratelimit-remaining-requests": "987", "x-ratelimit-remaining-tokens": "7100", "x-ratelimit-reset-requests": "2m10s" });
  await providerLive(env, "groq:openai/gpt-oss-120b", 200, h);
  await providerAdd(env, "groq:openai/gpt-oss-120b", 1500);
  const st = await providersState(env, { "groq:openai/gpt-oss-120b": true }, { "groq:openai/gpt-oss-120b": 180000 });
  assert.equal(st.length, Object.keys(PROVIDER_LIMITS).length);
  const g = st.find((p) => p.provider === "groq:openai/gpt-oss-120b");
  assert.equal(g.used, 1500);
  assert.equal(g.ourCap, 180000);
  assert.equal(g.enabled, true);
  assert.equal(g.live.remaining_requests, 987);
  // una risposta senza intestazioni non cancella l'ultimo valore noto
  await providerLive(env, "groq:openai/gpt-oss-120b", 429);
  const g2 = (await providersState(env, {}, {})).find((p) => p.provider === "groq:openai/gpt-oss-120b");
  assert.equal(g2.live.status, 429);
  assert.equal(g2.live.remaining_requests, 987);
});

console.log(`\n${n} prove passate`);
