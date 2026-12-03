package io.github.peol13.unicum.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Una seduta del programma cambiata nell'app (richiesta dell'utente dell'1/12/2026): qualunque sia la fonte (Notion, PDF,
 * scritta a mano) il programma si modifica qui e **vince sempre l'app**. Ogni campo non null sostituisce quello della
 * fonte; i campi lasciati null seguono la fonte (anche se cambia in Notion). Notion resta in sola lettura.
 */
@Serializable
data class PlanEdit(
    /** Id della seduta (di Notion o `local-…`). */
    val id: String,
    val name: String? = null,
    val date: String? = null,
    val kind: String? = null,
    val km: Double? = null,
    val minutes: Int? = null,
    val structure: String? = null,
    /** "Completata" / "Saltata" / "Da fare" (null = quello della fonte). */
    val status: String? = null,
    /** Giorno in cui è stata fatta davvero (anticipata o spostata). */
    val doneOn: String? = null,
    /** Allenamento collegato a mano (externalId) oppure [PlanMatch.NO_WATCH] = fatta senza orologio. */
    val workoutId: String? = null
) {
    /** Cambiata nei contenuti (non solo segnata fatta o saltata): nell'elenco ha il segno "modificata nell'app". */
    val changesContent: Boolean get() = name != null || date != null || kind != null || km != null || minutes != null || structure != null

    val isEmpty: Boolean get() = !changesContent && status == null && doneOn == null && workoutId == null

    fun applyTo(r: PlannedRun): PlannedRun = r.copy(
        name = name ?: r.name,
        date = date ?: r.date,
        kind = kind ?: r.kind,
        km = km ?: r.km,
        minutes = minutes ?: r.minutes,
        structure = structure ?: r.structure,
        status = status ?: r.status,
        doneOn = doneOn,
        workoutId = workoutId
    )
}

@Serializable
data class PlanEditsData(val edits: List<PlanEdit> = emptyList())

/**
 * Le modifiche fatte nell'app sopra il programma ([TrainingPlan.runs] le applica già: il resto dell'app non le vede).
 * Preferenze `plan_edits`, incluse nel backup.
 */
object PlanEdits {
    private const val PREFS = "plan_edits"
    private lateinit var prefs: SharedPreferences
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    var data by mutableStateOf(PlanEditsData())
        private set

    @Synchronized
    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        data = load(context)
    }

    fun load(context: Context): PlanEditsData =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("data", null)
            ?.let { runCatching { json.decodeFromString(PlanEditsData.serializer(), it) }.getOrNull() }
            ?: PlanEditsData()

    private fun save(new: PlanEditsData) {
        data = PlanEditsData(new.edits.filterNot { it.isEmpty })
        if (::prefs.isInitialized) prefs.edit().putString("data", json.encodeToString(PlanEditsData.serializer(), data)).apply()
    }

    fun of(id: String): PlanEdit? = data.edits.firstOrNull { it.id == id }

    /** Il programma [runs] con le modifiche dell'app. */
    fun apply(runs: List<PlannedRun>): List<PlannedRun> {
        val byId = data.edits.associateBy { it.id }
        if (byId.isEmpty()) return runs
        return runs.map { r -> byId[r.id]?.applyTo(r) ?: r }.sortedBy { it.date ?: "9999" }
    }

    private fun update(id: String, change: (PlanEdit) -> PlanEdit) {
        val old = of(id) ?: PlanEdit(id)
        save(PlanEditsData(data.edits.filter { it.id != id } + change(old)))
    }

    /**
     * Nuovi contenuti per la seduta [original] (com'è nella fonte): si salvano solo i campi diversi dalla fonte,
     * così gli altri continuano a seguirla.
     */
    fun edit(original: PlannedRun, name: String, date: String?, kind: String?, km: Double?, minutes: Int?, structure: String?) =
        update(original.id) {
            it.copy(
                name = name.trim().takeIf { n -> n.isNotEmpty() && n != original.name },
                date = date?.takeIf { d -> d != original.date },
                kind = kind?.takeIf { k -> k != original.kind },
                km = km?.takeIf { k -> k != original.km },
                minutes = minutes?.takeIf { m -> m != original.minutes },
                structure = structure?.trim()?.takeIf { s -> s.isNotEmpty() && s != original.structure }
            )
        }

    /** Fatta il giorno [doneOn]: collegata all'allenamento [workoutId] oppure senza orologio ([PlanMatch.NO_WATCH]). */
    fun markDone(id: String, doneOn: String, workoutId: String?) =
        update(id) { it.copy(status = LocalPlan.STATUS_DONE, doneOn = doneOn, workoutId = workoutId) }

    fun markSkipped(id: String) = update(id) { it.copy(status = LocalPlan.STATUS_SKIPPED, doneOn = null, workoutId = null) }

    /** Di nuovo da fare: toglie fatta/saltata (i contenuti modificati restano). */
    fun reopen(id: String) = update(id) { it.copy(status = LocalPlan.STATUS_TODO, doneOn = null, workoutId = null) }

    /** "Torna alla versione di Notion/del PDF": via i contenuti cambiati (fatta/saltata restano). */
    fun revertContent(id: String) = update(id) { it.copy(name = null, date = null, kind = null, km = null, minutes = null, structure = null) }

    /** Dal backup: le modifiche del file sostituiscono quelle attuali. */
    fun importBackup(incoming: PlanEditsData) = save(incoming)
}

