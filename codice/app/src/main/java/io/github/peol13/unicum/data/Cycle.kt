package io.github.peol13.unicum.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.peol13.unicum.i18n.tk
import io.github.peol13.unicum.i18n.tr
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Quanto è abbondante il flusso di un giorno di mestruazioni (facoltativo). */
enum class Flow(private val labelIt: String) {
    SPOTTING(tk("Spotting")),
    LIGHT(tk("Leggero")),
    MEDIUM(tk("Medio")),
    HEAVY(tk("Abbondante"));

    val label: String get() = tr(labelIt)
}

/** Contraccezione: cambia che cosa si può prevedere (con gli ormoni non c'è un'ovulazione da stimare). */
enum class Contraception(private val labelIt: String, private val detailIt: String) {
    NONE(tk("Nessuna"), tk("Previsioni del ciclo, della finestra fertile e dell'ovulazione")),
    PILL(tk("Pillola con pausa"), tk("Il sanguinamento è previsto nei giorni di pausa")),
    PILL_CONTINUOUS(tk("Pillola senza pausa"), tk("Nessun ciclo previsto finché non fai una pausa")),
    OTHER(tk("Altro metodo ormonale"), tk("Spirale ormonale, anello, cerotto o impianto: solo i giorni che segni"));

    val label: String get() = tr(labelIt)
    val detail: String get() = tr(detailIt)
    val hormonal: Boolean get() = this != NONE
}

/** Un ciclo segnato dall'utente: primo giorno di mestruazioni e ultimo (null = non ancora detto). Date ISO. */
@Serializable
data class CyclePeriod(val start: String, val end: String? = null)

@Serializable
data class CycleSettings(
    /** null = come da profilo (acceso per chi ha scelto "Donna"). */
    val enabled: Boolean? = null,
    /** Durate tipiche dette dall'utente: valgono finché non ci sono abbastanza cicli segnati. */
    val cycleDays: Int = 28,
    val periodDays: Int = 5,
    val contraception: String = "NONE",
    /** Pillola: primo giorno di una confezione (di solito l'attuale). */
    val pillStart: String? = null,
    val pillActive: Int = 21,
    val pillPause: Int = 7,
    /** Pillola senza pausa: il giorno in cui si pensa di fare la pausa (null = nessuna in vista). */
    val pauseFrom: String? = null
) {
    val method: Contraception get() = Contraception.entries.firstOrNull { it.name == contraception } ?: Contraception.NONE
}

@Serializable
data class CycleData(
    val settings: CycleSettings = CycleSettings(),
    val periods: List<CyclePeriod> = emptyList(),
    /** Intensità dei giorni di mestruazioni: data ISO → [Flow.name]. */
    val flow: Map<String, String> = emptyMap()
) {
    val isEmpty: Boolean get() = periods.isEmpty() && flow.isEmpty() && settings == CycleSettings()
}

/** Fase del ciclo di un giorno. Con la pillola le fasi sono quelle della confezione. */
enum class CyclePhase(private val labelIt: String, private val tipIt: String) {
    MENSTRUAL(tk("Mestruazioni"), tk("Nei primi giorni l'energia può essere più bassa: allenati come ti senti.")),
    FOLLICULAR(tk("Fase follicolare"), tk("Gli estrogeni salgono: per molte è la fase con più energia.")),
    FERTILE(tk("Finestra fertile"), tk("Intorno all'ovulazione. Nei giorni dopo la temperatura notturna sale un po'.")),
    LUTEAL(tk("Fase luteale"), tk("Temperatura un po' più alta e HRV a volte più bassa: in questa fase è normale.")),
    PILL_ACTIVE(tk("Pillola attiva"), tk("Con la pillola non c'è un'ovulazione da stimare.")),
    PILL_BREAK(tk("Pausa della pillola"), tk("Nei giorni di pausa arriva di solito il sanguinamento.")),
    UNKNOWN(tk("Fase non stimata"), tk("Segna i giorni delle mestruazioni per vedere la fase."));

