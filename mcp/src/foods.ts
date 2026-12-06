// Ricerca degli alimenti per l'AI: prima quelli mandati dall'app, poi i prodotti confezionati di Open Food Facts.
// A Open Food Facts va solo il nome del cibo cercato (più paese e lingua), niente che riguardi l'utente.

export interface Food {
  nome: string;
  marca?: string;
  codice?: string;
  kcal_100g: number;
  proteine_100g?: number;
  carboidrati_100g?: number;
  grassi_100g?: number;
  /** "tuo" (creato dall'utente), "mangiato", "database" (dell'app), "openfoodfacts". */
  origine: string;
  /** Quante volte l'utente l'ha registrato. */
  volte?: number;
}

export interface FoodData {
  lingua?: string;
  /** Come lo scrive Open Food Facts, es. "en:italy". */
  paese?: string;
  elenco?: Food[];
}

const SEARCH_URL = "https://search.openfoodfacts.org/search";
const USER_AGENT = "UNICUM/1.5 (+https://github.com/peol-13/unicum)";
const MAX_OWN = 6;
const MAX_ONLINE = 6;
/** Al massimo quanti cibi di una chiamata si cercano anche online. */
const MAX_ONLINE_SEARCHES = 6;

const normalize = (s: string) => s.toLowerCase().normalize("NFD").replace(/\p{M}+/gu, "");
const words = (s: string) => normalize(s).split(/[^a-z0-9]+/).filter((w) => w.length > 1);
/** Singolare e plurale: via l'ultima vocale delle parole lunghe ("panate" trova "panata"). */
const stem = (w: string) => (w.length > 3 ? w.replace(/[aeiou]$/, "") : w);
const SKIP = new Set(["di", "al", "alla", "con", "il", "la", "le", "in", "da", "del", "della", "the", "of", "with"]);

/** Gli alimenti di [list] che corrispondono, i migliori prima; [full] = contengono tutte le parole cercate. */
export function matchFoods(list: Food[], query: string): Array<{ food: Food; full: boolean }> {
  const q = words(query).filter((w) => !SKIP.has(w)).map(stem);
  if (q.length === 0) return [];
  const rank: Record<string, number> = { tuo: 0, mangiato: 1, database: 2 };
  return list
    .map((food) => {
      const w = words(`${food.nome} ${food.marca ?? ""}`);
      const hits = q.filter((t) => w.some((x) => x.startsWith(t))).length;
      return { food, hits, extra: Math.max(0, w.length - q.length) };
    })
    .filter((m) => m.hits * 2 >= q.length && m.hits > 0)
    .sort(
      (a, b) =>
        b.hits - a.hits ||
        (rank[a.food.origine] ?? 3) - (rank[b.food.origine] ?? 3) ||
        (b.food.volte ?? 0) - (a.food.volte ?? 0) ||
        a.extra - b.extra
    )
    .slice(0, MAX_OWN)
    .map((m) => ({ food: m.food, full: m.hits === q.length }));
}

const num = (v: unknown) => (typeof v === "number" && isFinite(v) ? v : typeof v === "string" && v !== "" && isFinite(+v) ? +v : undefined);
const r1 = (v: number | undefined) => (v === undefined ? undefined : Math.round(v * 10) / 10);

/** Prodotti con valori credibili della risposta di Open Food Facts (stesse soglie dell'app). */
export function parseProducts(body: unknown): Food[] {
  const hits = (body as { hits?: unknown[] })?.hits;
  if (!Array.isArray(hits)) return [];
  const out: Food[] = [];
  for (const h of hits as Array<Record<string, unknown>>) {
    const code = typeof h.code === "string" && /^\d{6,20}$/.test(h.code) ? h.code : null;
    const name = typeof h.product_name === "string" ? h.product_name.trim().slice(0, 100) : "";
    const n = (h.nutriments ?? {}) as Record<string, unknown>;
    const kcal = num(n["energy-kcal_100g"]);
    const p = num(n["proteins_100g"]);
    const c = num(n["carbohydrates_100g"]);
    const f = num(n["fat_100g"]);
    if (!code || !name || kcal === undefined || kcal <= 0 || kcal > 950) continue;
    if (p === undefined && c === undefined && f === undefined) continue;
    if ((p ?? 0) + (c ?? 0) + (f ?? 0) > 105) continue;
    const brands = Array.isArray(h.brands) ? h.brands[0] : typeof h.brands === "string" ? h.brands.split(",")[0] : undefined;
    const brand = typeof brands === "string" ? brands.replace(/^[a-z]{2}:/, "").trim().slice(0, 60) : "";
    out.push({
      nome: name,
      marca: brand || undefined,
      codice: code,
      kcal_100g: Math.round(kcal),
      proteine_100g: r1(p),
      carboidrati_100g: r1(c),
      grassi_100g: r1(f),
      origine: "openfoodfacts",
    });
  }
  return out.slice(0, MAX_ONLINE);
}

/** Prodotti per nome, prima quelli venduti nel paese dell'utente; null = il servizio non ha risposto. */
async function searchOnline(query: string, data: FoodData | null, base: string): Promise<Food[] | null> {
  const clean = words(query).join(" ");
  if (!clean) return [];
  const lang = /^[a-z]{2}$/.test(data?.lingua ?? "") ? (data!.lingua as string) : "it";
  const country = /^en:[a-z-]+$/.test(data?.paese ?? "") ? data!.paese : undefined;
  const run = async (q: string): Promise<Food[] | null> => {
    const url = `${base}?q=${encodeURIComponent(q)}&page_size=20&fields=code,product_name,brands,nutriments&langs=${lang === "en" ? "en" : lang + ",en"}`;
    try {
      const res = await fetch(url, { headers: { "User-Agent": USER_AGENT, Accept: "application/json" }, signal: AbortSignal.timeout(6000) });
      return res.ok ? parseProducts(await res.json()) : null;
    } catch {
      return null;
    }
  };
  if (country) {
    const local = await run(`${clean} countries:"${country}"`);
    if (local === null || local.length > 0) return local;
  }
  return run(clean);
}

export async function searchFoods(data: FoodData | null, names: string[], base = SEARCH_URL) {
  const list = data?.elenco ?? [];
  let searches = 0;
  const results = await Promise.all(
    names.map(async (name) => {
      const own = matchFoods(list, name);
      // Online solo se tra i suoi non c'è una corrispondenza piena con dati veri (database, personale o con codice):
      // un nome scritto in passato dall'AI non basta
      const solid = own.some((m) => m.full && (m.food.origine !== "mangiato" || m.food.codice));
      let online: Food[] | null = [];
      if (!solid && searches < MAX_ONLINE_SEARCHES) {
        searches++;
        online = await searchOnline(name, data, base);
      }
      return {
        cercato: name,
        trovati: [...own.map((m) => (m.full ? m.food : { ...m.food, soloInParte: true })), ...(online ?? [])],
        ...(online === null ? { nota: "ricerca dei prodotti di marca non disponibile ora" } : {}),
      };
    })
  );
  return { risultati: results, ...(data ? {} : { nota: "L'app non ha ancora mandato l'elenco degli alimenti: va aperta UNICUM." }) };
}
