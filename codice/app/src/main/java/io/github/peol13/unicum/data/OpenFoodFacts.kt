package io.github.peol13.unicum.data

import io.github.peol13.unicum.i18n.tk

import io.github.peol13.unicum.i18n.AppLocales
import io.github.peol13.unicum.i18n.I18n
import io.github.peol13.unicum.i18n.tr

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.text.Normalizer
import kotlin.math.roundToInt

/**
 * Client minimale di Open Food Facts (database alimentare aperto, licenza ODbL): prodotti confezionati
 * con marca e valori per 100 g: ricerca per nome e per codice a barre.
 *
 * Regole d'uso del servizio: identificarsi con uno User-Agent, non fare troppe richieste (qui una ricerca
 * per volta e solo quando l'utente la chiede) e citare la fonte nell'interfaccia.
 */
object OpenFoodFacts {
    private const val SEARCH_URL = "https://search.openfoodfacts.org/search"
    private const val PRODUCT_URL = "https://world.openfoodfacts.org/api/v2/product"
    private const val PRODUCTS_URL = "https://world.openfoodfacts.org/api/v2/search"
    private const val KCAL_FILTER = "nutriments.energy-kcal_100g:>0"
    private val USER_AGENT = AppInfo.USER_AGENT
    const val SOURCE = "openfoodfacts"
    const val ID_PREFIX = "off:"
    val CATEGORY = tk("Marche")
    private const val FIELDS = "code,product_name,brands,nutriments"

    /**
     * Cerca prodotti per nome o marca. Non solleva eccezioni: l'errore è dentro il [Result].
     *
     * Come funziona l'indice di ricerca (misurato il 30/11/2026): trova bene i **nomi** dei prodotti di ogni paese,
     * ma i **valori nutrizionali** li ha quasi solo per quelli venduti negli Stati Uniti (con le kcal: 27 prodotti
     * italiani, 114 francesi, oltre 10.000 americani). Cercando "mozzarella" con il filtro sulle kcal uscivano Kraft
     * e Velveeta. Per questo, in due passi:
     * 1. i prodotti **venduti nel paese dell'utente** ([countryTag]) si cercano per nome nell'indice, senza filtro
     *    sulle kcal ([countrySearchUrl]), e da lì si prendono solo i codici;
     * 2. i valori di quei codici arrivano dall'API dei prodotti ([byCodesUrl]), che li ha completi; l'ordine resta
     *    quello della ricerca. Per "mozzarella": Granarolo, Galbani, Coop, Conad, MD, in meno di un secondo.
     *    Questa API conta come "ricerca" nei limiti di Open Food Facts: **10 al minuto per indirizzo IP** (oltre
     *    risponde 503). L'app ne usa al massimo [quota] e non la riprova mai; a quota finita, o se fallisce, restano
     *    i prodotti di tutto il mondo e la risposta non entra nella cache (la volta dopo si riprova col paese).
     * Se così si trovano meno di [FEW] prodotti (o il paese non è noto) si aggiungono, sotto, quelli di tutto il
     * mondo con le kcal ([searchUrl]). La ricerca classica del sito (`search.pl`) non si usa più: rispondeva in
     * 10-15 s ed è spesso spenta (503 "temporarily unavailable").
     *
     * Dopo [BUDGET_MS] non parte più nessuna richiesta e si mostra quello che è arrivato (quella in corso finisce
     * comunque entro il suo timeout: la lettura di un socket non si interrompe). Le risposte restano in memoria per
     * qualche minuto ([cache]): riscrivendo la stessa ricerca non si richiama il servizio.
     */
    suspend fun search(query: String, limit: Int = 25): Result<List<Food>> {
        if (luceneQuery(query).isBlank()) return Result.success(emptyList())
        AnonCount.action("ricerca-online") // solo che c'è stata una ricerca, mai cosa
        val lang = I18n.locale.language
        val country = countryTag(runCatching { AppLocales.systemLocale().country }.getOrNull(), lang)
        val key = cacheKey(query, lang, country)
        cache.get(key)?.let { return Result.success(it) }

        val found = mutableListOf<Food>()
        var error: Throwable? = null
        var anySuccess = false
        // Il passo del paese non è riuscito (errore o quota finita): risposta da non ricordare
        var degraded = false
        val finished = withTimeoutOrNull(BUDGET_MS) {
            if (country != null) {
                request(countrySearchUrl(query, lang, country, limit + 5)) { body -> body?.let { parseCodes(it) } ?: emptyList() }
                    .onSuccess { codes ->
                        when {
                            codes.isEmpty() -> anySuccess = true
                            !quota.tryAcquire() -> degraded = true
                            else -> request(byCodesUrl(codes), retry = false) { body -> body?.let { parseByCodes(it, codes) } ?: emptyList() }
                                .onSuccess { anySuccess = true; found += it }
                                .onFailure { error = it; degraded = true }
                        }
                    }
                    .onFailure { error = it; degraded = true }
            }
            // Senza connessione non serve un secondo tentativo
            if (found.size < FEW && error !is UnknownHostException) {
                request(searchUrl(query, lang, limit)) { body -> body?.let { parseSearch(it) } ?: emptyList() }
                    .onSuccess { anySuccess = true; found += it }
                    .onFailure { if (error == null) error = it }
            }
            true
        }
        val foods = found.distinctBy { it.name.lowercase() }.take(limit)
        return when {
            foods.isNotEmpty() -> Result.success(foods).also { if (finished != null && !degraded) cache.put(key, foods) }
            anySuccess && finished != null -> Result.success(emptyList<Food>()).also { if (!degraded) cache.put(key, foods) }
            finished == null -> Result.failure(SocketTimeoutException("budget"))
            else -> Result.failure(error ?: IOException("no result"))
        }
    }

