package io.github.peol13.unicum.data

import io.github.peol13.unicum.i18n.tr

import io.github.peol13.unicum.i18n.tk

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * I conti della dashboard "Progressi corsa" (logica pura, con test): battiti per km, stima dei 5 km (e 7/10 km con Riegel),
 * scenari con FC diversa, confronto tra corse dello stesso tipo, km per settimana divisi per tipo.
 * Tipo di seduta e RPE vengono dalle Sensazioni dell'utente ([WorkoutFeedback]).
 */
object RunProgress {
    /** Distanze delle stime (selettore della card): i 5 km dalla formula, gli altri con Riegel. */
    val DISTANCES = listOf(5.0, 7.0, 10.0)

    /** Esponente di Riegel per passare dai 5 ai 7 km (con la forchetta 1,06–1,10). */
    private const val RIEGEL = 1.08
    private const val RIEGEL_LO = 1.06
    private const val RIEGEL_HI = 1.10

    /** Tipo delle ripetute (escluse dalla distanza continua); le uscite facili: [isEasyKind]. */
    private const val INTERVALS = "Intervalli"
    const val NO_KIND = "Senza tipo"

    /** Una corsa con le misure della dashboard. */
    data class Run(
        val id: String,
        val date: LocalDate,
        val kind: String,
        val km: Double?,
        val seconds: Int,
        val paceSec: Int?,
        val hr: Int?,
        val hrMax: Int?,
        val cadence: Int?,
        val rpe: Int?,
        val vo2: Double?,
        /** FC dello sforzo: nelle ripetute quella dei soli tratti veloci, altrimenti la FC media. */
        val effortHr: Int? = hr,
        /** Seduta del programma fatta senza orologio: km e minuti del programma, niente ritmo né battito. */
        val noWatch: Boolean = false,
        /** La corsa ha pezzi veloci (allunghi, soglia, ripetute) nella struttura scritta o del programma. */
        val fastPieces: Boolean = false,
        /**
         * FC e passo in piano della parte facile, quelli che contano nella stima: i tratti stabili ([SteadyEffort]);
         * senza, tutta la corsa se non ha pezzi veloci; null = niente parte facile utile.
         */
        val easyHr: Int? = hr,
        val easyPace: Int? = paceSec
    ) {
        /** Battiti per km: FC media × minuti al km. Più basso = corri spendendo meno. */
        val beatsPerKm: Int? get() = if (hr != null && paceSec != null) (hr * paceSec / 60.0).roundToInt() else null
    }

    /** Le corse in ordine di data (dalla più vecchia), con tipo e RPE dalle Sensazioni. */
    fun runs(
        workouts: List<WorkoutDetail>,
        feedback: Map<String, WorkoutFeedback>,
        /** Tratti stabili delle uscite facili ([SteadyEffort]); manca = non calcolato (niente serie). */
        easyParts: Map<String, EasyPart> = emptyMap()
    ): List<Run> =
        workouts.filter { it.type == "Corsa" }.sortedBy { it.startMillis }.map { w ->
            val f = feedback[w.externalId]
            val fast = hasFastPieces(f)
            val part = easyParts[w.externalId]?.takeIf { it.seconds >= SteadyEffort.MIN_TOTAL_S && it.hr != null && it.paceSec != null }
            Run(
                id = w.externalId,
                date = LocalDate.parse(w.date),
                kind = f?.kind ?: NO_KIND,
                km = w.distanceM?.div(1000),
                seconds = w.movingSeconds,
                paceSec = WorkoutAnalysis.averagePace(w),
                hr = w.avgHr,
                hrMax = w.maxHr,
                cadence = WorkoutAnalysis.averageCadence(w),
                rpe = f?.rpe,
                vo2 = w.vo2max,
                effortHr = f?.intervals?.workHr ?: w.avgHr,
                fastPieces = fast,
                // Tratti stabili se ci sono; senza, tutta la corsa, ma non se ha pezzi veloci (battito falsato)
                easyHr = part?.hr ?: if (fast) null else w.avgHr,
                easyPace = part?.paceSec ?: if (fast) null else WorkoutAnalysis.averagePace(w)
            )
        }

