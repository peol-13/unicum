package io.github.peol13.unicum.data

import io.github.peol13.unicum.i18n.tk

import io.github.peol13.unicum.i18n.I18n
import io.github.peol13.unicum.i18n.tr

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    private const val CLASSIC_SEARCH_URL = "https://world.openfoodfacts.org/cgi/search.pl"
    private const val KCAL_FILTER = "nutriments.energy-kcal_100g:>0"
    private val USER_AGENT = AppInfo.USER_AGENT
    const val SOURCE = "openfoodfacts"
    const val ID_PREFIX = "off:"
    val CATEGORY = tk("Marche")
    private const val FIELDS = "code,product_name,brands,nutriments"

    /**
     * Cerca prodotti per nome o marca. Non solleva eccezioni: l'errore è dentro il [Result].
     *
     * Nell'indice di ricerca la maggior parte dei prodotti non ha valori nutrizionali (misurato a novembre 2026:
     * per "coca cola", "mozzarella", "kinder bueno" tutti i primi 25 risultati ne erano senza, quindi l'app non
     * mostrava niente). Per questo la ricerca chiede al server solo i prodotti con le kcal ([searchUrl]).
     * Se non trova nulla riprova una volta con la ricerca classica del sito, più completa ma lenta e spesso
     * sovraccarica (503): un suo errore non cancella la risposta vuota della prima.
     */
    suspend fun search(query: String, limit: Int = 25): Result<List<Food>> {
        if (luceneQuery(query).isBlank()) return Result.success(emptyList())
        val lang = I18n.locale.language
        val first = request(searchUrl(query, lang, limit)) { body -> body?.let { parseSearch(it) } ?: emptyList() }
        if (first.getOrNull()?.isNotEmpty() == true) return first
        val fallback = request(classicSearchUrl(query, limit)) { body -> body?.let { parseSearch(it) } ?: emptyList() }
        return when {
            fallback.getOrNull()?.isNotEmpty() == true -> fallback
            first.isSuccess -> first
            else -> fallback.takeIf { it.isSuccess } ?: first
        }
    }

    /**
     * Indirizzo della ricerca (search-a-licious, sintassi Lucene). La ricerca dell'utente viene ripulita dai
     * caratteri speciali della sintassi; l'indice distingue gli accenti ("müller" trova 3 prodotti, "muller" 58),
     * quindi una parola accentata si cerca in entrambe le forme: `(müller OR muller)`. Si aggiunge il filtro sui
     * prodotti con le kcal e le lingue dei nomi: quella dell'app e l'inglese.
     */
    fun searchUrl(query: String, lang: String, limit: Int = 25): String {
        val q = luceneQuery(query) + " $KCAL_FILTER"
        val langs = listOf(lang.lowercase(), "en").distinct().joinToString(",")
        return "$SEARCH_URL?q=${URLEncoder.encode(q, "UTF-8")}&page_size=$limit&fields=$FIELDS&langs=$langs"
    }

    /** Ricerca classica del sito (`search.pl`): usata solo come secondo tentativo. */
    fun classicSearchUrl(query: String, limit: Int = 25): String =
        "$CLASSIC_SEARCH_URL?search_terms=${URLEncoder.encode(query.trim(), "UTF-8")}" +
            "&search_simple=1&action=process&json=1&page_size=$limit&fields=$FIELDS"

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
     */
    private suspend fun <T> request(url: String, parse: (String?) -> T): Result<T> = withContext(Dispatchers.IO) {
        try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 12_000
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json")
            }
            try {
                when (val status = conn.responseCode) {
                    200 -> Result.success(parse(conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }))
                    404 -> Result.success(parse(null))
                    else -> throw IOException("HTTP $status")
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