    val label: String get() = tr(labelIt)
    val tip: String get() = tr(tipIt)
}

/** Un ciclo con le date già decise: [end] è l'ultimo giorno di mestruazioni da mostrare. */
data class Period(
    val start: LocalDate,
    val end: LocalDate,
    /** In corso: l'utente non ha ancora detto quando è finito e non è passata la durata tipica. */
    val ongoing: Boolean,
    /** Fine non detta dall'utente: è quella tipica. */
    val endEstimated: Boolean,
    /** Ultimo giorno previsto (uguale a [end] se non è in corso). */
    val expectedEnd: LocalDate = end
) {
    val length: Int get() = CycleEngine.daysBetween(start, end) + 1
    operator fun contains(d: LocalDate) = !d.isBefore(start) && !d.isAfter(end)
}

data class CycleStats(
    /** Durata del ciclo usata per le previsioni (media degli ultimi cicli, oppure quella detta dall'utente). */
    val cycleLength: Int,
    val periodLength: Int,
    /** Durate degli ultimi cicli completi, dal più vecchio. */
    val lengths: List<Int>,
    /** Differenza tra il ciclo più lungo e il più corto (null con meno di due cicli). */
    val variation: Int?,
    /** Le durate vengono dai cicli segnati (almeno uno completo), non da quelle tipiche. */
    val fromHistory: Boolean
) {
    /** Regolare se i cicli variano al massimo di 7 giorni (null = troppo pochi per dirlo). */
    val regular: Boolean? get() = variation?.let { it <= CycleEngine.REGULAR_MAX_VARIATION }
}

/** Un giorno visto dal ciclo. */
data class CycleDay(
    val date: LocalDate,
    val phase: CyclePhase,
    /** Giorno del ciclo (1 = primo di mestruazioni) o della confezione di pillola; null se non si sa. */
    val cycleDay: Int?,
    val cycleLength: Int?,
    val isPeriod: Boolean,
    val isOvulation: Boolean,
    /** Giorno futuro: è una previsione. */
    val predicted: Boolean
)

/** Il riepilogo di oggi per la Home e la pagina del ciclo. */
data class CycleForecast(
    val today: CycleDay,
    val periods: List<Period>,
    val stats: CycleStats,
    /** Il ciclo in corso oggi (mestruazioni), se c'è. */
    val currentPeriod: Period?,
    /** Inizio del prossimo ciclo o sanguinamento previsto (null = nessuna previsione). */
    val nextStart: LocalDate?,
    val nextEnd: LocalDate?,
    /** Giorni che mancano al prossimo inizio (0 = previsto oggi). */
    val daysToNext: Int?,
    /** Giorni di ritardo rispetto alla previsione (0 = nessun ritardo). */
    val lateDays: Int,
    val ovulation: LocalDate?,
    val fertileStart: LocalDate?,
    val fertileEnd: LocalDate?
) {
    val hasData: Boolean get() = periods.isNotEmpty()
}

/**
 * Calcoli del ciclo, senza Android (con test). Regole:
 * - la durata del ciclo è la media degli ultimi [HISTORY] cicli completi tra [MIN_CYCLE] e [MAX_CYCLE] giorni
 *   (i salti più lunghi sono cicli non segnati); senza cicli completi vale quella detta dall'utente;
 * - l'ovulazione è stimata [LUTEAL_DAYS] giorni prima del ciclo successivo (fase luteale quasi costante),
 *   la finestra fertile va da 5 giorni prima a 1 dopo;
 * - un ciclo senza fine detta dura quanto le mestruazioni tipiche: finché non è passata quella durata è "in corso";
 * - con la pillola il sanguinamento è previsto [PILL_BLEED_DELAY] giorni dopo l'inizio della pausa e dura
 *   quanto i sanguinamenti segnati dall'inizio della pillola (altrimenti [PILL_BLEED_DAYS]);
 * - i giorni passati mostrano solo ciò che è stato segnato; le previsioni valgono da domani.
 */
