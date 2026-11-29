package io.github.peol13.unicum.data

import io.github.peol13.unicum.i18n.tr
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

/** Una corsa vista dalla caffeina: quando è partita, quanto è stata efficiente e lo sforzo percepito. */
data class RunSample(
    val startMillis: Long,
    /** Metri percorsi per ogni battito: più alto = più veloce a parità di cuore. */
    val metersPerBeat: Double,
    val rpe: Int? = null
)

/** Un confronto sui dati di acqua e caffeina: cosa cambia e su quanti casi, oppure quanti ne mancano. */
data class DrinkInsight(
    val title: String,
    val text: String,
    val casesWith: Int,
    val casesWithout: Int,
    /** false = non ci sono ancora abbastanza dati: [text] dice quanti ne servono. */
    val ready: Boolean = true
)

/**
 * Incroci tra caffeina, acqua, sonno, HRV e corse. Contano solo i giorni in cui hai registrato almeno una bevanda
 * (un giorno senza niente registrato non vuol dire "zero caffeina"). Sono correlazioni, non cause: per questo
 * servono almeno [MIN_GROUP] casi per gruppo e differenze non piccole. Logica pura, con test.
 */
object DrinkInsights {
    const val MIN_GROUP = 4
    const val MIN_RUNS = 3
    /** In corsa "con caffeina" da 40 mg in corpo, "senza" sotto i 10 (in mezzo non si conta). */
    const val RUN_WITH_MG = 40.0
    const val RUN_WITHOUT_MG = 10.0

    data class Input(
        /** Giorni con almeno una bevanda registrata. */
        val trackedDays: Set<LocalDate>,
        /** Tutte le dosi di caffeina (bevande e pasti) del periodo. */
        val doses: List<CaffeineDose>,
        /** Acqua bevuta per giorno (solo i giorni registrati) e obiettivo del giorno. */
        val waterMl: Map<LocalDate, Int>,
        val waterGoalMl: Map<LocalDate, Int>,
        /** Notti per giorno del risveglio. */
        val nights: List<SleepNight>,
        /** HRV della notte per giorno del risveglio. */
        val hrv: Map<LocalDate, Double>,
        val runs: List<RunSample>,
        val zone: java.time.ZoneId = java.time.ZoneId.systemDefault()
    )

    fun compute(input: Input): List<DrinkInsight> = listOf(sleep(input), training(input), water(input))

    // ---- caffeina a letto -> sonno e HRV della notte ----

    private fun sleep(i: Input): DrinkInsight {
        val title = tr("Caffeina e sonno")
        val rows = i.nights.mapNotNull { n ->
            val wake = LocalDate.parse(n.date)
            if (wake.minusDays(1) !in i.trackedDays) return@mapNotNull null
            Triple(Caffeine.atSleep(i.doses, n.startMillis), n, i.hrv[wake])
        }
        val high = rows.filter { it.first > Caffeine.SLEEP_THRESHOLD_MG }
        val low = rows.filter { it.first <= Caffeine.SLEEP_THRESHOLD_MG }
        if (high.size < MIN_GROUP || low.size < MIN_GROUP) return notReady(
            title,
            tr(
                "Servono almeno %d notti per gruppo con le bevande registrate il giorno prima: ora %d con più di %d mg a letto e %d con meno.",
                MIN_GROUP, high.size, Caffeine.SLEEP_THRESHOLD_MG, low.size
            ),
            high.size, low.size
        )
        val parts = mutableListOf<String>()
        val sleepDiff = high.map { it.second.durationMinutes }.average() - low.map { it.second.durationMinutes }.average()
        if (abs(sleepDiff) >= 10) parts += minutes(sleepDiff, tr("di sonno"))
        val hs = high.filter { it.second.hasStages }
        val ls = low.filter { it.second.hasStages }
        if (hs.size >= MIN_GROUP && ls.size >= MIN_GROUP) {
            val d = hs.map { it.second.deepMinutes + it.second.remMinutes }.average() -
                ls.map { it.second.deepMinutes + it.second.remMinutes }.average()
            if (abs(d) >= 5) parts += minutes(d, tr("di sonno profondo e REM"))
        }
        hrvPart(high.mapNotNull { it.third }, low.mapNotNull { it.third })?.let { parts += it }
        val text = if (parts.isEmpty())
            tr("Finora andare a letto con più di %d mg di caffeina in corpo non sembra cambiare il tuo sonno.", Caffeine.SLEEP_THRESHOLD_MG)
        else tr("Nelle notti con più di %d mg di caffeina in corpo all'ora di dormire: %s.", Caffeine.SLEEP_THRESHOLD_MG, parts.joinToString(", "))
        return DrinkInsight(title, text, high.size, low.size)
    }

