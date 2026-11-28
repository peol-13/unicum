package io.github.peol13.unicum.data

import java.time.LocalDate

/** Una voce registrata, ridotta a quello che serve per contare l'uso degli alimenti (query leggera del DAO). */
data class UsageRow(val foodName: String, val mealType: String, val date: String)

/**
 * Quanto si usa ogni alimento, per ordinare il dialog del pasto (richiesta dell'utente, 28/11/2026):
 * a ricerca vuota i 6 alimenti più mangiati in quel pasto, e nella ricerca, tra le corrispondenze buone,
 * prima i più usati.
 *
 * "Più usato" = più volte registrato negli ultimi [RECENT_DAYS] giorni (le abitudini cambiano), a parità più volte
 * in tutto lo storico, poi il più recente. Per i pasti "Altro" contano tutti gli spuntini, anche quelli con un nome
 * proprio ("Spuntino mattina"), come già per i suggerimenti di prima.
 */
object FoodUsage {
    const val RECENT_DAYS = 90L

    /** La voce [rowType] appartiene al pasto [mealType]? */
    fun sameMeal(rowType: String, mealType: String): Boolean =
        if (MealTime.isOther(mealType)) MealTime.isOther(rowType) else rowType.trim().equals(mealType.trim(), ignoreCase = true)

    /** I nomi degli alimenti di [rows], dal più usato. */
    fun ranking(rows: List<UsageRow>, today: LocalDate = DateUtils.today()): List<String> {
        val since = today.minusDays(RECENT_DAYS).toString()
        class Count(var recent: Int = 0, var all: Int = 0, var last: String = "")
        val counts = LinkedHashMap<String, Count>()
        for (r in rows) {
            val c = counts.getOrPut(r.foodName) { Count() }
            c.all++
            if (r.date >= since) c.recent++
            if (r.date > c.last) c.last = r.date
        }
        return counts.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Count>> { it.value.recent }
                    .thenByDescending { it.value.all }
                    .thenByDescending { it.value.last }
            )
            .map { it.key }
    }

    /** I nomi degli alimenti mangiati nel pasto [mealType], dal più usato. */
    fun rankingFor(rows: List<UsageRow>, mealType: String, today: LocalDate = DateUtils.today()): List<String> =
        ranking(rows.filter { sameMeal(it.mealType, mealType) }, today)
}