    /**
     * Le sedute di corsa fatte senza orologio ([PlanMatch.isNoWatch]) come corse con i valori del programma: contano in
     * distanze, tempo, km per settimana e numero di uscite, non in ritmo, stime e confronti (id = `plan:<seduta>`).
     */
    fun noWatchRuns(plan: List<PlannedRun>, matched: Map<String, WorkoutDetail>, feedback: Map<String, WorkoutFeedback>): List<Run> =
        plan.filter { it.family == Sport.Family.RUN && PlanMatch.isNoWatch(it, matched) && (it.km != null || it.minutes != null) }
            .mapNotNull { r ->
                val day = (r.doneOn ?: r.date)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return@mapNotNull null
                val f = feedback[WorkoutFeedback.planKey(r.id)]
                Run(
                    id = WorkoutFeedback.planKey(r.id), date = day, kind = r.kind ?: NO_KIND, km = r.km,
                    seconds = (r.minutes ?: 0) * 60, paceSec = null, hr = null, hrMax = null, cadence = null,
                    rpe = f?.rpe ?: r.rpe, vo2 = null, noWatch = true
                )
            }

    // ---------- parte facile delle uscite facili

    /** FC e passo in piano dei tratti stabili di una corsa ([SteadyEffort]), lunghi [seconds] in tutto. */
    data class EasyPart(val seconds: Int, val hr: Int?, val paceSec: Int?)

    /** true se la struttura della corsa (scritta nell'app o del programma) ha pezzi veloci. */
    fun hasFastPieces(f: WorkoutFeedback?): Boolean =
        f?.intervals?.steps()?.any { it.kind == StepKind.WORK && it.part.isSet } == true

    // ---------- stima dei 5 km

    /** Regole della stima (5/11/2026, al posto della formula della dashboard che con pochi dati dava tempi impossibili). */
    private const val MIN_EASY = 3
    private const val EASY_WINDOW = 4
    private const val EASY_MAX_RPE = 6
    private const val MIN_KM = 2.0
    /** Un'uscita facile lontana più di così dalla mediana è un dato sbagliato (es. FC persa). */
    private const val OUTLIER = 0.15
    private const val RECENT_DAYS = 90L
    /**
     * FC "di partenza" per confrontare uscite a battiti diversi (9/12/2026): il ritmo cresce con la FC sopra questo valore,
     * non con la FC intera. Con la FC intera (vecchi battiti per km) un facile più lento a FC più bassa sembrava un calo
     * di forma; l'errore che resta sulla FC a riposo vera lo assorbe la taratura sulla prova reale.
     */
    const val BASE_HR = 60
    /** Limiti della taratura sulla prova reale: oltre, i dati di quel giorno sono strani e si tiene la media. */
    private const val CALIB_MIN = 0.80
    private const val CALIB_MAX = 1.25

    /**
     * Stima dei 5 km dopo una corsa.
     * - **Dal battito**: per ogni uscita facile (solo i tratti stabili, [SteadyEffort], passo in piano), ritmo × (FC − [BASE_HR]) = "battiti sopra la base per km"
     *   (mediana delle ultime 4, scartate le anomale), diviso la FC degli sforzi duri degli ultimi 90 giorni meno la base
     *   = ritmo che terresti in gara.
     * - **Dalla prova reale**: il miglior sforzo continuo (RPE ≥ 7, almeno 2 km, non ripetute) degli ultimi
     *   90 giorni, portato a 5 km con Riegel.
     * - Con entrambe, la stima dal battito è **tarata** sulla prova reale: il giorno della prova vale quella, poi si
     *   muove di quanto cambiano le uscite facili (a parità di FC). Se il giorno della prova le facili non bastavano,
     *   media delle due; senza prova reale, solo il battito.
     */
    data class EstimatePoint(
        val date: LocalDate,
        val runId: String,
        /** Battiti per km (FC media × ritmo) delle uscite facili usate, solo da mostrare. */
        val beatsPerKm: Int,
        /** Battiti sopra [BASE_HR] per km delle uscite facili usate: è la misura della stima. */
        val baseBeatsPerKm: Int,
        val hardHr: Int,
        val hardCount: Int,
        val easyCount: Int,
        /** Stima dal battito (già tarata, se c'è la taratura). */
        val hrSeconds5k: Int,
        /** Stima dalla prova reale e la corsa da cui viene. */
        val perfSeconds5k: Int?,
        val perfRun: Run?,
        /** Prova reale ÷ stima dal battito di quel giorno; null = niente taratura. */
        val calibration: Double?,
        val seconds5k: Int
    ) {
        val pace5k: Int get() = (seconds5k / 5.0).roundToInt()
    }

