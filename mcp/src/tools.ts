// Gli strumenti MCP: cosa può leggere e chiedere di scrivere l'AI. Pensati per essere riusati da Unica (v2).

import {
  Env,
  addWrite,
  cancelWrite,
  getDays,
  getMeta,
  getWorkout,
  getWorkouts,
  listWrites,
  stats,
} from "./store";
import { FoodData, searchFoods } from "./foods";

type Args = Record<string, unknown>;

export class ToolError extends Error {}

export interface Tool {
  name: string;
  title: string;
  description: string;
  inputSchema: Record<string, unknown>;
  annotations: { readOnlyHint: boolean; destructiveHint?: boolean; idempotentHint?: boolean; openWorldHint: boolean };
  run: (env: Env, owner: string, args: Args, zone: string) => Promise<unknown>;
}

// ---- controlli sugli argomenti ----

const DAY = /^\d{4}-\d{2}-\d{2}$/;
const TIME = /^([01]\d|2[0-3]):[0-5]\d$/;

function isDay(s: unknown): s is string {
  if (typeof s !== "string" || !DAY.test(s)) return false;
  const d = new Date(s + "T00:00:00Z");
  return !isNaN(d.getTime()) && d.toISOString().slice(0, 10) === s;
}

function day(args: Args, key: string, fallback?: string): string {
  const v = args[key] ?? fallback;
  if (!isDay(v)) throw new ToolError(`"${key}" deve essere una data aaaa-mm-gg`);
  return v;
}

function daysBetween(a: string, b: string): number {
  return Math.round((Date.parse(b + "T00:00:00Z") - Date.parse(a + "T00:00:00Z")) / 86_400_000);
}

function shift(d: string, n: number): string {
  return new Date(Date.parse(d + "T00:00:00Z") + n * 86_400_000).toISOString().slice(0, 10);
}

/** Fuso orario dell'utente (mandato dall'app): "oggi" si calcola lì, non in UTC. Passato a ogni chiamata, mai
 * globale: lo stesso processo serve più utenti insieme. */
export function zoneOf(tz: unknown): string {
  if (typeof tz !== "string" || tz.length === 0) return "Europe/Rome";
  try {
    new Intl.DateTimeFormat("en-CA", { timeZone: tz });
    return tz;
  } catch {
    return "Europe/Rome";
  }
}

function today(zone: string): string {
  return new Intl.DateTimeFormat("en-CA", { timeZone: zone, year: "numeric", month: "2-digit", day: "2-digit" }).format(new Date());
}

function range(args: Args, maxDays: number, defaultDays: number, zone: string): { from: string; to: string } {
  const to = day(args, "al", today(zone));
  const from = day(args, "dal", shift(to, -(defaultDays - 1)));
  if (from > to) throw new ToolError(`"dal" viene dopo "al"`);
  if (daysBetween(from, to) >= maxDays) throw new ToolError(`al massimo ${maxDays} giorni per volta: dividi l'intervallo`);
  return { from, to };
}

function optStr(o: Args, key: string, max = 2000): string | undefined {
  const v = o[key];
  if (v === undefined || v === null || v === "") return undefined;
  if (typeof v !== "string") throw new ToolError(`"${key}" deve essere un testo`);
  if (v.length > max) throw new ToolError(`"${key}" è troppo lungo (max ${max} caratteri)`);
  return v.trim();
}

function reqStr(o: Args, key: string, max = 200): string {
  const v = optStr(o, key, max);
  if (!v) throw new ToolError(`manca "${key}"`);
  return v;
}

function optNum(o: Args, key: string, min: number, max: number): number | undefined {
  const v = o[key];
  if (v === undefined || v === null || v === "") return undefined;
  if (typeof v !== "number" || !isFinite(v) || v < min || v > max) throw new ToolError(`"${key}" deve essere un numero tra ${min} e ${max}`);
  return v;
}

function reqNum(o: Args, key: string, min: number, max: number): number {
  const v = optNum(o, key, min, max);
  if (v === undefined) throw new ToolError(`manca "${key}"`);
  return v;
}