object CycleEngine {
    const val MIN_CYCLE = 18
    const val MAX_CYCLE = 50
    const val HISTORY = 6
    const val LUTEAL_DAYS = 14
    const val REGULAR_MAX_VARIATION = 7
    const val PILL_BLEED_DELAY = 2
    const val PILL_BLEED_DAYS = 4
    /** Due giorni segnati a questa distanza (o meno) appartengono allo stesso ciclo. */
    private const val JOIN_GAP = 2

    fun daysBetween(a: LocalDate, b: LocalDate): Int = ChronoUnit.DAYS.between(a, b).toInt()

    private fun parse(s: String?): LocalDate? = s?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    // ---- cicli ----

    /** Durata tipica delle mestruazioni: media di quelle con la fine detta (ultime [HISTORY]), altrimenti quella scelta. */
    private fun typicalPeriod(data: CycleData): Int {
        val closed = data.periods.mapNotNull { p ->
            val s = parse(p.start) ?: return@mapNotNull null
            val e = parse(p.end)?.takeIf { !it.isBefore(s) } ?: return@mapNotNull null
            daysBetween(s, e) + 1
        }.filter { it in 1..15 }.takeLast(HISTORY)
        return if (closed.isEmpty()) data.settings.periodDays.coerceIn(1, 15) else Math.round(closed.average()).toInt()
    }

    /** I cicli con le date decise, in ordine. */
    fun periods(data: CycleData, today: LocalDate): List<Period> {
        val typical = typicalPeriod(data)
        val raw = data.periods.mapNotNull { p -> parse(p.start)?.let { it to parse(p.end) } }
            .filter { !it.first.isAfter(today) }
            .sortedBy { it.first }
        return raw.mapIndexed { i, (start, endRaw) ->
            val nextStart = raw.getOrNull(i + 1)?.first
            fun capped(d: LocalDate) = if (nextStart != null && !d.isBefore(nextStart)) nextStart.minusDays(1) else d
            if (endRaw != null && !endRaw.isBefore(start)) {
                Period(start, capped(minOf(endRaw, today)), ongoing = false, endEstimated = false)
            } else {
                val auto = capped(start.plusDays(typical - 1L))
                if (!today.isAfter(auto) && nextStart == null) {
                    Period(start, today, ongoing = true, endEstimated = true, expectedEnd = auto)
                } else {
                    Period(start, maxOf(start, auto), ongoing = false, endEstimated = true)
                }
            }
        }
    }

    fun stats(data: CycleData, periods: List<Period>): CycleStats {
        val lengths = periods.zipWithNext { a, b -> daysBetween(a.start, b.start) }
            .filter { it in MIN_CYCLE..MAX_CYCLE }.takeLast(HISTORY)
        val cycle = if (lengths.isEmpty()) data.settings.cycleDays.coerceIn(MIN_CYCLE, MAX_CYCLE)
        else Math.round(lengths.average()).toInt()
        return CycleStats(
            cycleLength = cycle,
            periodLength = typicalPeriod(data),
            lengths = lengths,
            variation = if (lengths.size >= 2) lengths.max() - lengths.min() else null,
            fromHistory = lengths.isNotEmpty()
        )
    }

    /** Giorno del ciclo (1-based) dell'ovulazione in un ciclo di [length] giorni. */
    fun ovulationDay(length: Int): Int = (length - LUTEAL_DAYS).coerceAtLeast(maxOf(6, length / 2 - 2))

    private fun naturalPhase(n: Int, length: Int, isPeriod: Boolean): Pair<CyclePhase, Boolean> {
        val ov = ovulationDay(length)
        return when {
            isPeriod -> CyclePhase.MENSTRUAL
            n in (ov - 5)..(ov + 1) -> CyclePhase.FERTILE
            n < ov - 5 -> CyclePhase.FOLLICULAR
            else -> CyclePhase.LUTEAL
        } to (n == ov && !isPeriod)
    }