    /** Uscita facile valida per la stima: tipo facile, RPE fino a 6 (o non segnato), almeno 2 km, con FC sopra la base. */
    /**
     * Uscita facile valida per la stima: tipo facile, RPE fino a 6 (o non segnato), almeno 2 km, con FC e ritmo della
     * parte facile (tratti stabili, [SteadyEffort]) e FC sopra la base.
     */
    private fun isEasy(r: Run) = isEasyKind(r.kind) && (r.rpe ?: 0) <= EASY_MAX_RPE && (r.km ?: 0.0) >= MIN_KM &&
        r.easyHr != null && r.easyPace != null && r.easyHr > BASE_HR

    /** Battiti per km della parte facile (FC × minuti al km). */
    private fun easyBeats(r: Run): Int = (r.easyHr!! * r.easyPace!! / 60.0).roundToInt()

    private fun isHard(r: Run) = (r.rpe ?: 0) >= 7

    private fun median(values: List<Int>): Double {
        val s = values.sorted()
        return if (s.size % 2 == 1) s[s.size / 2].toDouble() else (s[s.size / 2 - 1] + s[s.size / 2]) / 2.0
    }

    /** Battiti sopra la base per km: (FC − base) × minuti al km. */
    private fun baseBeats(r: Run): Int = ((r.easyHr!! - BASE_HR) * r.easyPace!! / 60.0).roundToInt()

    /** Secondi sui 5 km con questi battiti sopra la base per km a una FC media di [hr]. */
    private fun seconds5kAt(baseBpk: Int, hr: Int): Int = (baseBpk.toDouble() / (hr - BASE_HR) * 60 * 5).roundToInt()

    /** Tempo su [toKm] da una prova su [km] (formula di Riegel). */
    fun riegel(seconds: Int, km: Double, toKm: Double = 5.0, k: Double = RIEGEL): Int = (seconds * (toKm / km).pow(k)).roundToInt()

    private class HrModel(val easy: List<Run>, val bpk: Int, val baseBpk: Int, val hard: List<Run>, val hardHr: Int) {
        val seconds5k: Int get() = seconds5kAt(baseBpk, hardHr)
    }

    /** La parte dal battito con le corse [upTo], sforzi duri contati fino a [day]; null se i dati non bastano. */
    private fun hrModel(upTo: List<Run>, day: LocalDate): HrModel? {
        val allEasy = upTo.filter(::isEasy)
        val easy = if (allEasy.size >= MIN_EASY) {
            val m = median(allEasy.map(::baseBeats))
            allEasy.filter { abs(baseBeats(it) - m) / m <= OUTLIER }
        } else allEasy
        val window = easy.takeLast(EASY_WINDOW)
        if (window.size < MIN_EASY) return null
        val hard = upTo.filter { ChronoUnit.DAYS.between(it.date, day) <= RECENT_DAYS && isHard(it) && it.effortHr != null }
        if (hard.isEmpty()) return null
        val hardHr = hard.map { it.effortHr!! }.average().roundToInt()
        if (hardHr <= BASE_HR + 20) return null
        return HrModel(
            window, median(window.map(::easyBeats)).roundToInt(), median(window.map(::baseBeats)).roundToInt(),
            hard, hardHr
        )
    }

    /** La stima con le corse fino a [r] compresa (in ordine di data); null se i dati non bastano. */
    private fun estimateAfter(upTo: List<Run>, r: Run): EstimatePoint? {
        val model = hrModel(upTo, r.date) ?: return null
        val recent = upTo.filter { ChronoUnit.DAYS.between(it.date, r.date) <= RECENT_DAYS }
        val perf = recent.filter { isHard(it) && (it.km ?: 0.0) >= MIN_KM && it.kind != INTERVALS }
            .map { it to riegel(it.seconds, it.km!!) }
            .minByOrNull { it.second }
        // Taratura: la stima dal battito il giorno della prova, con le corse fino a quella
        val calibration = perf?.let { (run, t) ->
            hrModel(upTo.subList(0, upTo.indexOf(run) + 1), run.date)?.let { t.toDouble() / it.seconds5k }
        }?.takeIf { it in CALIB_MIN..CALIB_MAX }
        val fromHr = model.seconds5k
        val hrSeconds = calibration?.let { (fromHr * it).roundToInt() } ?: fromHr
        val total = when {
            calibration != null -> hrSeconds
            perf != null -> ((fromHr + perf.second) / 2.0).roundToInt()
            else -> fromHr
        }
        return EstimatePoint(
            r.date, r.id, model.bpk, model.baseBpk, model.hardHr, model.hard.size, model.easy.size,
            hrSeconds, perf?.second, perf?.first, calibration, total
        )
    }