function list(args: Args, key: string, max: number): Args[] {
  const v = args[key];
  if (!Array.isArray(v) || v.length === 0) throw new ToolError(`"${key}" deve essere un elenco non vuoto`);
  if (v.length > max) throw new ToolError(`al massimo ${max} elementi in "${key}"`);
  return v.map((x, i) => {
    if (!x || typeof x !== "object" || Array.isArray(x)) throw new ToolError(`"${key}"[${i}] deve essere un oggetto`);
    return x as Args;
  });
}

/** Sport delle sedute: valori salvati dall'app (in italiano). */
const SPORTS: Record<string, string> = { corsa: "Corsa", pesi: "Pesi", corpo_libero: "Corpo libero" };
const PLAN_STATUS = ["Da fare", "Completata", "Saltata"];
const MEAL_TYPES = ["Colazione", "Pranzo", "Cena", "Altro"];
const PLAN_MEAL_TYPES = ["Colazione", "Pranzo", "Altro", "Cena"];

const PACE = /^\d{1,2}:[0-5]\d$/;

function plannedFields(o: Args, partial: boolean): Args {
  const out: Args = {};
  const date = o.data;
  if (date !== undefined || !partial) {
    if (!isDay(date)) throw new ToolError(`"data" deve essere aaaa-mm-gg`);
    out.date = date;
  }
  const name = optStr(o, "nome", 120);
  if (name) out.name = name;
  else if (!partial) throw new ToolError(`manca "nome"`);
  const sport = optStr(o, "sport", 20);
  if (sport !== undefined) {
    if (!SPORTS[sport]) throw new ToolError(`"sport" deve essere uno tra: ${Object.keys(SPORTS).join(", ")}`);
    out.sport = SPORTS[sport];
  } else if (!partial) out.sport = "Corsa";
  const kind = optStr(o, "tipo", 40);
  if (kind) out.kind = kind;
  const km = optNum(o, "km", 0, 300);
  if (km !== undefined) out.km = km;
  const minutes = optNum(o, "minuti", 0, 1000);
  if (minutes !== undefined) out.minutes = Math.round(minutes);
  const pace = optStr(o, "ritmo", 10);
  if (pace !== undefined) {
    if (!PACE.test(pace)) throw new ToolError(`"ritmo" deve essere min:sec al km, es. 5:45`);
    out.pace = pace;
  }
  const rpe = optNum(o, "rpe", 1, 10);
  if (rpe !== undefined) out.rpe = Math.round(rpe);
  const structure = optStr(o, "struttura", 2000);
  if (structure) out.structure = structure;
  const focus = optStr(o, "focus", 300);
  if (focus) out.focus = focus;
  const week = optNum(o, "settimana", 1, 200);
  if (week !== undefined) out.week = Math.round(week);
  if (partial) {
    const status = optStr(o, "stato", 20);
    if (status !== undefined) {
      if (!PLAN_STATUS.includes(status)) throw new ToolError(`"stato" deve essere uno tra: ${PLAN_STATUS.join(", ")}`);
      out.status = status;
    }
  } else out.status = "Da fare";
  return out;
}

const plannedSchema = {
  type: "object",
  properties: {
    data: { type: "string", description: "Giorno della seduta, aaaa-mm-gg" },
    nome: { type: "string", description: "Titolo breve, es. 'Lungo 14 km' o 'Forza gambe'" },
    sport: { type: "string", enum: Object.keys(SPORTS), description: "Predefinito: corsa" },
    tipo: { type: "string", description: "Tipo di seduta, es. Facile, Lungo facile, Progressivo, Intervalli, Test, Libera, Forza. Usa i tipi già presenti nel programma" },
    km: { type: "number" },
    minuti: { type: "number" },
    ritmo: { type: "string", description: "Ritmo obiettivo min:sec al km, es. 5:45" },
    rpe: { type: "number", description: "Fatica prevista 1-10" },
    struttura: {
      type: "string",
      description:
        "Corsa: le ripetute a parole, es. '10' riscaldamento, 6x800 m a 4:30 rec 2', 10' defaticamento'. Forza: un esercizio per riga, es. 'Squat 4x8 60 kg rec 90\"'",
    },
    focus: { type: "string", description: "Obiettivo della seduta in una frase" },
    settimana: { type: "number", description: "Numero della settimana del programma" },
  },
};