    /** Sotto questo numero di prodotti del proprio paese si aggiungono quelli di tutto il mondo. */
    private const val FEW = 8
    /** Tempo massimo di una ricerca, tutti i passi insieme. */
    private const val BUDGET_MS = 15_000L

    /**
     * Il paese dei prodotti da cercare, come lo scrive Open Food Facts ("en:italy"): dalla regione del telefono,
     * altrimenti dalla lingua dell'app (l'inglese non dice il paese: null = nessun filtro).
     */
    fun countryTag(region: String?, lang: String): String? {
        val byRegion = mapOf(
            "IT" to "italy", "SM" to "italy", "VA" to "italy", "ES" to "spain", "FR" to "france", "DE" to "germany",
            "AT" to "austria", "CH" to "switzerland", "PT" to "portugal", "BR" to "brazil", "GB" to "united-kingdom",
            "IE" to "ireland", "US" to "united-states", "CA" to "canada", "BE" to "belgium", "NL" to "netherlands",
            "LU" to "luxembourg", "MX" to "mexico", "AR" to "argentina", "AU" to "australia"
        )
        val byLang = mapOf("it" to "italy", "es" to "spain", "fr" to "france", "de" to "germany", "pt" to "portugal")
        val name = region?.uppercase()?.let { byRegion[it] } ?: byLang[lang.lowercase()] ?: return null
        return "en:$name"
    }

    /**
     * Indirizzo della ricerca nel mondo (search-a-licious, sintassi Lucene). La ricerca dell'utente viene ripulita
     * dai caratteri speciali della sintassi; l'indice distingue gli accenti ("müller" trova 3 prodotti, "muller" 58),
     * quindi una parola accentata si cerca in entrambe le forme: `(müller OR muller)`. Si aggiunge il filtro sui
     * prodotti con le kcal e le lingue dei nomi: quella dell'app e l'inglese.
     */
    fun searchUrl(query: String, lang: String, limit: Int = 25): String {
        val q = luceneQuery(query) + " $KCAL_FILTER"
        return "$SEARCH_URL?q=${URLEncoder.encode(q, "UTF-8")}&page_size=$limit&fields=$FIELDS&langs=${langs(lang)}"
    }