    /** La stima dopo ogni corsa, da quando i dati bastano (almeno 3 uscite facili e uno sforzo duro). */
    fun estimateHistory(runs: List<Run>): List<EstimatePoint> =
        runs.indices.mapNotNull { i -> estimateAfter(runs.subList(0, i + 1), runs[i]) }

    /** I 5 km di [p] se in gara la FC media fosse [hr] invece di quella degli sforzi duri. */
    private fun seconds5kWithHr(p: EstimatePoint, hr: Int): Int {
        val fromHr = seconds5kAt(p.baseBeatsPerKm, hr)
        return when {
            p.calibration != null -> (fromHr * p.calibration).roundToInt()
            p.perfSeconds5k != null -> ((fromHr + p.perfSeconds5k) / 2.0).roundToInt()
            else -> fromHr
        }
    }

    /** Stima dei 5 km portata a [km] con Riegel (i 5 km restano quelli). */
    fun atDistance(seconds5k: Int, km: Double, k: Double = RIEGEL): Int =
        if (abs(km - 5.0) < 1e-6) seconds5k else riegel(seconds5k, 5.0, km, k)

    /** Distanza continua più lunga (ripetute escluse). */
    fun longestKm(runs: List<Run>): Double = runs.filter { it.kind != INTERVALS }.mapNotNull { it.km }.maxOrNull() ?: 0.0

    /** FC media necessaria per correre a [paceSec] secondo la stima [p] (con la sua taratura). */
    fun hrForPace(p: EstimatePoint, paceSec: Int): Int =
        (BASE_HR + p.baseBeatsPerKm * (p.calibration ?: 1.0) / (paceSec / 60.0)).roundToInt()

    data class Estimate(
        val km: Double,
        val seconds: Int,
        /** Forchetta di Riegel (esponente 1,06–1,10); sui 5 km uguale alla stima. */
        val low: Int,
        val high: Int,
        /** Differenza dalla stima precedente; negativo = migliorata. */
        val vsPrevious: Int?,
        val beatsPerKm: Int,
        val hardHr: Int,
        val hardCount: Int,
        val longestKm: Double
    ) {
        val pace: Int get() = (seconds / km).roundToInt()
    }

    /** Stima di oggi su [km] (dall'ultima stima dei 5 km); null se i dati non bastano. */
    fun estimate(runs: List<Run>, km: Double = 5.0): Estimate? {
        val history = estimateHistory(runs)
        val last = history.lastOrNull() ?: return null
        val prev = history.getOrNull(history.size - 2)
        val t = atDistance(last.seconds5k, km)
        return Estimate(
            km = km,
            seconds = t,
            low = atDistance(last.seconds5k, km, RIEGEL_LO),
            high = atDistance(last.seconds5k, km, RIEGEL_HI),
            vsPrevious = prev?.let { t - atDistance(it.seconds5k, km) },
            beatsPerKm = last.beatsPerKm,
            hardHr = last.hardHr,
            hardCount = last.hardCount,
            longestKm = longestKm(runs)
        )
    }

    data class Scenario(val name: String, val hr: Int, val pace: Int, val seconds: Int)

    /**
     * La stessa stima su [km] se in gara la FC media fosse 5 bpm più bassa o più alta di quella degli sforzi duri
     * (cambia la parte dal battito, con la sua taratura; senza taratura la prova reale resta).
     */
    fun scenarios(runs: List<Run>, km: Double = 5.0): List<Scenario> {
        val last = estimateHistory(runs).lastOrNull() ?: return emptyList()
        return listOf(tk("Prudente") to -5, tk("Centrale") to 0, tk("Ottimista") to 5).map { (name, d) ->
            val hr = last.hardHr + d
            val t = atDistance(seconds5kWithHr(last, hr), km)
            Scenario(name, hr, (t / km).roundToInt(), t)
        }
    }

    /** Distanza corsa davvero: ogni uscita continua di almeno il 98% di [km], riportata a [km]. */
    fun realAt(runs: List<Run>, km: Double): List<Pair<Run, Int>> =
        runs.filter { (it.km ?: 0.0) >= km * 0.98 && it.kind != INTERVALS }.map { it to (it.seconds * km / it.km!!).roundToInt() }

    // ---------- confronto tra corse dello stesso tipo