function mealFields(o: Args): Args {
  const date = o.data;
  if (!isDay(date)) throw new ToolError(`"data" deve essere aaaa-mm-gg`);
  const type = reqStr(o, "pasto", 40);
  const time = optStr(o, "ora", 5);
  if (time !== undefined && !TIME.test(time)) throw new ToolError(`"ora" deve essere hh:mm`);
  return {
    date,
    mealType: MEAL_TYPES.find((t) => t.toLowerCase() === type.toLowerCase()) ?? type,
    time: time ?? null,
    name: reqStr(o, "nome", 120),
    grams: reqNum(o, "grammi", 0, 5000),
    kcal: reqNum(o, "kcal", 0, 10000),
    protein: optNum(o, "proteine", 0, 1000) ?? 0,
    carbs: optNum(o, "carboidrati", 0, 1000) ?? 0,
    fats: optNum(o, "grassi", 0, 1000) ?? 0,
    barcode: barcode(o),
  };
}

function planFood(o: Args): Args {
  return {
    name: reqStr(o, "nome", 120),
    grams: optNum(o, "grammi", 0, 5000) ?? null,
    kcalPer100g: reqNum(o, "kcal_100g", 0, 1000),
    proteinPer100g: optNum(o, "proteine_100g", 0, 100) ?? 0,
    carbsPer100g: optNum(o, "carboidrati_100g", 0, 100) ?? 0,
    fatsPer100g: optNum(o, "grassi_100g", 0, 100) ?? 0,
    barcode: barcode(o),
  };
}

const QUEUED =
  "Registrata: entra nell'app da sola alla prossima sincronizzazione (di solito quando l'utente apre UNICUM), senza conferma; se è sbagliata l'utente la corregge a mano. Puoi controllarla con lo strumento 'richieste'.";
const CONFIRMED =
  "Richiesta registrata: si applica quando l'utente apre UNICUM e la conferma. Puoi controllarla con lo strumento 'richieste'.";

/** Prima di scrivere cibi: cercare l'alimento, per usare quelli dell'app invece di inventarne. */
const USE_FOODS =
  "Prima cerca ogni cibo con 'cerca_alimenti' e usa un alimento trovato, con il suo 'nome' identico e il suo 'codice' se c'è: va bene anche un prodotto di un'altra marca se è lo stesso cibo con valori simili. Dai un nome nuovo solo se non c'è niente di adatto (es. un piatto fatto in casa), senza quantità nel nome: la quantità va solo in 'grammi'. ";

/** Codice a barre di un prodotto trovato con 'cerca_alimenti'. */
function barcode(o: Args): string | undefined {
  const v = optStr(o, "codice", 20);
  if (v !== undefined && !/^\d{6,20}$/.test(v)) throw new ToolError(`"codice" è il codice a barre dato da cerca_alimenti (solo cifre)`);
  return v;
}

const dateRange = {
  dal: { type: "string", description: "Primo giorno, aaaa-mm-gg" },
  al: { type: "string", description: "Ultimo giorno, aaaa-mm-gg (predefinito: oggi)" },
};

const DAY_PARTS = ["energia", "pasti", "bevande", "attivita", "sonno", "metriche", "nota"];