    /** Primo passo: i codici dei prodotti venduti in [country] che corrispondono alla ricerca (solo il campo code). */
    fun countrySearchUrl(query: String, lang: String, country: String, limit: Int = 30): String {
        val q = luceneQuery(query) + " countries:\"$country\""
        return "$SEARCH_URL?q=${URLEncoder.encode(q, "UTF-8")}&page_size=$limit&fields=code&langs=${langs(lang)}"
    }

    /** Secondo passo: i prodotti con questi codici, con nome, marca e valori completi. */
    fun byCodesUrl(codes: List<String>): String =
        "$PRODUCTS_URL?code=${URLEncoder.encode(codes.joinToString(","), "UTF-8")}&page_size=${codes.size}&fields=$FIELDS"

    private fun langs(lang: String) = listOf(lang.lowercase(), "en").distinct().joinToString(",")

    /** I codici della risposta del primo passo, nell'ordine della ricerca, senza doppioni. */
    fun parseCodes(json: String): List<String> {
        val hits = JSONObject(json).optJSONArray("hits") ?: return emptyList()
        return (0 until hits.length()).mapNotNull { i ->
            hits.optJSONObject(i)?.optString("code")?.trim()?.takeIf { c -> c.isNotEmpty() && c.all(Char::isDigit) }
        }.distinct()
    }

    /** Prodotti del secondo passo rimessi nell'ordine dei [codes] (l'API li restituisce nel suo). */
    fun parseByCodes(json: String, codes: List<String>): List<Food> {
        val pos = codes.withIndex().associate { (i, c) -> c to i }
        return parseSearch(json).sortedBy { pos[it.barcode] ?: Int.MAX_VALUE }
    }

    /** Richieste all'API di ricerca dei prodotti nell'ultimo minuto: sotto il limite di 10 di Open Food Facts. */
    internal val quota = RateLimit(max = 8, windowMs = 60_000L)

    /** Al massimo [max] permessi in ogni finestra scorrevole di [windowMs]. */
    internal class RateLimit(private val max: Int, private val windowMs: Long, private val now: () -> Long = System::currentTimeMillis) {
        private val times = ArrayDeque<Long>()
        @Synchronized fun tryAcquire(): Boolean {
            val t = now()
            while (times.isNotEmpty() && t - times.first() >= windowMs) times.removeFirst()
            if (times.size >= max) return false
            times.addLast(t)
            return true
        }
    }

    /** Ricerche già fatte (ultimi minuti): tornando alla stessa parola non si richiama il servizio. */
    internal val cache = SearchCache()

    private fun cacheKey(query: String, lang: String, country: String?) =
        "${luceneQuery(query).lowercase()}|$lang|${country.orEmpty()}"

    /** Piccola cache in memoria: al massimo [max] ricerche, ognuna valida [ttlMs]. */
    internal class SearchCache(
        private val max: Int = 30,
        private val ttlMs: Long = 10 * 60_000L,
        private val now: () -> Long = System::currentTimeMillis
    ) {
        private val map = LinkedHashMap<String, Pair<Long, List<Food>>>(16, .75f, true)
        @Synchronized fun get(key: String): List<Food>? {
            val (at, foods) = map[key] ?: return null
            if (now() - at > ttlMs) { map.remove(key); return null }
            return foods
        }
        @Synchronized fun put(key: String, foods: List<Food>) {
            map[key] = now() to foods
            while (map.size > max) map.remove(map.keys.first())
        }
    }