    /** Inizio del prossimo ciclo naturale: ultimo inizio + durata, ma mai prima di domani (ciclo in ritardo). */
    private fun nextNaturalStart(last: Period, stats: CycleStats, today: LocalDate): LocalDate =
        maxOf(last.start.plusDays(stats.cycleLength.toLong()), today.plusDays(1))

    /** Come è (o sarà) il giorno [date]. */
    fun day(date: LocalDate, data: CycleData, periods: List<Period>, stats: CycleStats, today: LocalDate): CycleDay {
        val actual = !date.isAfter(today) && periods.any { date in it }
        return when (data.settings.method) {
            Contraception.NONE -> naturalDay(date, actual, periods, stats, today)
            Contraception.PILL, Contraception.PILL_CONTINUOUS -> pillDay(date, actual, data, periods, today)
            Contraception.OTHER -> {
                val last = periods.lastOrNull { !it.start.isAfter(date) }
                CycleDay(date, if (actual) CyclePhase.MENSTRUAL else CyclePhase.UNKNOWN,
                    last?.let { daysBetween(it.start, date) + 1 }, null, actual, false, date.isAfter(today))
            }
        }
    }

    private fun naturalDay(date: LocalDate, actual: Boolean, periods: List<Period>, stats: CycleStats, today: LocalDate): CycleDay {
        val prev = periods.lastOrNull { !it.start.isAfter(date) }
            ?: return CycleDay(date, if (actual) CyclePhase.MENSTRUAL else CyclePhase.UNKNOWN, null, null, actual, false, date.isAfter(today))
        val next = periods.firstOrNull { it.start.isAfter(date) }
        if (next != null) {
            // Ciclo già chiuso: durata vera (un salto troppo lungo = cicli non segnati, oltre la durata media non si stima)
            val real = daysBetween(prev.start, next.start)
            val length = if (real <= MAX_CYCLE) real else stats.cycleLength
            val n = daysBetween(prev.start, date) + 1
            if (n > length) return CycleDay(date, if (actual) CyclePhase.MENSTRUAL else CyclePhase.UNKNOWN, null, null, actual, false, false)
            val (phase, ov) = naturalPhase(n, length, actual)
            return CycleDay(date, phase, n, length, actual, ov, false)
        }
        // Ciclo attuale (l'ultimo segnato) e previsioni
        val nextStart = nextNaturalStart(prev, stats, today)
        if (date.isBefore(nextStart)) {
            val n = daysBetween(prev.start, date) + 1
            val length = daysBetween(prev.start, nextStart)
            val future = date.isAfter(today)
            // Ciclo in corso: i giorni rimasti fino alla fine prevista sono mestruazioni previste
            val isPeriod = actual || (future && prev.ongoing && !date.isAfter(prev.expectedEnd))
            // Le fasi seguono la durata media (length è più lunga solo se il ciclo è in ritardo: resta fase luteale)
            val (phase, ov) = naturalPhase(n, stats.cycleLength, isPeriod)
            return CycleDay(date, phase, n, length, isPeriod, ov, future)
        }
        val length = stats.cycleLength
        val k = daysBetween(nextStart, date) / length
        val start = nextStart.plusDays(k.toLong() * length)
        val n = daysBetween(start, date) + 1
        val isPeriod = n <= stats.periodLength
        val (phase, ov) = naturalPhase(n, length, isPeriod)
        return CycleDay(date, phase, n, length, isPeriod, ov, true)
    }

    /** Lunghezza della confezione (attive + pausa). */
    private fun pack(s: CycleSettings) = (s.pillActive + s.pillPause).coerceAtLeast(1)

