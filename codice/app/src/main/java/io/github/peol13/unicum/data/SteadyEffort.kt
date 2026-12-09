package io.github.peol13.unicum.data

import kotlin.math.roundToInt

/**
 * I tratti di corsa **stabile** di un'uscita facile, per la stima dei 5 km (logica pura, con test; richiesta
 * dell'utente, 9/12/2026). Il battito dice qualcosa sulla forma solo dove corri a ritmo costante da un po':
 * - fuori il **cammino e le soste** (più lento di 11:00/km) e i **primi 3 minuti di corsa** (il battito sta salendo);
 * - fuori i **pezzi veloci** della struttura (allunghi, soglia, ripetute: [WorkoutAnalysis.IntervalKind.WORK]) e i
 *   **recuperi**, più gli **scatti** non scritti (oltre il 25% più veloci del ritmo tipico della corsa): nei tratti
 *   brevi il battito non fa in tempo a salire, e per i **150 secondi dopo** resta alto anche a ritmo lento;
 * - restano i tratti continui di **almeno 5 minuti**; ne servono almeno 10 in tutto;
 * - in una corsa **corretta a mano** si guarda solo il tratto della correzione (l'orologio aveva registrato anche
 *   riscaldamento o cammino: senza, la corsa vera sembrerebbe uno scatto rispetto al resto);
 * - salite e discese diventano **passo equivalente in piano** (costo energetico della corsa in pendenza di Minetti,
 *   pendenza su 2 minuti, limitata a ±10%, sotto il 2% conta piano perché è rumore del GPS) quando la registrazione ha l'altitudine (percorso di Health Sync); senza, il passo è
 *   quello vero.
 */
object SteadyEffort {
    private const val STEP_S = 5
    private const val SPEED_HALF_WINDOW_S = 15
    const val MIN_STRETCH_S = 5 * 60
    const val MIN_TOTAL_S = 10 * 60
    private const val WARM_UP_S = 3 * 60
    const val AFTER_FAST_S = 150
    /** Sotto questa velocità (11:00/km) è cammino o sosta. */
    private const val WALK_MS = 1000.0 / (11 * 60)
    private const val SURGE = 1.25
    private const val MAX_GRADE = 0.10
    private const val GRADE_HALF_WINDOW_S = 60
    /** Pendenze più piccole sono rumore dell'altitudine GPS (nei giardini piatti oscilla di ~8 m): si conta piano. */
    private const val FLAT_GRADE = 0.02
    private const val HR_MAX_GAP_S = 15

    /** Costo della corsa in pendenza [grade] (0,05 = 5%) rispetto al piano (Minetti et al., 2002). */
    fun gradeCost(grade: Double): Double {
        val i = grade.coerceIn(-MAX_GRADE, MAX_GRADE)
        val c = 155.4 * Math.pow(i, 5.0) - 30.4 * Math.pow(i, 4.0) - 43.3 * Math.pow(i, 3.0) + 46.3 * i * i + 19.5 * i + 3.6
        return c / 3.6
    }

    /** Valore interpolato di una serie (t, v) ordinata per tempo. */
    private fun interp(line: List<Pair<Int, Double>>, t: Double): Double {
        if (t <= line.first().first) return line.first().second
        if (t >= line.last().first) return line.last().second
        var lo = 0
        var hi = line.lastIndex
        while (hi - lo > 1) { val m = (lo + hi) / 2; if (line[m].first <= t) lo = m else hi = m }
        val (t0, v0) = line[lo]
        val (t1, v1) = line[hi]
        return if (t1 == t0) v1 else v0 + (t - t0) / (t1 - t0) * (v1 - v0)
    }

    /** Il campione di battito più vicino a [t] (entro 15 s), null se non c'è. */
    private fun hrAt(hr: List<WorkoutSample>, t: Int): Float? {
        var lo = 0
        var hi = hr.size
        while (lo < hi) { val m = (lo + hi) / 2; if (hr[m].t < t) lo = m + 1 else hi = m }
        val near = listOfNotNull(hr.getOrNull(lo - 1), hr.getOrNull(lo)).minByOrNull { kotlin.math.abs(it.t - t) }
        return near?.takeIf { kotlin.math.abs(it.t - t) <= HR_MAX_GAP_S }?.v
    }