export const TOOLS: Tool[] = [
  {
    name: "panoramica",
    title: "Panoramica",
    description:
      "Da chiamare per primo. Profilo (sesso, età, peso, obiettivi di calorie e macro), quando l'app ha mandato i dati l'ultima volta, che giorni e allenamenti ci sono, da dove viene il programma, obiettivi di corsa, scarpe, richieste in attesa.",
    inputSchema: { type: "object", properties: {} },
    annotations: { readOnlyHint: true, openWorldHint: false },
    run: async (env, owner, _args, zone) => {
      const [profile, sync, goals, shoes, plan, s] = await Promise.all([
        getMeta(env, owner, "profile"),
        getMeta(env, owner, "sync"),
        getMeta(env, owner, "goals"),
        getMeta(env, owner, "shoes"),
        getMeta<{ source?: string; runs?: unknown[] }>(env, owner, "plan"),
        stats(env, owner),
      ]);
      return {
        oggi: today(zone),
        ultimaSincronizzazione: sync,
        giorni: s.days,
        allenamenti: s.workouts,
        programma: plan ? { fonte: plan.source ?? null, sedute: plan.runs?.length ?? 0 } : null,
        richiesteInAttesa: s.pendingWrites,
        profilo: profile,
        obiettiviCorsa: goals,
        scarpe: shoes,
        note: sync
          ? "I dati sono una copia: aggiornati all'ultima sincronizzazione dell'app."
          : "L'app non ha ancora mandato dati.",
      };
    },
  },
  {
    name: "giorni",
    title: "Dati dei giorni",
    description:
      "Giorno per giorno: bilancio calorico (energia), pasti con kcal e macro, acqua e caffeina, attività, sonno con le fasi, metriche (HRV notturna, FC a riposo, passi, peso, prontezza). Massimo 62 giorni per volta. Con 'parti' prendi solo quello che serve.",
    inputSchema: {
      type: "object",
      properties: {
        ...dateRange,
        parti: { type: "array", items: { type: "string", enum: DAY_PARTS }, description: "Solo queste parti (predefinito: tutte)" },
      },
    },
    annotations: { readOnlyHint: true, openWorldHint: false },
    run: async (env, owner, args, zone) => {
      const { from, to } = range(args, 62, 7, zone);
      const days = await getDays(env, owner, from, to);
      const parts = Array.isArray(args.parti) ? (args.parti as unknown[]).filter((p): p is string => typeof p === "string") : null;
      const out = parts && parts.length > 0
        ? days.map((d) => Object.fromEntries(Object.entries(d).filter(([k]) => k === "date" || parts.includes(k))))
        : days;
      return { dal: from, al: to, giorni: out };
    },
  },
  {
    name: "allenamenti",
    title: "Elenco allenamenti",
    description:
      "Riepilogo degli allenamenti registrati (corsa, pesi, corpo libero, camminate...): data, sport, durata, distanza, ritmo, FC media/max, kcal, carico, tipo/RPE/nota scritti dall'utente, seduta del programma abbinata, scarpa. Massimo 400 giorni per volta. Per parziali, zone FC, ripetute ed esercizi usa 'allenamento'.",
    inputSchema: {
      type: "object",
      properties: { ...dateRange, sport: { type: "string", description: "Filtra per sport (es. Corsa, Palestra, Corpo libero)" } },
    },
    annotations: { readOnlyHint: true, openWorldHint: false },
    run: async (env, owner, args, zone) => {
      const { from, to } = range(args, 400, 30, zone);
      const sport = optStr(args, "sport", 40);
      return { dal: from, al: to, allenamenti: await getWorkouts(env, owner, from, to, sport) };
    },
  },
  {
    name: "allenamento",
    title: "Dettaglio allenamento",
    description: "Tutto di un allenamento: parziali al km, giri/ripetute, zone FC, esercizi con serie e carichi, sensazioni.",
    inputSchema: { type: "object", properties: { id: { type: "string" } }, required: ["id"] },
    annotations: { readOnlyHint: true, openWorldHint: false },
    run: async (env, owner, args) => {
      const id = reqStr(args, "id", 200);
      const w = await getWorkout(env, owner, id);
      if (!w) throw new ToolError(`nessun allenamento con id ${id}`);
      return w;
    },
  },
  {
    name: "programma",
    title: "Programma di allenamento",
    description:
      "Le sedute del programma (corsa e forza) con data, tipo, km, minuti, ritmo, RPE, struttura e stato (Da fare / Completata / Saltata); per quelle fatte, l'allenamento abbinato. Dice anche se il programma viene da Notion o dall'app.",
    inputSchema: {
      type: "object",
      properties: {
        dal: { type: "string", description: "Dal giorno, aaaa-mm-gg (predefinito: tutto)" },
        al: { type: "string", description: "Al giorno, aaaa-mm-gg (predefinito: tutto)" },
      },
    },
    annotations: { readOnlyHint: true, openWorldHint: false },
    run: async (env, owner, args) => {
      const plan = await getMeta<{ source?: string; runs?: Array<{ data?: string | null; date?: string | null }> }>(env, owner, "plan");
      if (!plan) return { fonte: null, sedute: [] };
      const from = args.dal !== undefined ? day(args, "dal") : null;
      const to = args.al !== undefined ? day(args, "al") : null;
      // L'app manda la data della seduta come "data" (prima del 4/12/2026 il filtro guardava "date" e non trovava niente)
      const runs = (plan.runs ?? []).filter((r) => {
        const d = r.data ?? r.date ?? null;
        return (!from || (d ?? "") >= from) && (!to || (d ?? "9999") <= to);
      });
      return { ...plan, runs: undefined, fonte: plan.source ?? null, sedute: runs };
    },
  },
  {
    name: "piano_pasti",
    title: "Piano dei pasti",
    description: "Il piano dei pasti scritto nell'app (tab Pasti): per ogni giorno i cibi di Colazione, Pranzo, Altro (spuntino) e Cena.",
    inputSchema: { type: "object", properties: dateRange },
    annotations: { readOnlyHint: true, openWorldHint: false },
    run: async (env, owner, args, zone) => {
      const plan = await getMeta<{ days?: Record<string, unknown> }>(env, owner, "mealPlan");
      const to = day(args, "al", shift(today(zone), 13));
      const from = day(args, "dal", shift(today(zone), -7));
      const days = Object.fromEntries(Object.entries(plan?.days ?? {}).filter(([d]) => d >= from && d <= to));
      return { dal: from, al: to, ...plan, days: undefined, giorni: days };
    },
  },
  {
    name: "richieste",
    title: "Richieste di scrittura",
    description: "Le richieste di scrittura fatte all'app e com'è andata: in attesa (pending), applicata (applied) o scartata (rejected).",
    inputSchema: {
      type: "object",
      properties: { stato: { type: "string", enum: ["pending", "applied", "rejected"] } },
    },
    annotations: { readOnlyHint: true, openWorldHint: false },
    run: async (env, owner, args) => {
      const st = optStr(args, "stato", 10);
      return { richieste: await listWrites(env, owner, st) };
    },
  },
  {
    name: "cerca_alimenti",
    title: "Cerca alimenti",
    description:
      "Cerca cibi tra gli alimenti dell'utente (suoi, già mangiati, database dell'app) e, se lì non c'è, tra i prodotti confezionati di Open Food Facts. Da usare prima di 'aggiungi_pasti' e 'imposta_piano_pasti'. Valori per 100 g. Se non trovi niente riprova con un sinonimo o meno parole (es. 'panate' invece di 'impanate').",
    inputSchema: {
      type: "object",
      properties: {
        nomi: { type: "array", items: { type: "string" }, maxItems: 15, description: "I cibi da cercare, senza quantità" },
      },
      required: ["nomi"],
    },
    annotations: { readOnlyHint: true, openWorldHint: true },
    run: async (env, owner, args) => {
      const v = args.nomi;
      if (!Array.isArray(v) || v.length === 0 || v.length > 15 || v.some((n) => typeof n !== "string" || !n.trim() || n.length > 80))
        throw new ToolError(`"nomi" deve essere un elenco di 1-15 cibi`);
      const data = await getMeta<FoodData>(env, owner, "foods");
      return await searchFoods(data, v.map((n) => (n as string).trim()), env.OFF_SEARCH_URL);
    },
  },
  // ---- scrittura (si applica da sola nell'app; chiede conferma solo per togliere) ----
  {
    name: "aggiungi_sedute",
    title: "Aggiungi sedute al programma",
    description:
      "Aggiunge sedute al programma di allenamento dell'app (es. un nuovo blocco quando il piano finisce). Se il programma oggi viene da Notion, la richiesta aspetta la conferma nell'app, che poi copia tutte le sedute di Notion, scollega Notion e aggiunge queste. Prima leggi 'programma' e gli allenamenti recenti. " +
      QUEUED,
    inputSchema: {
      type: "object",
      properties: { sedute: { type: "array", items: { ...plannedSchema, required: ["data", "nome"] }, maxItems: 200 } },
      required: ["sedute"],
    },
    annotations: { readOnlyHint: false, destructiveHint: false, openWorldHint: false },
    run: async (env, owner, args) => {
      const runs = list(args, "sedute", 200).map((o) => plannedFields(o, false));
      const id = await addWrite(env, owner, "add_planned", { runs });
      return { richiesta: id, sedute: runs.length, stato: "in attesa", nota: QUEUED };
    },
  },
  {
    name: "modifica_seduta",
    title: "Modifica una seduta",
    description: "Cambia una seduta del programma (id da 'programma'): solo i campi passati. Con 'stato' la segni Completata o Saltata. " + QUEUED,
    inputSchema: {
      type: "object",
      properties: {
        id: { type: "string" },
        ...plannedSchema.properties,
        stato: { type: "string", enum: PLAN_STATUS },
      },
      required: ["id"],
    },
    annotations: { readOnlyHint: false, destructiveHint: false, openWorldHint: false },
    run: async (env, owner, args) => {
      const id = reqStr(args, "id", 200);
      const changes = plannedFields(args, true);
      if (Object.keys(changes).length === 0) throw new ToolError("nessun campo da cambiare");
      const w = await addWrite(env, owner, "update_planned", { id, changes });
      return { richiesta: w, stato: "in attesa", nota: QUEUED };
    },
  },
  {
    name: "elimina_seduta",
    title: "Elimina una seduta",
    description: "Toglie una seduta dal programma (id da 'programma'). " + CONFIRMED,
    inputSchema: { type: "object", properties: { id: { type: "string" } }, required: ["id"] },
    annotations: { readOnlyHint: false, destructiveHint: true, openWorldHint: false },
    run: async (env, owner, args) => {
      const id = reqStr(args, "id", 200);
      const w = await addWrite(env, owner, "delete_planned", { id });
      return { richiesta: w, stato: "in attesa", nota: CONFIRMED };
    },
  },
  {
    name: "aggiungi_pasti",
    title: "Registra pasti",
    description:
      "Registra nel diario cibi mangiati, uno per voce, con grammi, kcal e macro della porzione. 'pasto' = Colazione, Pranzo, Cena, Altro (o il nome di uno spuntino). " +
      USE_FOODS +
      "Se l'app ha l'alimento, calcola lei kcal e macro dai grammi. " +
      QUEUED,
    inputSchema: {
      type: "object",
      properties: {
        pasti: {
          type: "array",
          maxItems: 60,
          items: {
            type: "object",
            properties: {
              data: { type: "string", description: "aaaa-mm-gg" },
              pasto: { type: "string", description: "Colazione, Pranzo, Cena, Altro" },
              ora: { type: "string", description: "hh:mm (facoltativa)" },
              nome: { type: "string" },
              grammi: { type: "number" },
              kcal: { type: "number", description: "Della porzione" },
              proteine: { type: "number", description: "g della porzione" },
              carboidrati: { type: "number", description: "g della porzione" },
              grassi: { type: "number", description: "g della porzione" },
              codice: { type: "string", description: "Codice a barre del prodotto, se 'cerca_alimenti' lo dà" },
            },
            required: ["data", "pasto", "nome", "grammi", "kcal"],
          },
        },
      },
      required: ["pasti"],
    },
    annotations: { readOnlyHint: false, destructiveHint: false, openWorldHint: false },
    run: async (env, owner, args) => {
      const meals = list(args, "pasti", 60).map(mealFields);
      const w = await addWrite(env, owner, "add_meals", { meals });
      return { richiesta: w, voci: meals.length, stato: "in attesa", nota: QUEUED };
    },
  },
  {
    name: "imposta_piano_pasti",
    title: "Scrivi il piano dei pasti",
    description:
      "Scrive il piano dei pasti (tab Pasti) dei giorni passati: per ogni giorno sostituisce i pasti indicati. Valori nutrizionali per 100 g; grammi facoltativi. " +
      USE_FOODS +
      QUEUED,
    inputSchema: {
      type: "object",
      properties: {
        giorni: {
          type: "array",
          maxItems: 31,
          items: {
            type: "object",
            properties: {
              data: { type: "string", description: "aaaa-mm-gg" },
              pasti: {
                type: "object",
                description: "Chiavi: Colazione, Pranzo, Altro (spuntino), Cena. Ognuna un elenco di cibi.",
                additionalProperties: {
                  type: "array",
                  items: {
                    type: "object",
                    properties: {
                      nome: { type: "string" },
                      grammi: { type: "number" },
                      kcal_100g: { type: "number" },
                      proteine_100g: { type: "number" },
                      carboidrati_100g: { type: "number" },
                      grassi_100g: { type: "number" },
                      codice: { type: "string", description: "Codice a barre del prodotto, se 'cerca_alimenti' lo dà" },
                    },
                    required: ["nome", "kcal_100g"],
                  },
                },
              },
            },
            required: ["data", "pasti"],
          },
        },
      },
      required: ["giorni"],
    },
    annotations: { readOnlyHint: false, destructiveHint: true, openWorldHint: false },
    run: async (env, owner, args) => {
      const days = list(args, "giorni", 31).map((g) => {
        if (!isDay(g.data)) throw new ToolError(`"data" deve essere aaaa-mm-gg`);
        const meals = g.pasti;
        if (!meals || typeof meals !== "object" || Array.isArray(meals)) throw new ToolError(`"pasti" deve essere un oggetto`);
        const out: Record<string, Args[]> = {};
        for (const [type, foods] of Object.entries(meals as Args)) {
          const t = PLAN_MEAL_TYPES.find((x) => x.toLowerCase() === type.toLowerCase());
          if (!t) throw new ToolError(`pasto "${type}" non valido: usa ${PLAN_MEAL_TYPES.join(", ")}`);
          if (!Array.isArray(foods) || foods.length > 30) throw new ToolError(`"${type}" deve essere un elenco (max 30 cibi)`);
          out[t] = foods.map((f) => planFood(f as Args));
        }
        return { date: g.data, meals: out };
      });
      const w = await addWrite(env, owner, "set_meal_plan", { days });
      return { richiesta: w, giorni: days.length, stato: "in attesa", nota: QUEUED };
    },
  },
  {
    name: "sensazioni_allenamento",
    title: "Sensazioni di un allenamento",
    description: "Scrive tipo di seduta, RPE (1-10) e/o nota di un allenamento registrato (id da 'allenamenti'). " + QUEUED,
    inputSchema: {
      type: "object",
      properties: {
        id: { type: "string" },
        tipo: { type: "string" },
        rpe: { type: "number" },
        nota: { type: "string" },
      },
      required: ["id"],
    },
    annotations: { readOnlyHint: false, destructiveHint: false, openWorldHint: false },
    run: async (env, owner, args) => {
      const workoutId = reqStr(args, "id", 200);
      const payload: Args = { workoutId };
      const kind = optStr(args, "tipo", 40);
      if (kind) payload.kind = kind;
      const rpe = optNum(args, "rpe", 1, 10);
      if (rpe !== undefined) payload.rpe = Math.round(rpe);
      const note = optStr(args, "nota", 1000);
      if (note) payload.note = note;
      if (Object.keys(payload).length === 1) throw new ToolError("scrivi almeno tipo, rpe o nota");
      const w = await addWrite(env, owner, "workout_feedback", payload);
      return { richiesta: w, stato: "in attesa", nota: QUEUED };
    },
  },
  {
    name: "ritira_richiesta",
    title: "Ritira una richiesta",
    description: "Annulla una richiesta di scrittura ancora in attesa (es. se hai sbagliato qualcosa).",
    inputSchema: { type: "object", properties: { id: { type: "string" } }, required: ["id"] },
    annotations: { readOnlyHint: false, destructiveHint: false, idempotentHint: true, openWorldHint: false },
    run: async (env, owner, args) => {
      const id = reqStr(args, "id", 40);
      return { ritirata: await cancelWrite(env, owner, id) };
    },
  },
];