    /** Quanto dura il sanguinamento con la pillola: media di quelli segnati dall'inizio della pillola. */
    fun pillBleedDays(data: CycleData, periods: List<Period>): Int {
        val from = parse(data.settings.pillStart)
        val used = periods.filter { !it.endEstimated && !it.ongoing && (from == null || !it.start.isBefore(from)) }
            .map { it.length }.takeLast(HISTORY)
        return if (used.isEmpty()) PILL_BLEED_DAYS else Math.round(used.average()).toInt()
    }

    /** Giorni del sanguinamento previsto con la pillola, il primo che finisce da [from] in poi. */
    fun pillBleed(data: CycleData, periods: List<Period>, from: LocalDate): ClosedRange<LocalDate>? {
        val s = data.settings
        val bleed = pillBleedDays(data, periods).toLong()
        return when (s.method) {
            Contraception.PILL -> {
                val start = parse(s.pillStart) ?: return null
                if (s.pillPause <= 0) return null
                val len = pack(s)
                val idx = Math.floorDiv(daysBetween(start, from), len)
                // La pausa della confezione in corso o della precedente (il sanguinamento può finire nella nuova)
                for (k in (idx - 1)..(idx + 1)) {
                    val b = start.plusDays(k.toLong() * len + s.pillActive + PILL_BLEED_DELAY)
                    val e = b.plusDays(bleed - 1)
                    if (!e.isBefore(from)) return b..e
                }
                null
            }
            Contraception.PILL_CONTINUOUS -> {
                val pause = parse(s.pauseFrom) ?: return null
                val b = pause.plusDays(PILL_BLEED_DELAY.toLong())
                val e = b.plusDays(bleed - 1)
                if (e.isBefore(from)) null else b..e
            }
            else -> null
        }
    }

    private fun pillDay(date: LocalDate, actual: Boolean, data: CycleData, periods: List<Period>, today: LocalDate): CycleDay {
        val s = data.settings
        val future = date.isAfter(today)
        val predictedBleed = future && pillBleed(data, periods, date)?.contains(date) == true
        val isPeriod = actual || predictedBleed
        val start = parse(s.pillStart)
        return when (s.method) {
            Contraception.PILL -> {
                if (start == null) return CycleDay(date, if (actual) CyclePhase.MENSTRUAL else CyclePhase.UNKNOWN, null, null, actual, false, future)
                val len = pack(s)
                val idx = Math.floorMod(daysBetween(start, date), len)
                val phase = if (idx < s.pillActive) CyclePhase.PILL_ACTIVE else CyclePhase.PILL_BREAK
                CycleDay(date, phase, idx + 1, len, isPeriod, false, future)
            }
            else -> {
                val pause = parse(s.pauseFrom)
                val inPause = pause != null && !date.isBefore(pause) && date.isBefore(pause.plusDays(s.pillPause.coerceAtLeast(1).toLong()))
                CycleDay(date, if (inPause) CyclePhase.PILL_BREAK else CyclePhase.PILL_ACTIVE,
                    start?.takeIf { !date.isBefore(it) }?.let { daysBetween(it, date) + 1 }, null, isPeriod, false, future)
            }
        }
    }