    /**
     * FC media e passo in piano dei tratti stabili di [d] (dettaglio completo, con le serie). [segments] = la corsa
     * divisa secondo la struttura ([WorkoutAnalysis.intervals]), vuota se non ne ha. Null se i tratti stabili non
     * arrivano a [MIN_TOTAL_S] o mancano le serie.
     */
    fun steady(
        d: WorkoutDetail,
        segments: List<WorkoutAnalysis.IntervalSegment> = emptyList(),
        /** Solo questo tratto (secondi dall'inizio): la corsa vera di una corsa corretta a mano ([WorkoutAnalysis.findSegment]). */
        range: Pair<Int, Int>? = null
    ): RunProgress.EasyPart? {
        val line = WorkoutAnalysis.distanceTimeline(d)
        val hr = d.hr.sortedBy { it.t }
        if (line.size < 2 || hr.isEmpty()) return null
        val start = maxOf(line.first().first, range?.first ?: Int.MIN_VALUE)
        val end = minOf(line.last().first, range?.second ?: Int.MAX_VALUE)
        val times = (start until end step STEP_S).toList()
        if (times.size < 2) return null

        fun dist(t: Double) = interp(line, t)
        val speed = times.map { t ->
            val a = (t - SPEED_HALF_WINDOW_S).coerceAtLeast(start).toDouble()
            val b = (t + SPEED_HALF_WINDOW_S).coerceAtMost(end).toDouble()
            if (b > a) (dist(b) - dist(a)) / (b - a) else 0.0
        }
        val running = speed.map { it >= WALK_MS }
        val typical = speed.filterIndexed { i, _ -> running[i] }.sorted().let { if (it.isEmpty()) return null else it[it.size / 2] }

        // Pezzi veloci: quelli della struttura (con i recuperi) e gli scatti non scritti
        val fastRanges = segments.filter {
            it.kind == WorkoutAnalysis.IntervalKind.WORK || it.kind == WorkoutAnalysis.IntervalKind.REST
        }.map { it.startS to it.endS }
        val fast = times.mapIndexed { i, t -> speed[i] > typical * SURGE || fastRanges.any { (a, b) -> t in a until b } }
        // Dopo ogni pezzo veloce il battito resta alto per un po'
        val blocked = BooleanArray(times.size)
        var until = Int.MIN_VALUE
        times.forEachIndexed { i, t ->
            if (fast[i]) until = t + AFTER_FAST_S
            blocked[i] = fast[i] || t < until
        }

        // Altitudine (solo dal percorso, se c'è) per la pendenza
        val alt = d.route.filter { it.alt != null }.map { it.t to it.alt!!.toDouble() }
        fun grade(t: Int): Double {
            if (alt.size < 2) return 0.0
            val a = (t - GRADE_HALF_WINDOW_S).toDouble()
            val b = (t + GRADE_HALF_WINDOW_S).toDouble()
            val dd = dist(b) - dist(a)
            if (dd < 40) return 0.0
            val g = ((interp(alt, b) - interp(alt, a)) / dd).coerceIn(-MAX_GRADE, MAX_GRADE)
            return if (kotlin.math.abs(g) < FLAT_GRADE) 0.0 else g
        }

        var runSeconds = 0
        val keep = BooleanArray(times.size)
        val hrs = arrayOfNulls<Float>(times.size)
        times.forEachIndexed { i, t ->
            if (running[i]) runSeconds += STEP_S
            hrs[i] = hrAt(hr, t)
            keep[i] = running[i] && runSeconds > WARM_UP_S && !blocked[i] && hrs[i] != null
        }

        // Solo i tratti continui di almeno 5 minuti
        var seconds = 0
        var flatMeters = 0.0
        var hrSum = 0.0
        var i = 0
        while (i < times.size) {
            if (!keep[i]) { i++; continue }
            var j = i
            while (j < times.size && keep[j]) j++
            if ((j - i) * STEP_S >= MIN_STRETCH_S) {
                for (k in i until j) {
                    val t = times[k].toDouble()
                    val m = dist(t + STEP_S) - dist(t)
                    flatMeters += m * gradeCost(grade(times[k]))
                    hrSum += hrs[k]!! * STEP_S
                    seconds += STEP_S
                }
            }
            i = j
        }
        if (seconds < MIN_TOTAL_S || flatMeters <= 0) return null
        return RunProgress.EasyPart(seconds, (hrSum / seconds).roundToInt(), (seconds / (flatMeters / 1000)).roundToInt())
    }
}
