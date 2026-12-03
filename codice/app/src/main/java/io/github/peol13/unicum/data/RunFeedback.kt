package io.github.peol13.unicum.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlin.math.abs

/**
 * Quello che si sa di un allenamento (corsa o forza) oltre ai numeri di Health Connect, da due fonti (il programma è
 * quello di [TrainingPlan]: Notion, PDF o scritto nell'app, con le modifiche fatte nell'app):
 * - **Programma**: la seduta abbinata ([PlanMatch]) dà il tipo se non è scritto nell'app e, se ha una struttura, divide
 *   la corsa in giri (se nell'app non sono state scritte le ripetute a mano, che restano più precise).
 * - Sensazioni scritte nell'app ([WorkoutFeedback]): tipo, RPE, nota, correzioni di durata/distanza, ripetute, esercizi.
 *
 * Il "Registro corse" di Notion non si legge più dalla 1.4.0 (le sue righe erano già copiate nelle sensazioni dalla
 * 1.3.0; l'ultima lettura salvata si copia una volta con [LegacyNotionLog]).
 */
object RunFeedback {

    /** Il risultato per un allenamento: [feedback] = da usare ovunque; [planned] = seduta del programma abbinata. */
    data class Effective(
        val feedback: WorkoutFeedback,
        val planned: PlannedRun?,
        /** Ripetute ricavate dal programma (null se scritte nell'app o se la seduta non ha struttura). */
        val autoPlan: IntervalPlan?
    )

    /** Le sensazioni dell'app; se il tipo manca vale quello della seduta del programma ([planned]). */
    fun merge(app: WorkoutFeedback?, planned: PlannedRun? = null): WorkoutFeedback {
        val base = app ?: WorkoutFeedback()
        return if (base.kind == null && planned?.kind != null) base.copy(kind = planned.kind) else base
    }

    /**
     * Giri della seduta del giorno: **la struttura del programma è la divisione predefinita** di ogni corsa che ne ha
     * una, di qualunque tipo (richiesta dell'utente, 1/12/2026: prima, dal 26/11, solo se il ritmo confermava i cambi).
     * I cambi si cercano nei dati veri ([LapDetection]) con la FC dei tratti veloci; quelli che il ritmo non conferma
     * restano segnati come incerti ("controllali"). Se la struttura non si riesce a collocare (niente serie di
     * velocità, registrazione troppo diversa) valgono le durate scritte nel programma dall'inizio della registrazione.
     * I parziali per km restano nella scheda "1 km". Null solo se la struttura non ha pezzi veloci.
     */
    fun autoPlan(raw: WorkoutDetail, steps: List<PlanStep>, planned: PlannedRun): IntervalPlan? {
        LapDetection.detect(raw, steps, planned.name)?.let { return WorkoutAnalysis.withWorkHr(raw, it) }
        return IntervalPlan.ofSteps(steps.filter { it.part.isSet }, planned.name)?.copy(estimated = true)
    }

    // Le ripetute dal programma richiedono le serie complete: si calcolano una volta per corsa e struttura
    private val autoCache: MutableMap<String, IntervalPlan?> = java.util.Collections.synchronizedMap(mutableMapOf())

    /**
     * Il quadro completo per gli allenamenti [runs] (riepiloghi): unisce programma e sensazioni dell'app. Le sedute si
     * abbinano con [PlanMatch] sugli stessi allenamenti. Per le sedute strutturate legge il dettaglio completo della corsa
     * (solo la prima volta).
     */
    suspend fun load(context: Context, runs: List<WorkoutDetail>, all: List<WorkoutDetail> = runs): Map<String, Effective> {
        val app = UnicumRepository.loadWorkoutFeedback(context)
        val plan = TrainingPlan.runs
        val byWorkout = PlanMatch.byWorkout(plan, PlanMatch.match(plan, all))
        return runs.associate { w ->
            val planned = byWorkout[w.externalId]
            val merged = merge(app[w.externalId], planned)
            var auto: IntervalPlan? = null
            if (merged.intervals == null && planned != null) {
                // Giri del programma, se la seduta del giorno ha una struttura (vedi autoPlan)
                val steps = PlanStructure.parse(planned.structure)
                if (steps != null) {
                    val key = "${w.externalId}|${planned.structure}"
                    auto = if (autoCache.containsKey(key)) autoCache[key] else {
                        UnicumRepository.loadWorkoutDetail(context, w.externalId)?.let { autoPlan(it, steps, planned) }
                            .also { autoCache[key] = it }
                    }
                }
            }
            w.externalId to Effective(if (auto != null) merged.copy(intervals = auto) else merged, planned, auto)
        }
    }
}