    fun forecast(data: CycleData, today: LocalDate): CycleForecast {
        val periods = periods(data, today)
        val stats = stats(data, periods)
        val todayInfo = day(today, data, periods, stats, today)
        val current = periods.lastOrNull()?.takeIf { it.ongoing || today in it }
        var nextStart: LocalDate? = null
        var nextEnd: LocalDate? = null
        var late = 0
        var ovulation: LocalDate? = null
        when (data.settings.method) {
            Contraception.NONE -> periods.lastOrNull()?.let { last ->
                val expected = last.start.plusDays(stats.cycleLength.toLong())
                late = if (expected.isBefore(today)) daysBetween(expected, today) else 0
                nextStart = if (late > 0) null else expected
                nextEnd = nextStart?.plusDays(stats.periodLength - 1L)
                // Ovulazione di questo ciclo se non è ancora passata, altrimenti del prossimo
                val ovThis = last.start.plusDays(ovulationDay(stats.cycleLength) - 1L)
                ovulation = when {
                    !ovThis.isBefore(today.minusDays(1)) -> ovThis
                    late == 0 -> expected.plusDays(ovulationDay(stats.cycleLength) - 1L)
                    else -> null
                }
            }
            Contraception.PILL, Contraception.PILL_CONTINUOUS -> {
                // Il sanguinamento in corso conta come "adesso": la previsione è il prossimo
                val from = if (current != null) current.expectedEnd.plusDays(1) else today
                pillBleed(data, periods, from)?.let { nextStart = maxOf(it.start, today); nextEnd = it.endInclusive }
            }
            Contraception.OTHER -> {}
        }
        return CycleForecast(
            today = todayInfo,
            periods = periods,
            stats = stats,
            currentPeriod = current,
            nextStart = nextStart,
            nextEnd = nextEnd,
            daysToNext = nextStart?.let { daysBetween(today, it) },
            lateDays = late,
            ovulation = ovulation,
            fertileStart = ovulation?.minusDays(5),
            fertileEnd = ovulation?.plusDays(1)
        )
    }

    // ---- modifiche (logica pura: restituiscono i dati nuovi) ----

    /** Ricostruisce i cicli grezzi dai cicli decisi, con la fine scritta (tranne per quello in corso). */
    private fun rawOf(periods: List<Period>): List<CyclePeriod> =
        periods.map { CyclePeriod(it.start.toString(), if (it.ongoing) null else it.end.toString()) }

    /**
     * Segna [d] come giorno di mestruazioni: allunga un ciclo vicino (entro [JOIN_GAP] giorni) oppure ne comincia uno
     * nuovo, senza fine (vale la durata tipica finché non si dice "è finito"). Niente giorni futuri.
     */
    fun markDay(data: CycleData, d: LocalDate, today: LocalDate): CycleData {
        if (d.isAfter(today)) return data
        val ps = periods(data, today)
        if (ps.any { d in it }) return data
        val list = ps.toMutableList()
        val before = list.indexOfLast { it.end.isBefore(d) }.takeIf { it >= 0 && daysBetween(list[it].end, d) <= JOIN_GAP }
        val after = list.indexOfFirst { it.start.isAfter(d) }.takeIf { it >= 0 && daysBetween(d, list[it].start) <= JOIN_GAP }
        val raw = when {
            before != null && after != null -> {
                // Unisce i due cicli
                val merged = CyclePeriod(list[before].start.toString(), if (list[after].ongoing) null else list[after].end.toString())
                rawOf(list).toMutableList().apply { removeAt(after); set(before, merged) }
            }
            before != null -> rawOf(list).toMutableList().apply { set(before, CyclePeriod(list[before].start.toString(), d.toString())) }
            after != null -> rawOf(list).toMutableList().apply { set(after, get(after).copy(start = d.toString())) }
            else -> rawOf(list) + CyclePeriod(d.toString(), null)
        }
        return data.copy(periods = raw.sortedBy { it.start })
    }

    /** "È iniziato il ciclo" il giorno [d]: come [markDay]. */
    fun startPeriod(data: CycleData, d: LocalDate, today: LocalDate): CycleData = markDay(data, d, today)

    /** Il ciclo che contiene [d] finisce quel giorno. */
    fun endPeriod(data: CycleData, d: LocalDate, today: LocalDate): CycleData {
        val ps = periods(data, today)
        val i = ps.indexOfFirst { d in it || (it.ongoing && !d.isBefore(it.start) && !d.isAfter(today)) }
        if (i < 0) return data
        val raw = rawOf(ps).toMutableList().apply { set(i, CyclePeriod(ps[i].start.toString(), d.toString())) }
        return data.copy(periods = raw)
    }

