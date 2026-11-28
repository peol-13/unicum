package io.github.peol13.unicum.data

import io.github.peol13.unicum.data.db.MealEntity
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * I pasti registrati prima che il catalogo avesse fibre, zuccheri, sale, vitamine e minerali (28/11/2026) li
 * ricevono una volta sola, così i totali del giorno valgono anche per lo storico.
 *
 * Regole prudenti: si completa solo una voce che viene **di sicuro** da un alimento del catalogo, cioè stesso nome e
 * kcal uguali (±1) a quelle della porzione calcolata ora dal catalogo; si riempiono solo i campi vuoti (un valore
 * scritto dall'utente o da Open Food Facts non si tocca mai). Un alimento personale con lo stesso nome di uno del
 * catalogo vince nella ricerca, quindi una voce con kcal diverse resta com'è.
 */
object NutrientBackfill {
    /** Versione dei dati del catalogo: aumentarla se cambiano i valori, per ripassare i pasti (solo campi vuoti). */
    const val VERSION = 1

    /** La voce completata, oppure null se non c'è niente da fare. */
    fun fill(meal: MealEntity, catalog: (String) -> Food? = ::catalogFood): MealEntity? {
        if (meal.grams <= 0f) return null
        val food = catalog(meal.foodName) ?: return null
        val portion = food.portion(meal.grams.roundToInt())
        if (abs(portion.calories - meal.kcal) > 1f) return null
        val micros = mergeMicros(meal.micros, portion.micros)
        val filled = meal.copy(
            fiber = meal.fiber ?: portion.fiber,
            sugars = meal.sugars ?: portion.sugars,
            salt = meal.salt ?: portion.salt,
            micros = micros
        )
        return filled.takeIf { it != meal }
    }

    private val byName: Map<String, Food> by lazy { FoodCatalog.defaultFoods.associateBy { it.name } }

    private fun catalogFood(name: String): Food? = byName[name]

    /** I valori già presenti restano; quelli mancanti arrivano dal catalogo. */
    private fun mergeMicros(current: Micros?, extra: Micros?): Micros? {
        if (extra == null) return current
        if (current == null) return extra
        return Micros(
            current.ironMg ?: extra.ironMg, current.calciumMg ?: extra.calciumMg,
            current.potassiumMg ?: extra.potassiumMg, current.magnesiumMg ?: extra.magnesiumMg,
            current.vitaminCMg ?: extra.vitaminCMg, current.vitaminAUg ?: extra.vitaminAUg
        )
    }
}