    // ---- caffeina in corpo alla partenza -> corsa ----

    private fun training(i: Input): DrinkInsight {
        val title = tr("Caffeina e corsa")
        val tracked = i.runs.filter { day(it.startMillis, i) in i.trackedDays }
            .map { it to Caffeine.level(i.doses, it.startMillis) }
        val with = tracked.filter { it.second >= RUN_WITH_MG }
        val without = tracked.filter { it.second < RUN_WITHOUT_MG }
        if (with.size < MIN_RUNS || without.size < MIN_RUNS) return notReady(
            title,
            tr(
                "Servono almeno %d corse con caffeina in corpo e %d senza, nei giorni con le bevande registrate: ora %d e %d.",
                MIN_RUNS, MIN_RUNS, with.size, without.size
            ),
            with.size, without.size
        )
        val effPct = (with.map { it.first.metersPerBeat }.average() / without.map { it.first.metersPerBeat }.average() - 1) * 100
        val parts = mutableListOf<String>()
        if (abs(effPct) >= 2) {
            val p = abs(effPct).roundToInt()
            parts += if (effPct > 0) tr("il %d%% più veloce a parità di battito", p) else tr("il %d%% più lento a parità di battito", p)
        }
        val rw = with.mapNotNull { it.first.rpe }
        val rwo = without.mapNotNull { it.first.rpe }
        if (rw.size >= MIN_RUNS && rwo.size >= MIN_RUNS) {
            val d = rw.average() - rwo.average()
            if (abs(d) >= 0.5) parts += if (d < 0) tr("sforzo percepito più basso di %s", one(-d)) else tr("sforzo percepito più alto di %s", one(d))
        }
        val avgMg = with.map { it.second }.average().roundToInt()
        val gap = with.mapNotNull { (run, _) -> minutesSinceLastDose(i.doses, run.startMillis) }.takeIf { it.isNotEmpty() }?.average()?.roundToInt()
        val base = if (parts.isEmpty())
            tr("Con caffeina in corpo (in media %d mg) le tue corse finora sono simili a quelle senza.", avgMg)
        else tr("Con caffeina in corpo (in media %d mg) hai corso %s.", avgMg, parts.joinToString(", "))
        val timing = bestTiming(with.map { it.first }, i.doses)
        val extra = listOfNotNull(
            gap?.let { tr("L'ultima caffeina era in media %d minuti prima della partenza.", it) },
            timing?.let { tr("Il risultato migliore quando la prendevi %s prima.", it) }
        )
        return DrinkInsight(title, (listOf(base) + extra).joinToString(" "), with.size, without.size)
    }

    private val TIMING = listOf(0 to 30, 30 to 60, 60 to 120, 120 to 24 * 60)

    /** La fascia di tempo dall'ultima dose con le corse più efficienti (almeno 2 corse in almeno 2 fasce). */
    private fun bestTiming(runs: List<RunSample>, doses: List<CaffeineDose>): String? {
        val byBucket = runs.mapNotNull { r ->
            val m = minutesSinceLastDose(doses, r.startMillis) ?: return@mapNotNull null
            TIMING.indexOfFirst { m >= it.first && m < it.second }.takeIf { it >= 0 }?.let { it to r.metersPerBeat }
        }.groupBy({ it.first }, { it.second }).filterValues { it.size >= 2 }
        if (byBucket.size < 2) return null
        val best = byBucket.maxBy { it.value.average() }.key
        return when (best) {
            0 -> tr("meno di 30 minuti")
            1 -> tr("30-60 minuti")
            2 -> tr("1-2 ore")
            else -> tr("più di 2 ore")
        }
    }