    /** Le misure del confronto; [better]: 1 = più alto è meglio, -1 = più basso è meglio, 0 = neutra. */
    enum class Metric(private val labelIt: String, val better: Int, val get: (Run) -> Double?) {
        PACE(tk("Ritmo medio"), -1, { it.paceSec?.toDouble() }),
        KM(tk("Distanza"), 1, { it.km }),
        DURATION(tk("Durata"), 1, { it.seconds.toDouble() }),
        HR(tk("FC media"), -1, { it.hr?.toDouble() }),
        HR_MAX(tk("FC max"), 0, { it.hrMax?.toDouble() }),
        BPK(tk("Battiti per km"), -1, { it.beatsPerKm?.toDouble() }),
        CADENCE(tk("Cadenza"), 1, { it.cadence?.toDouble() }),
        RPE(tk("Sforzo percepito"), -1, { it.rpe?.toDouble() }),
        VO2("VO₂ max", 1, { it.vo2 });

        val label: String get() = tr(labelIt)
    }

    /** Misure senza un "meglio" per quel tipo: in un facile il ritmo non deve scendere, nelle ripetute conta altro. */
    private fun neutral(kind: String, m: Metric): Boolean = when {
        isEasyKind(kind) -> m == Metric.PACE
        kind == INTERVALS -> m in setOf(Metric.PACE, Metric.KM, Metric.DURATION, Metric.BPK)
        else -> false
    }

    /** Tipi "di fondo": Facile, Lungo facile e qualunque tag di Notion che contiene "facile". */
    fun isEasyKind(kind: String) = kind.contains("facile", ignoreCase = true)

    /** Tipi su una distanza fissa (es. il tag "5km" di Notion, o "Test"): lì un tempo più basso è meglio. */
    fun isDistanceKind(kind: String) = kind == "Test" || Regex("""\d+([.,]\d+)?\s*km""", RegexOption.IGNORE_CASE).matches(kind.trim())

    /** Verso del "meglio" di una misura per quel tipo: 0 = neutra. */
    fun betterFor(kind: String, m: Metric): Int = when {
        neutral(kind, m) -> 0
        isDistanceKind(kind) && m == Metric.DURATION -> -1
        isDistanceKind(kind) && m == Metric.KM -> 0
        else -> m.better
    }

    data class Comparison(
        val metric: Metric,
        val a: Run?, val aValue: Double?,
        val b: Run?, val bValue: Double?,
        /** a − b */
        val delta: Double?,
        /** true = a è migliore di b; null = neutra o senza differenza. */
        val deltaGood: Boolean?,
        val mean: Double?,
        val best: Run?, val bestValue: Double?,
        val count: Int
    )

    /**
     * Confronto tra due corse dello stesso tipo, misura per misura: [a] (di solito l'ultima) contro [b]
     * (la precedente), più media e migliore del tipo. Se mancano, si prendono le ultime due con quel dato.
     */
    fun compare(sameKind: List<Run>, kind: String, a: Run? = null, b: Run? = null): List<Comparison> =
        Metric.values().map { m ->
            val withValue = sameKind.filter { m.get(it) != null }
            val ra = a?.takeIf { m.get(it) != null } ?: if (a == null) withValue.lastOrNull() else null
            val rb = b?.takeIf { m.get(it) != null } ?: if (b == null) withValue.filter { it != ra }.lastOrNull() else null
            val va = ra?.let(m.get)
            val vb = rb?.let(m.get)
            val better = betterFor(kind, m)
            val delta = if (va != null && vb != null) va - vb else null
            val best = if (better != 0) withValue.maxByOrNull { m.get(it)!! * better } else null
            Comparison(
                metric = m, a = ra, aValue = va, b = rb, bValue = vb, delta = delta,
                deltaGood = if (delta == null || better == 0 || kotlin.math.abs(delta) < 1e-9) null else delta * better > 0,
                mean = withValue.takeIf { it.isNotEmpty() }?.map { m.get(it)!! }?.average(),
                best = best, bestValue = best?.let(m.get), count = withValue.size
            )
        }

    // ---------- km per settimana divisi per tipo

    data class WeekByKind(val monday: LocalDate, val km: Map<String, Double>, val count: Int, val seconds: Int) {
        val total: Double get() = km.values.sum()
    }

    fun weeklyByKind(runs: List<Run>, weeks: Int, today: LocalDate): List<WeekByKind> {
        val current = DateUtils.weekStart(today)
        val byWeek = runs.groupBy { DateUtils.weekStart(it.date) }
        return ((weeks - 1) downTo 0).map { i ->
            val monday = current.minusWeeks(i.toLong())
            val list = byWeek[monday].orEmpty()
            WeekByKind(
                monday,
                list.groupBy { it.kind }.mapValues { (_, l) -> l.sumOf { it.km ?: 0.0 } },
                list.size, list.sumOf { it.seconds }
            )
        }
    }
}