    /** Toglie [d] dai giorni di mestruazioni: accorcia il ciclo dal lato giusto (o lo toglie se era di un giorno). */
    fun unmarkDay(data: CycleData, d: LocalDate, today: LocalDate): CycleData {
        val ps = periods(data, today)
        val i = ps.indexOfFirst { d in it }
        if (i < 0) return data
        val p = ps[i]
        val raw = rawOf(ps).toMutableList()
        when {
            p.start == p.end -> raw.removeAt(i)
            d == p.start -> raw[i] = CyclePeriod(d.plusDays(1).toString(), if (p.ongoing) null else p.end.toString())
            else -> raw[i] = CyclePeriod(p.start.toString(), d.minusDays(1).toString())
        }
        return data.copy(periods = raw, flow = data.flow - d.toString())
    }

    fun setFlow(data: CycleData, d: LocalDate, flow: Flow?): CycleData =
        data.copy(flow = if (flow == null) data.flow - d.toString() else data.flow + (d.toString() to flow.name))

    fun flowOf(data: CycleData, d: LocalDate): Flow? = data.flow[d.toString()]?.let { f -> Flow.entries.firstOrNull { it.name == f } }
}

/**
 * Dati del ciclo: preferenze `cycle`, incluse nel backup. Restano sul telefono (non vanno a Health Connect né altrove).
 * Visibile per chi ha scelto "Donna" nel profilo, oppure acceso a mano (nella build di debug per tutti, per provarlo).
 */
object CycleStore {
    private const val PREFS = "cycle"
    private lateinit var prefs: SharedPreferences
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    var data by mutableStateOf(CycleData())
        private set

    @Synchronized
    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        data = load(context)
    }

    fun load(context: Context): CycleData =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("data", null)
            ?.let { runCatching { json.decodeFromString(CycleData.serializer(), it) }.getOrNull() }
            ?: CycleData()

    private fun save(new: CycleData) {
        val wasEnabled = enabled
        data = new
        if (::prefs.isInitialized) prefs.edit().putString("data", json.encodeToString(CycleData.serializer(), data)).apply()
        if (enabled && !wasEnabled) UserSettings.addCycleCard()
    }

    /** La parte del ciclo si vede: scelta a mano, altrimenti per chi ha scelto "Donna". */
    val enabled: Boolean get() = data.settings.enabled ?: !UserSettings.isMale

    /** Si può accendere: per chi ha scelto "Donna" e, nella build di debug, per tutti. */
    val available: Boolean get() = !UserSettings.isMale || io.github.peol13.unicum.BuildConfig.DEBUG || data.settings.enabled == true

    val settings: CycleSettings get() = data.settings

    fun forecast(today: LocalDate = DateUtils.today()): CycleForecast = CycleEngine.forecast(data, today)

    fun setEnabled(on: Boolean) = save(data.copy(settings = data.settings.copy(enabled = on)))

    fun updateSettings(change: (CycleSettings) -> CycleSettings) = save(data.copy(settings = change(data.settings)))

    fun markDay(d: LocalDate) = save(CycleEngine.markDay(data, d, DateUtils.today()))
    fun startPeriod(d: LocalDate) = save(CycleEngine.startPeriod(data, d, DateUtils.today()))
    fun endPeriod(d: LocalDate) = save(CycleEngine.endPeriod(data, d, DateUtils.today()))
    fun unmarkDay(d: LocalDate) = save(CycleEngine.unmarkDay(data, d, DateUtils.today()))
    fun setFlow(d: LocalDate, flow: Flow?) = save(CycleEngine.setFlow(data, d, flow))

    /** Via i giorni segnati (le impostazioni restano). */
    fun clearDays() = save(data.copy(periods = emptyList(), flow = emptyMap()))

    /** Dal backup: i dati del file sostituiscono quelli attuali. */
    fun importBackup(incoming: CycleData) = save(incoming)
}
