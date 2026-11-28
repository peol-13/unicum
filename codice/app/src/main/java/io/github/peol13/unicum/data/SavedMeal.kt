package io.github.peol13.unicum.data

import kotlinx.serialization.Serializable

/**
 * Pasto fisso salvato (es. "Colazione"): alimenti e grammi da ricaricare con un tocco nel dialog
 * del pasto, dove restano modificabili prima di salvare. Il nome è la chiave (senza maiuscole).
 */
@Serializable
data class SavedMeal(
    val name: String,
    val items: List<DraftItem>,
    /**
     * Il pasto a cui appartiene, come tipo base ("Colazione", "Pranzo", "Cena", "Altro" per gli spuntini): scritto
     * quando lo salvi. Null per quelli salvati prima del 28/11/2026: vale il nome se è quello di un pasto
     * ("Colazione", il nome proposto), altrimenti lo impara al primo uso ([learnedType]).
     */
    val mealType: String? = null
) {
    val calories: Int get() = items.sumOf { it.food.portion(it.grams).calories }

    /** Il tipo base del pasto: quello salvato, oppure dedotto dal nome; null se non si sa. */
    val type: String?
        get() = mealType ?: MealTime.TYPES.firstOrNull { t ->
            val n = name.trim()
            n.equals(t, ignoreCase = true) || n.equals(MealTime.label(t), ignoreCase = true)
        }

    /** È un pasto salvato per [mealType] (gli spuntini con un nome proprio valgono come "Altro")? */
    fun isFor(mealType: String): Boolean = type == MealTime.baseType(mealType)

    /** Usato nel pasto [mealType]: se non aveva un tipo lo prende (null = niente da cambiare). */
    fun learnedType(mealType: String): SavedMeal? =
        if (type == null) copy(mealType = MealTime.baseType(mealType)) else null

    companion object {
        /** Aggiunge [meal] in cima; uno con lo stesso nome viene sostituito. */
        fun upsert(list: List<SavedMeal>, meal: SavedMeal): List<SavedMeal> =
            listOf(meal) + list.filterNot { it.name.equals(meal.name, true) }

        fun remove(list: List<SavedMeal>, name: String): List<SavedMeal> =
            list.filterNot { it.name.equals(name, true) }

        /** Backup: quelli già presenti (stesso nome) restano. */
        fun merge(current: List<SavedMeal>, incoming: List<SavedMeal>): List<SavedMeal> =
            current + incoming.filter { m -> current.none { it.name.equals(m.name, true) } }

        /** Pasti che corrispondono alla ricerca, con le regole degli alimenti (plurali, sinonimi, errori; vuota = tutti). */
        fun search(list: List<SavedMeal>, query: String): List<SavedMeal> = FoodCatalog.filter(query, list) { it.name }

        /**
         * Divisi per il pasto [mealType]: prima quelli di questo pasto, poi gli altri (stesso ordine della ricerca
         * dentro ciascun gruppo).
         */
        fun splitFor(list: List<SavedMeal>, mealType: String): Pair<List<SavedMeal>, List<SavedMeal>> =
            list.partition { it.isFor(mealType) }
    }
}
