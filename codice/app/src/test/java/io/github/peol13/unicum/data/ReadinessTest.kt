package io.github.peol13.unicum.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.math.roundToInt

class ReadinessTest {

    @After
    fun reset() {
        HrvData.reliableFrom = null
    }

    private fun d(s: String) = LocalDate.parse(s)

    private fun night(date: String, minutes: Int, deep: Int, rem: Int, end: Long = 0) =
        SleepNight(date, end - minutes * 60_000L, end, minutes, deep, rem, minutes - deep - rem, 10, "test")

    private val hour = 3_600_000L
    private val wake = 1_000 * hour
    private val easyRun = TrainingLoad.Effort(5, 5.0, 120.0, 30, true)
    private fun session(endMillis: Long) = RecoveryEstimate.Session("s$endMillis", "Corsa", d("2026-11-24"), endMillis, easyRun)

    /** Prontezza al risveglio di 80 sul 24/11, con la notte finita a [wake]. */
    private fun morning(): Readiness.Result {
        val hrv = (10..23).associate { d("2026-11-$it") to 36.0 } + (d("2026-11-24") to 36.0)
        return Readiness.compute(d("2026-11-24"), hrv, mapOf(d("2026-11-24") to night("2026-11-24", 480, 120, 120, wake)))!!
    }

    /** I valori veri di Ultrahuman (18/11-2/12/2026) e quelli dati dalla formula: errore massimo 11, medio entro 5. */
    @Test
    fun matchesTheRingWithin11Points() {
        // (scarto HRV % dalla media delle 3 notti prima, profondo + REM, Ultrahuman)
        val days = listOf(
            listOf(-4.0, 211.0, 62.0),
            listOf(-8.8, 251.0, 70.0),
            listOf(-16.2, 182.0, 67.0),
            listOf(-3.8, 230.0, 77.0),
            listOf(-9.8, 163.0, 62.0),
            listOf(-11.0, 217.0, 62.0),
            listOf(-6.1, 280.0, 76.0),
            listOf(25.6, 235.0, 87.0),
            listOf(25.6, 224.0, 86.0),
            listOf(-16.7, 197.0, 61.0),
            listOf(25.6, 223.0, 85.0),
            listOf(-7.6, 214.0, 82.0),
            listOf(-18.1, 218.0, 70.0),
            listOf(6.8, 218.0, 87.0),
            listOf(-1.8, 218.0, 68.0)
        )
        var total = 0
        for (x in days) {
            val s = Readiness.score(x[0], x[1].toInt())
            assertTrue("$x -> $s", kotlin.math.abs(s - x[2]) <= 11)
            total += kotlin.math.abs(s - x[2].toInt())
        }
        assertTrue("errore medio ${total / days.size.toDouble()}", total <= 5 * days.size)
    }

    /** 25/11/2026: tre notti basse, poi una che risale; il giorno prima una corsa. Ultrahuman 87%. */
    @Test
    fun nightThatBouncesBackAfterLowNights() {
        val hrv = listOf(34.3, 33.9, 32.0, 38.8, 44.2, 37.6, 42.0, 39.6, 36.2, 32.9, 34.9, 31.3, 29.4, 29.9, 37.9)
            .mapIndexed { i, v -> d("2026-11-11").plusDays(i.toLong()) to v }.toMap()
        val r = Readiness.compute(d("2026-11-25"), hrv, mapOf(d("2026-11-25") to night("2026-11-25", 445, 115, 120)))!!
        assertEquals(25, r.hrvVsRecentPct)
        assertEquals(7, r.hrvDeltaPct)
        assertTrue("${r.score}", r.score in 85..89)
    }

    /** 29/11/2026: HRV in calo dopo una notte molto alta, ma nella media. Ultrahuman 82%, con la sola notte prima 56%. */
    @Test
    fun dropAfterAVeryHighNightIsNotARestDay() {
        val hrv = listOf(44.2, 37.6, 42.0, 39.6, 36.2, 32.9, 34.9, 31.3, 29.4, 29.9, 37.9, 40.7, 30.1, 45.5, 35.8)
            .mapIndexed { i, v -> d("2026-11-15").plusDays(i.toLong()) to v }.toMap()
        val r = Readiness.compute(d("2026-11-29"), hrv, mapOf(d("2026-11-29") to night("2026-11-29", 420, 100, 114)))!!
        assertEquals(-8, r.hrvVsRecentPct)
        assertTrue("${r.score}", r.score >= 70)
    }

    @Test
    fun scoreStaysBetween0And100() {
        assertTrue(Readiness.score(80.0, 400) <= 100)
        assertEquals(42, Readiness.score(-80.0, 0))
    }

    @Test
    fun levels() {
        assertEquals("Riposo", Readiness.levelLabel(29))
        assertEquals("Leggero", Readiness.levelLabel(30))
        assertEquals("Moderato", Readiness.levelLabel(69))
        assertEquals("Pronto", Readiness.levelLabel(76))
        assertEquals("Ottimale", Readiness.levelLabel(90))
    }