/**
 * Abbinamento seduta del programma ↔ allenamento registrato, in un posto solo (prima era doppio: per giorno nel
 * Programma e nella pagina dell'allenamento). Ordine:
 * 1. allenamento collegato a mano ([PlannedRun.workoutId]);
 * 2. giorno "fatta il" ([PlannedRun.doneOn]) e stessa famiglia di sport;
 * 3. giorno della seduta e stessa famiglia (come prima).
 * Un allenamento si abbina a una seduta sola; una seduta "senza orologio" o saltata non si abbina per giorno.
 * Logica pura (vedi `PlanEditsTest`).
 */
object PlanMatch {
    /** [PlannedRun.workoutId] di una seduta fatta senza orologio (nessun allenamento registrato). */
    const val NO_WATCH = "senza-orologio"

    private fun familyOf(w: WorkoutDetail): Sport.Family = (Sport.ofWorkout(w.type) ?: Sport.RUN).family

    /** Id della seduta → allenamento abbinato. */
    fun match(plan: List<PlannedRun>, workouts: List<WorkoutDetail>): Map<String, WorkoutDetail> {
        val out = LinkedHashMap<String, WorkoutDetail>()
        val used = HashSet<String>()
        val byId = workouts.associateBy { it.externalId }
        for (r in plan) {
            val id = r.workoutId?.takeIf { it != NO_WATCH } ?: continue
            val w = byId[id] ?: continue
            if (used.add(id)) out[r.id] = w
        }
        // Nello stesso giorno vince l'allenamento più lungo (il riscaldamento non prende il posto della seduta)
        fun pick(day: String?, family: Sport.Family): WorkoutDetail? = day?.let { d ->
            workouts.filter { it.externalId !in used && it.date == d && familyOf(it) == family }.maxByOrNull { it.movingSeconds }
        }
        fun free(r: PlannedRun) = r.id !in out && r.workoutId == null && r.status != LocalPlan.STATUS_SKIPPED
        for (r in plan) if (free(r) && r.doneOn != null) pick(r.doneOn, r.family)?.let { used += it.externalId; out[r.id] = it }
        for (r in plan) if (free(r) && r.doneOn == null) pick(r.date, r.family)?.let { used += it.externalId; out[r.id] = it }
        return out
    }

    /** Allenamento (externalId) → seduta abbinata. */
    fun byWorkout(plan: List<PlannedRun>, matched: Map<String, WorkoutDetail>): Map<String, PlannedRun> {
        val byId = plan.associateBy { it.id }
        return matched.entries.mapNotNull { (planId, w) -> byId[planId]?.let { w.externalId to it } }.toMap()
    }

    /** Fatta: abbinata a un allenamento oppure segnata fatta (in Notion, nel PDF o nell'app). */
    fun isDone(r: PlannedRun, matched: Map<String, WorkoutDetail>): Boolean = r.status == LocalPlan.STATUS_DONE || r.id in matched

    /**
     * Fatta senza un allenamento registrato (segnata così nell'app, o "Fatta" nel programma dell'app): conta nelle
     * statistiche con i valori del programma. Una "Completata" di Notion senza allenamento no: l'allenamento può
     * esserci in un altro giorno, e si conterebbe due volte.
     */
    fun isNoWatch(r: PlannedRun, matched: Map<String, WorkoutDetail>): Boolean =
        r.id !in matched && r.status == LocalPlan.STATUS_DONE && (r.workoutId == NO_WATCH || r.id.startsWith(LocalPlan.ID_PREFIX))
}
