package io.github.peol13.unicum.data

import android.content.Context
import java.time.LocalDate

/** Media di un valore nei giorni di una fase. */
data class PhaseValue(val phase: CyclePhase, val mean: Double, val days: Int)

/** Una misura nelle varie fasi, con la media di tutti i giorni considerati. */
data class PhaseMetric(val values: List<PhaseValue>, val overall: Double) {
    fun of(phase: CyclePhase): PhaseValue? = values.firstOrNull { it.phase == phase }
}

/** Le misure di salute divise per fase, per la card "Ciclo e corpo". */
data class CycleBody(
    val phases: List<CyclePhase>,
    val hrv: PhaseMetric?,
    val sleepMinutes: PhaseMetric?,
    /** °C: assoluta se la fonte la dà, altrimenti scarto dalla base della fonte (in entrambi i casi si mostra lo scarto). */
    val temperature: PhaseMetric?,
    val readiness: PhaseMetric?,
    val trainingMinutes: PhaseMetric?,
    /** Temperatura notturna del ciclo attuale e del precedente: giorno del ciclo → °C. */
    val tempCurrent: Map<Int, Double>,
    val tempPrevious: Map<Int, Double>,
    /** Cicli completi su cui sono fatte le medie. */
    val cycles: Int
) {
    val isEmpty: Boolean get() = listOfNotNull(hrv, sleepMinutes, temperature, readiness, trainingMinutes).isEmpty()
}

/**
 * Incroci tra il ciclo e i dati di salute (logica pura in [byPhase], con test): per ogni fase la media dei giorni
 * passati, confrontata con la media di tutti. Contano solo i giorni con la fase stimata da cicli segnati (non le
 * previsioni) e una fase compare con almeno [MIN_DAYS] giorni di dati.
 */
object CycleInsights {
    const val MIN_DAYS = 3
    /** Quanto indietro si guarda. */
    const val MAX_DAYS = 365

    val NATURAL = listOf(CyclePhase.MENSTRUAL, CyclePhase.FOLLICULAR, CyclePhase.FERTILE, CyclePhase.LUTEAL)
    val PILL = listOf(CyclePhase.PILL_ACTIVE, CyclePhase.PILL_BREAK)

    fun byPhase(phases: Map<LocalDate, CyclePhase>, values: Map<LocalDate, Double>, order: List<CyclePhase>, minDays: Int = MIN_DAYS): PhaseMetric? {
        val joined = values.mapNotNull { (d, v) -> phases[d]?.takeIf { it in order }?.let { it to v } }
        val out = order.mapNotNull { ph ->
            val vs = joined.filter { it.first == ph }.map { it.second }
            if (vs.size >= minDays) PhaseValue(ph, vs.average(), vs.size) else null
        }
        // Serve almeno un confronto: due fasi con abbastanza dati
        if (out.size < 2) return null
        return PhaseMetric(out, joined.map { it.second }.average())
    }

    /** Fase di ogni giorno passato da [from] a [today], solo quelli stimati dai cicli segnati. */
    fun phases(data: CycleData, today: LocalDate, from: LocalDate): Map<LocalDate, CyclePhase> {
        val periods = CycleEngine.periods(data, today)
        val stats = CycleEngine.stats(data, periods)
        val out = HashMap<LocalDate, CyclePhase>()
        var d = from
        while (!d.isAfter(today)) {
            val info = CycleEngine.day(d, data, periods, stats, today)
            if (info.phase != CyclePhase.UNKNOWN && !info.predicted) out[d] = info.phase
            d = d.plusDays(1)
        }
        return out
    }

    /** Temperatura per giorno del ciclo che comincia in [start] (fino a [end] escluso). */
    fun byCycleDay(temps: Map<LocalDate, Double>, start: LocalDate, end: LocalDate): Map<Int, Double> =
        temps.filterKeys { !it.isBefore(start) && it.isBefore(end) }
            .mapKeys { CycleEngine.daysBetween(start, it.key) + 1 }

    suspend fun load(context: Context, data: CycleData, today: LocalDate = DateUtils.today()): CycleBody? {
        val periods = CycleEngine.periods(data, today)
        val method = data.settings.method
        val first = when (method) {
            Contraception.NONE, Contraception.OTHER -> periods.firstOrNull()?.start
            else -> data.settings.pillStart?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: periods.firstOrNull()?.start
        } ?: return null
        if (method == Contraception.OTHER) return null
        val from = maxOf(first, today.minusDays(MAX_DAYS.toLong()))
        val phases = phases(data, today, from)
        if (phases.isEmpty()) return null
        val order = if (method == Contraception.NONE) NATURAL else PILL
        val days = CycleEngine.daysBetween(from, today) + 1

        val health = UnicumRepository.loadHealth(context, days + 15, today.toString())
        fun series(type: String): Map<LocalDate, Double> =
            health.metrics[type].orEmpty().mapNotNull { (k, v) -> runCatching { LocalDate.parse(k) }.getOrNull()?.let { it to v } }.toMap()
        val hrvAll = series(MetricType.HRV_NIGHT)
        val hrv = hrvAll.filterKeys { HrvData.reliable(it) }
        // Temperatura: assoluta se c'è, altrimenti lo scarto dalla base della fonte
        val tempAbs = series(MetricType.NIGHT_TEMP)
        val temp = if (tempAbs.size >= series(MetricType.NIGHT_TEMP_DELTA).size) tempAbs else series(MetricType.NIGHT_TEMP_DELTA)
        val nights = health.sleep.associateBy { LocalDate.parse(it.date) }
        val sleep = nights.mapValues { it.value.durationMinutes.toDouble() }
        val readiness = phases.keys.mapNotNull { d -> Readiness.compute(d, hrvAll, nights)?.let { d to it.score.toDouble() } }.toMap()
        val training = UnicumRepository.trainingMinutesByDay(context, from.toString(), today.toString())
        // Allenamento: anche i giorni senza (0 minuti), altrimenti la media direbbe solo quanto durano
        val trainingAll = phases.keys.associateWith { (training[it.toString()] ?: 0).toDouble() }

        val starts = periods.map { it.start }
        val lastStart = starts.lastOrNull()
        val prevStart = starts.getOrNull(starts.size - 2)
        return CycleBody(
            phases = order,
            hrv = byPhase(phases, hrv, order),
            sleepMinutes = byPhase(phases, sleep, order),
            temperature = byPhase(phases, temp, order),
            readiness = byPhase(phases, readiness, order),
            trainingMinutes = if (training.isEmpty()) null else byPhase(phases, trainingAll, order),
            tempCurrent = if (method == Contraception.NONE && lastStart != null) byCycleDay(temp, lastStart, today.plusDays(1)) else emptyMap(),
            tempPrevious = if (method == Contraception.NONE && lastStart != null && prevStart != null) byCycleDay(temp, prevStart, lastStart) else emptyMap(),
            cycles = (starts.count { !it.isBefore(from) } - 1).coerceAtLeast(0)
        )
    }
}
