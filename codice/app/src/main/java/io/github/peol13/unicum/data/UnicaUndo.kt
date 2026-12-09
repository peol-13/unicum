package io.github.peol13.unicum.data

import android.content.Context
import io.github.peol13.unicum.UnicumAppState
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Il tasto "Annulla" sotto le azioni di Unica: per ogni scrittura si tiene come tornare indietro, salvato nella chat.
 * Le cancellazioni non sono qui (chiedono già conferma). Se nel frattempo la cosa è stata cambiata a mano non si tocca.
 */
object UnicaUndo {
    @Serializable
    private data class Data(
        val type: String,
        val ids: List<Long> = emptyList(),
        val runIds: List<String> = emptyList(),
        val runBefore: PlannedRun? = null,
        val runAfter: PlannedRun? = null,
        val date: String = "",
        val mealBefore: Meal? = null,
        val mealAfter: Meal? = null,
        val key: String = "",
        val rpeBefore: Int? = null,
        val kindBefore: String? = null,
        val noteBefore: String? = null,
        val plan: List<PlanSlot> = emptyList()
    )

    @Serializable
    private data class PlanSlot(val date: String, val type: String, val foods: List<PlanFood>)

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private fun pack(d: Data) = json.encodeToString(Data.serializer(), d)

    fun meals(ids: List<Long>) = pack(Data("pasti", ids = ids))
    fun mealEdit(date: String, before: Meal, after: Meal) = pack(Data("pasto", date = date, mealBefore = before, mealAfter = after))
    fun replaced(date: String, before: Meal, newIds: List<Long>) = pack(Data("sostituzione", ids = newIds, date = date, mealBefore = before))
    fun drink(id: Long) = pack(Data("bevanda", ids = listOf(id)))
    fun activities(ids: List<Long>) = pack(Data("allenamento", ids = ids))
    fun feeling(key: String, before: WorkoutFeedback, after: WorkoutFeedback) =
        pack(Data("sensazioni", key = key, rpeBefore = before.rpe, kindBefore = before.kind, noteBefore = before.note))
    fun newSessions(runs: List<PlannedRun>) = pack(Data("sedute_nuove", runIds = runs.map { it.id }))
    fun session(before: PlannedRun, after: PlannedRun) = pack(Data("seduta", runBefore = before, runAfter = after))
    fun mealPlan(before: List<Triple<String, String, List<PlanFood>>>) =
        pack(Data("piano", plan = before.map { PlanSlot(it.first, it.second, it.third) }))

    /** Torna indietro. Ritorna null se è andata, altrimenti il motivo da mostrare. */
    suspend fun run(context: Context, data: String): String? {
        val d = runCatching { json.decodeFromString(Data.serializer(), data) }.getOrNull() ?: return "Non riesco ad annullare questa azione."
        when (d.type) {
            "pasti" -> {
                d.ids.forEach { UnicumRepository.deleteMeal(context, it) }
                UnicumAppState.reloadFromDatabase(context)
                HealthConnectWriter.deleteMeals(context, d.ids)
            }
            "pasto" -> {
                val before = d.mealBefore ?: return "Non riesco ad annullare questa azione."
                val now = UnicumRepository.mealEntities(context, listOf(before.id)).firstOrNull() ?: return "Quel pasto non c'è più."
                val after = d.mealAfter
                if (after != null && (now.grams.toInt() != after.quantityGrams || now.mealType != after.mealType)) return CHANGED
                UnicumRepository.updateMeal(context, d.date, before)
                UnicumAppState.reloadFromDatabase(context)
                HealthConnectWriter.upsertMeals(context, UnicumRepository.mealEntities(context, listOf(before.id)))
            }
            "sostituzione" -> {
                val before = d.mealBefore ?: return "Non riesco ad annullare questa azione."
                if (UnicumRepository.mealEntities(context, d.ids).isEmpty()) return CHANGED
                d.ids.forEach { UnicumRepository.deleteMeal(context, it) }
                val restored = UnicumRepository.insertMeals(context, d.date, listOf(before.copy(id = 0)))
                UnicumAppState.reloadFromDatabase(context)
                HealthConnectWriter.deleteMeals(context, d.ids)
                HealthConnectWriter.upsertMeals(context, UnicumRepository.mealEntities(context, restored))
            }
            "bevanda" -> {
                d.ids.forEach { DrinkData.delete(context, it) }
                UnicumAppState.reloadFromDatabase(context)
            }
            "allenamento" -> {
                d.ids.forEach { UnicumRepository.deleteActivity(context, it) }
                UnicumAppState.reloadFromDatabase(context)
            }
            "sensazioni" -> {
                val now = UnicumRepository.loadWorkoutFeedback(context)[d.key] ?: WorkoutFeedback()
                UnicumRepository.saveWorkoutFeedback(context, d.key, now.copy(rpe = d.rpeBefore, kind = d.kindBefore, note = d.noteBefore))
                UnicumAppState.reloadFromDatabase(context)
            }
            "sedute_nuove" -> {
                LocalPlan.init(context)
                d.runIds.forEach { LocalPlan.delete(it) }
            }
            "seduta" -> {
                LocalPlan.init(context)
                val before = d.runBefore ?: return "Non riesco ad annullare questa azione."
                val now = LocalPlan.runs.firstOrNull { it.id == before.id } ?: return "Quella seduta non c'è più."
                if (now != d.runAfter) return CHANGED
                LocalPlan.upsert(before)
            }
            "piano" -> {
                MealPlan.init(context)
                d.plan.forEach { MealPlan.setMeal(it.date, it.type, it.foods) }
            }
            else -> return "Non riesco ad annullare questa azione."
        }
        return null
    }

    private const val CHANGED = "È stata cambiata di nuovo dopo: non la tocco (annulla prima l'ultima modifica)."
}
