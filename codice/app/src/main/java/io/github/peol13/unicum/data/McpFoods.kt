package io.github.peol13.unicum.data

import android.content.Context
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.roundToInt

/**
 * Gli alimenti per "La tua AI": l'elenco mandato al server (lo strumento `cerca_alimenti` cerca lì) e il
 * riconoscimento di quello che l'AI registra, così si usano gli alimenti che l'app ha già, con i loro valori, invece
 * di crearne di nuovi con i numeri stimati dall'AI.
 */
object McpFoods {

    /** Quantità scritte nel nome tra parentesi: "(13 pezzi)", "(circa 200 g)", "(2 fette)". La quantità sta nei grammi. */
    private val QUANTITY = Regex(
        """\s*\(\s*(?:circa\s+|ca\.?\s+|~\s*)?\d+(?:[.,]\d+)?\s*(?:pz|pezz[oi]|g|gr|grammi|ml|porzion[ei]|fett[ae]|unità)\.?\s*\)""",
        RegexOption.IGNORE_CASE
    )

    fun cleanName(name: String): String = name.replace(QUANTITY, "").trim().ifEmpty { name.trim() }

    /** L'alimento di [foods] con questo nome (senza badare a maiuscole e accenti); il primo dell'elenco vince. */
    fun match(name: String, foods: List<Food>): Food? {
        val wanted = FoodCatalog.normalize(cleanName(name))
        return foods.firstOrNull { FoodCatalog.normalize(it.name) == wanted }
    }

    /** Tutto quello che l'app conosce: alimenti tuoi, poi quelli già mangiati, poi il database di base. */
    suspend fun known(context: Context): List<Food> =
        UnicumRepository.loadCustomFoods(context) + UnicumRepository.usedFoods(context) + FoodCatalog.defaultFoods

    /**
     * L'alimento a cui si riferisce l'AI: dal codice a barre (tuo, salvato, o scaricato da Open Food Facts e salvato),
     * altrimenti dal nome tra quelli [known]. Null = l'app non lo ha: restano i valori dell'AI.
     */
    suspend fun resolve(context: Context, name: String, barcode: String?, known: List<Food>): Food? {
        if (barcode != null) {
            val local = known.firstOrNull { it.barcode == barcode } ?: UnicumRepository.cachedFoodByBarcode(context, barcode)
            if (local != null) return local
            val online = OpenFoodFacts.byBarcode(barcode).getOrNull()
            if (online != null) {
                UnicumRepository.cacheOnlineFoods(context, listOf(online))
                return online
            }
        }
        return match(name, known)
    }

    /** La parte "foods" della copia dei dati: paese e lingua per cercare i prodotti di marca, ed elenco degli alimenti. */
    suspend fun snapshot(context: Context): JsonObject {
        val custom = UnicumRepository.loadCustomFoods(context)
        val used = UnicumRepository.usedFoods(context)
        val times = UnicumRepository.foodUsage(context).groupingBy { it.foodName }.eachCount()
        val lang = io.github.peol13.unicum.i18n.I18n.locale.language
        val country = OpenFoodFacts.countryTag(
            runCatching { io.github.peol13.unicum.i18n.AppLocales.systemLocale().country }.getOrNull(), lang
        )
        val seen = HashSet<String>()
        return buildJsonObject {
            put("lingua", lang)
            if (country != null) put("paese", country)
            put("elenco", buildJsonArray {
                fun addAll(foods: List<Food>, origin: String) = foods.forEach { f ->
                    if (f.name.isBlank() || !seen.add(f.name.lowercase())) return@forEach
                    add(buildJsonObject {
                        put("nome", f.name)
                        f.brand?.takeIf { it.isNotBlank() }?.let { put("marca", it) }
                        f.barcode?.let { put("codice", it) }
                        put("kcal_100g", f.caloriesPer100g)
                        put("proteine_100g", r1(f.proteinPer100g))
                        put("carboidrati_100g", r1(f.carbsPer100g))
                        put("grassi_100g", r1(f.fatsPer100g))
                        put("origine", origin)
                        times[f.name]?.let { put("volte", it) }
                    })
                }
                addAll(custom, "tuo")
                addAll(used, "mangiato")
                addAll(FoodCatalog.defaultFoods, "database")
            })
        }
    }

    private fun r1(v: Float): Double = (v * 10).roundToInt() / 10.0
}