    @Test
    fun computeComparesWithTheLastNights() {
        val hrv = (10..23).associate { d("2026-11-$it") to 36.0 } + (d("2026-11-24") to 30.0)
        val r = Readiness.compute(d("2026-11-24"), hrv, mapOf(d("2026-11-24") to night("2026-11-24", 468, 120, 160)))!!
        assertEquals(-17, r.hrvDeltaPct)
        assertEquals(-17, r.hrvVsRecentPct)
        assertEquals(280, r.restorativeMinutes)
        assertEquals(Readiness.score(-16.67, 280), r.score)
    }

    @Test
    fun withoutTheLastNightsUsesTheAverage() {
        // Notte prima (23/11) bassa: conta con le altre due (36, 36, 25: media 32,3), non la media dei 14 giorni
        val hrv = (10..22).associate { d("2026-11-$it") to 36.0 } + (d("2026-11-23") to 25.0) + (d("2026-11-24") to 30.0)
        val nights = mapOf(d("2026-11-24") to night("2026-11-24", 468, 120, 160))
        assertEquals(-7, Readiness.compute(d("2026-11-24"), hrv, nights)!!.hrvVsRecentPct)
        // Mancano le ultime 3 notti: si confronta con la media
        val gap = (5..20).associate { d("2026-11-${"%02d".format(it)}") to 36.0 } + (d("2026-11-24") to 30.0)
        assertEquals(-17, Readiness.compute(d("2026-11-24"), gap, nights)!!.hrvVsRecentPct)
    }

    @Test
    fun noValueWithoutEnoughNights() {
        val hrv = mapOf(d("2026-11-22") to 35.0, d("2026-11-23") to 35.0, d("2026-11-24") to 30.0)
        val nights = mapOf(d("2026-11-24") to night("2026-11-24", 468, 120, 160))
        assertNull(Readiness.compute(d("2026-11-24"), hrv, nights))
        // Notti prima del salto di scala dell'HRV: non contano
        val more = hrv + (d("2026-11-21") to 35.0)
        HrvData.reliableFrom = d("2026-11-22")
        assertNull(Readiness.compute(d("2026-11-24"), more, nights))
    }

    @Test
    fun latestFallsBackToLastNight() {
        val hrv = (10..23).associate { d("2026-11-$it") to 36.0 }
        val nights = mapOf(d("2026-11-23") to night("2026-11-23", 400, 100, 100))
        assertEquals(d("2026-11-23"), Readiness.latest(d("2026-11-24"), hrv, nights)?.date)
    }

    @Test
    fun workoutAfterWakingLowersItThenItComesBack() {
        val m = morning()
        val hours = RecoveryEstimate.modelHours(easyRun) // ~29 h
        val run = listOf(session(wake + 3 * hour))
        // Prima dell'allenamento resta il valore del risveglio
        assertEquals(m.morningScore, Readiness.duringDay(m, run, 1.0, wake + 2 * hour).score)
        // Subito dopo: 0,65 punti per ora di recupero
        val after = Readiness.duringDay(m, run, 1.0, wake + 3 * hour)
        assertEquals((0.65 * hours).roundToInt(), after.workoutPoints)
        assertEquals(1, after.workoutsToday)
        assertEquals(m.morningScore - after.workoutPoints, after.score)
        // 10 ore dopo è risalita
        val later = Readiness.duringDay(m, run, 1.0, wake + 13 * hour)
        assertEquals((0.65 * (hours - 10)).roundToInt(), later.workoutPoints)
        assertTrue(later.score > after.score)
        // Il fattore personale allunga o accorcia il recupero
        assertTrue(Readiness.duringDay(m, run, 1.3, wake + 3 * hour).workoutPoints > after.workoutPoints)
    }

    @Test
    fun workoutsBeforeWakingAlreadyCountInTheNight() {
        val m = morning()
        val r = Readiness.duringDay(m, listOf(session(wake - 12 * hour)), 1.0, wake + 2 * hour)
        assertEquals(0, r.workoutPoints)
        assertEquals(m.morningScore, r.score)
    }

    @Test
    fun longDayLowersItALittle() {
        val m = morning()
        assertEquals(0, Readiness.duringDay(m, emptyList(), 1.0, wake + 16 * hour).awakePoints)
        assertEquals(4, Readiness.duringDay(m, emptyList(), 1.0, wake + 18 * hour).awakePoints)
        assertEquals(20, Readiness.duringDay(m, emptyList(), 1.0, wake + 40 * hour).awakePoints)
        // Tanti allenamenti: al massimo 45 punti
        val many = (1..5).map { session(wake + it * hour) }
        assertEquals(45, Readiness.duringDay(m, many, 1.0, wake + 6 * hour).workoutPoints)
    }

    @Test
    fun yesterdaysNightStaysAsItWasInTheMorning() {
        val hrv = (10..23).associate { d("2026-11-$it") to 36.0 }
        val nights = mapOf(d("2026-11-23") to night("2026-11-23", 400, 100, 100, wake))
        val r = Readiness.latest(d("2026-11-24"), hrv, nights, listOf(session(wake + hour)), 1.0, wake + 30 * hour)!!
        assertEquals(d("2026-11-23"), r.date)
        assertEquals(r.morningScore, r.score)
    }
}