    private fun minutesSinceLastDose(doses: List<CaffeineDose>, at: Long): Int? =
        doses.filter { it.atMillis <= at && at - it.atMillis <= 12 * 3_600_000L }.maxOfOrNull { it.atMillis }
            ?.let { ((at - it) / 60_000L).toInt() }

    // ---- acqua -> HRV e sonno della notte dopo ----

    private fun water(i: Input): DrinkInsight {
        val title = tr("Acqua e recupero")
        val days = i.waterMl.keys.filter { it in i.trackedDays }
        fun goal(d: LocalDate) = i.waterGoalMl[d] ?: 2000
        val enough = days.filter { (i.waterMl[it] ?: 0) >= goal(it) }
        val little = days.filter { (i.waterMl[it] ?: 0) < goal(it) * 0.8 }
        val nightsByWake = i.nights.associateBy { LocalDate.parse(it.date) }
        val hrvE = enough.mapNotNull { i.hrv[it.plusDays(1)] }
        val hrvL = little.mapNotNull { i.hrv[it.plusDays(1)] }
        val sleepE = enough.mapNotNull { nightsByWake[it.plusDays(1)]?.durationMinutes }
        val sleepL = little.mapNotNull { nightsByWake[it.plusDays(1)]?.durationMinutes }
        val nWith = maxOf(hrvE.size, sleepE.size)
        val nWithout = maxOf(hrvL.size, sleepL.size)
        if (nWith < MIN_GROUP || nWithout < MIN_GROUP) return notReady(
            title,
            tr(
                "Servono almeno %d giorni in cui raggiungi l'obiettivo dell'acqua e %d in cui resti sotto, con la notte dopo registrata: ora %d e %d.",
                MIN_GROUP, MIN_GROUP, nWith, nWithout
            ),
            nWith, nWithout
        )
        val parts = mutableListOf<String>()
        hrvPart(hrvE, hrvL)?.let { parts += it }
        if (sleepE.size >= MIN_GROUP && sleepL.size >= MIN_GROUP) {
            val d = sleepE.average() - sleepL.average()
            if (abs(d) >= 10) parts += minutes(d, tr("di sonno"))
        }
        val text = if (parts.isEmpty()) tr("Finora bere di più o di meno non sembra cambiare la notte dopo.")
        else tr("Nella notte dopo i giorni in cui hai bevuto almeno l'obiettivo: %s.", parts.joinToString(", "))
        return DrinkInsight(title, text, nWith, nWithout)
    }

    // ---- pezzi di testo ----

    private fun hrvPart(with: List<Double>, without: List<Double>): String? {
        if (with.size < MIN_GROUP || without.size < MIN_GROUP) return null
        val pct = (with.average() - without.average()) / without.average() * 100
        if (abs(pct) < 3) return null
        val p = abs(pct).roundToInt()
        return if (pct > 0) tr("HRV più alta del %d%%", p) else tr("HRV più bassa del %d%%", p)
    }

    private fun minutes(diff: Double, what: String): String {
        val m = abs(diff).roundToInt()
        return if (diff > 0) tr("%d minuti in più %s", m, what) else tr("%d minuti in meno %s", m, what)
    }

    private fun one(v: Double): String = io.github.peol13.unicum.i18n.lfmt("%.1f", v)

    private fun day(millis: Long, i: Input): LocalDate = java.time.Instant.ofEpochMilli(millis).atZone(i.zone).toLocalDate()

    private fun notReady(title: String, text: String, a: Int, b: Int) = DrinkInsight(title, text, a, b, ready = false)
}