    /** Parole della ricerca senza i caratteri speciali di Lucene; le parole accentate anche senza accenti. */
    fun luceneQuery(query: String): String {
        val clean = query.map { if (it.isLetterOrDigit() || it == '\'' || it.isWhitespace()) it else ' ' }.joinToString("")
        return clean.split(Regex("\\s+")).filter { it.isNotBlank() }.joinToString(" ") { word ->
            // AND / OR / NOT scritti dall'utente sono parole, non operatori
            val w = if (word in setOf("AND", "OR", "NOT")) word.lowercase() else word
            val plain = Normalizer.normalize(w, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            if (plain != w) "($w OR $plain)" else w
        }
    }

    /** Cerca un prodotto dal codice a barre. Successo con `null` = codice sconosciuto o senza valori nutrizionali. */
    suspend fun byBarcode(code: String): Result<Food?> = request(
        "$PRODUCT_URL/${URLEncoder.encode(code.trim(), "UTF-8")}.json?fields=$FIELDS"
    ) { body -> body?.let { parseProduct(it, code) } }

    /**
     * GET con User-Agent e timeout; [parse] riceve il corpo della risposta oppure null se il server
     * risponde 404 (prodotto inesistente). Errori di rete e risposte diverse da 200 finiscono nel [Result].
     * Un server momentaneamente sovraccarico (502, 503, 504: capita spesso) si riprova una volta, dopo un attimo,
     * salvo [retry] false (API con un limite di richieste al minuto, dove il 503 vuol dire "troppe richieste").
     */
    private suspend fun <T> request(url: String, retry: Boolean = true, parse: (String?) -> T): Result<T> {
        val first = requestOnce(url, parse)
        if (!retry || (first.exceptionOrNull() as? HttpStatusException)?.status !in RETRY_STATUS) return first
        delay(800)
        return requestOnce(url, parse)
    }

    private val RETRY_STATUS = setOf(502, 503, 504)

    /** Risposta HTTP diversa da 200 e 404. */
    class HttpStatusException(val status: Int) : IOException("HTTP $status")

    private suspend fun <T> requestOnce(url: String, parse: (String?) -> T): Result<T> = withContext(Dispatchers.IO) {
        try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6_000
                readTimeout = 8_000
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json")
            }
            try {
                when (val status = conn.responseCode) {
                    200 -> Result.success(parse(conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }))
                    404 -> Result.success(parse(null))
                    else -> throw HttpStatusException(status)
                }
            } finally {
                conn.disconnect()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Risposta di `/api/v2/product/<codice>`: il prodotto sta in "product". */
    fun parseProduct(json: String, code: String): Food? {
        val root = JSONObject(json)
        if (root.optInt("status", 1) == 0) return null
        val product = root.optJSONObject("product") ?: return null
        if (!product.has("code")) product.put("code", code)
        return toFood(product)
    }

    /** Messaggio comprensibile per l'utente. */
    fun friendlyError(e: Throwable): String = when (e) {
        is UnknownHostException -> tr("Nessuna connessione a internet.")
        is SocketTimeoutException -> tr("Open Food Facts non risponde: riprova tra poco.")
        else -> tr("Ricerca online non riuscita (%s).", e.message ?: e.javaClass.simpleName)
    }

    /**
     * Legge la risposta della ricerca. I prodotti senza nome o senza valori nutrizionali credibili
     * vengono scartati (nel database ce ne sono molti incompleti) e i doppioni uniti.
     */
    fun parseSearch(json: String): List<Food> {
        // "hits" nella ricerca nuova, "products" in quella classica
        val root = JSONObject(json)
        val hits = root.optJSONArray("hits") ?: root.optJSONArray("products") ?: return emptyList()
        val out = mutableListOf<Food>()
        for (i in 0 until hits.length()) {
            val hit = hits.optJSONObject(i) ?: continue
            toFood(hit)?.let { out += it }
        }
        return out.distinctBy { it.name.lowercase() }
    }

    private fun toFood(hit: JSONObject): Food? {
        val code = hit.optString("code").takeIf { it.isNotBlank() } ?: return null
        val product = hit.optString("product_name").trim().takeIf { it.isNotEmpty() } ?: return null
        val n = hit.optJSONObject("nutriments") ?: return null

        fun value(key: String): Double? = n.optDouble(key, Double.NaN).takeIf { !it.isNaN() }

        val protein = value("proteins_100g")
        val carbs = value("carbohydrates_100g")
        val fats = value("fat_100g")
        if (protein == null && carbs == null && fats == null) return null

        // Calorie: dal campo kcal, altrimenti convertendo i kJ
        val kcal = value("energy-kcal_100g") ?: value("energy_100g")?.let { it / 4.184 } ?: return null
        val p = protein ?: 0.0
        val c = carbs ?: 0.0
        val f = fats ?: 0.0
        if (kcal < 0 || kcal > 950 || p < 0 || c < 0 || f < 0 || p + c + f > 105) return null

        // Valori facoltativi: se mancano o sono impossibili restano vuoti
        fun optional(key: String) = value(key)?.takeIf { it in 0.0..100.0 }?.toFloat()
        val salt = optional("salt_100g") ?: value("sodium_100g")?.let { it * 2.5 }?.takeIf { it in 0.0..100.0 }?.toFloat()

        val brand = brandOf(hit)
        return Food(
            name = displayName(product, brand),
            caloriesPer100g = kcal.roundToInt(),
            proteinPer100g = p.toFloat(),
            carbsPer100g = c.toFloat(),
            fatsPer100g = f.toFloat(),
            category = CATEGORY,
            brand = brand,
            barcode = code,
            fiberPer100g = optional("fiber_100g"),
            sugarsPer100g = optional("sugars_100g"),
            saltPer100g = salt,
            micros = micros(::value)
        )
    }

    /**
     * Vitamine e minerali, quando il prodotto li ha (raramente: quasi solo cibi arricchiti, e solo dal dettaglio
     * del prodotto, non dall'indice di ricerca). I campi `*_100g` di Open Food Facts sono in **grammi** per 100 g
     * qualunque sia l'unità scritta sull'etichetta (`iron_100g` 0.0028 = 2,8 mg). Valori impossibili scartati.
     */
    internal fun micros(value: (String) -> Double?): Micros? {
        fun mg(key: String, max: Double) = value(key)?.times(1000)?.takeIf { it >= 0 && it <= max }?.toFloat()
        return Micros(
            ironMg = mg("iron_100g", 100.0),
            calciumMg = mg("calcium_100g", 5000.0),
            potassiumMg = mg("potassium_100g", 10000.0),
            magnesiumMg = mg("magnesium_100g", 2000.0),
            vitaminCMg = mg("vitamin-c_100g", 5000.0),
            vitaminAUg = value("vitamin-a_100g")?.times(1_000_000)?.takeIf { it >= 0 && it <= 30000 }?.toFloat()
        ).orNullIfEmpty()
    }

    /**
     * La prima marca: nella ricerca arriva come lista di etichette ("xx:mulino-bianco"), nel dettaglio prodotto
     * e nella ricerca classica come testo separato da virgole ("Coca-Cola").
     */
    private fun brandOf(hit: JSONObject): String? {
        val arr = hit.optJSONArray("brands")
        if (arr != null && arr.length() > 0) return brandFromTag(arr.optString(0))
        return hit.optString("brands").split(",").firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
    }

    /** "xx:mulino-bianco" → "Mulino Bianco"; un nome già scritto per esteso ("Ferrero") resta com'è. */
    fun brandFromTag(tag: String): String? {
        val t = tag.trim().replace(Regex("^[a-z]{2}:"), "").trim()
        if (t.isEmpty()) return null
        if (t != t.lowercase() || ' ' in t) return t
        return t.split('-').filter { it.isNotEmpty() }.joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
    }

    /** "Nutella (Ferrero)": il nome contiene la marca così resta unico e riconoscibile nell'elenco. */
    fun displayName(product: String, brand: String?): String {
        val name = product.replaceFirstChar { it.uppercase() }
        return if (brand.isNullOrBlank() || name.contains(brand, ignoreCase = true)) name else "$name ($brand)"
    }
}