/**
 * Il vecchio "Registro corse" di Notion (tolto nella 1.4.0, scelta dell'utente dell'1/12/2026: non lo usava nessuno).
 * Dalla 1.3.0 le sue righe si copiavano nelle sensazioni dell'app a ogni lettura; qui si copia **una volta** l'ultima
 * lettura salvata nelle preferenze di Notion, poi la si cancella: così niente di quanto scritto lì va perso.
 */
object LegacyNotionLog {
    private val json = Json { ignoreUnknownKeys = true }

    /** Tipo, RPE, nota ed esercizi del registro sopra le sensazioni dell'app (come vincevano prima). */
    fun merge(app: WorkoutFeedback?, logged: LoggedRun): WorkoutFeedback {
        val base = app ?: WorkoutFeedback()
        return base.copy(
            kind = logged.kind ?: base.kind,
            rpe = logged.rpe ?: base.rpe,
            note = logged.note ?: base.note,
            exercises = logged.exercises.takeIf { it.isNotEmpty() } ?: base.exercises
        )
    }

    /**
     * Riga del registro per ogni allenamento (chiave: externalId): stesso giorno e stesso sport; se quel giorno ci
     * sono più allenamenti o più righe, si abbinano per distanza più vicina.
     */
    fun matchLog(runs: List<WorkoutDetail>, log: List<LoggedRun>): Map<String, LoggedRun> {
        val out = mutableMapOf<String, LoggedRun>()
        runs.groupBy { (Sport.ofWorkout(it.type) ?: Sport.RUN).family }.forEach { (family, list) ->
            val byDay = list.groupBy { it.date }
            log.filter { it.date != null && Sport.infer(it.kind, it.name).family == family }.groupBy { it.date!! }.forEach { (day, entries) ->
                val free = byDay[day].orEmpty().toMutableList()
                entries.sortedByDescending { it.km != null }.forEach { e ->
                    val pick = if (e.km != null) free.minByOrNull { abs((it.distanceM ?: 0.0) / 1000 - e.km) } else free.minByOrNull { it.startMillis }
                    if (pick != null) { out[pick.externalId] = e; free.remove(pick) }
                }
            }
        }
        return out
    }

    /** Le sensazioni da salvare (chiave = externalId): solo gli allenamenti abbinati e solo dove cambia qualcosa. */
    fun logToKeep(runs: List<WorkoutDetail>, log: List<LoggedRun>, app: Map<String, WorkoutFeedback>): Map<String, WorkoutFeedback> =
        matchLog(runs, log).mapNotNull { (id, logged) ->
            val base = app[id] ?: WorkoutFeedback()
            // Come la scrive e la rilegge il database: tipo con i nomi di adesso, nota vuota = nessuna nota
            val kept = merge(base, logged).let { it.copy(kind = WorkoutFeedback.normalizeKind(it.kind), note = it.note?.takeIf { n -> n.isNotBlank() }) }
            if (kept != base) id to kept else null
        }.toMap()

    /** Copia l'ultima lettura del registro salvata in [prefs] (preferenze di Notion), poi la cancella. */
    suspend fun keepOnce(context: Context, prefs: SharedPreferences) {
        val saved = prefs.getString("log", null) ?: return
        val log = runCatching { json.decodeFromString<List<LoggedRun>>(saved) }.getOrDefault(emptyList())
        if (log.isNotEmpty()) {
            val keep = withContext(Dispatchers.Default) {
                val runs = WorkoutAnalysis.dedupe(UnicumRepository.loadWorkoutSummaries(context)).filter { Sport.ofWorkout(it.type) != null }
                logToKeep(runs, log, UnicumRepository.loadWorkoutFeedback(context))
            }
            keep.forEach { (key, feedback) -> UnicumRepository.saveWorkoutFeedback(context, key, feedback) }
        }
        prefs.edit().remove("log").remove("log_database").apply()
    }
}
