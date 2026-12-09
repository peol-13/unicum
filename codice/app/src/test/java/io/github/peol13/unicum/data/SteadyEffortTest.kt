package io.github.peol13.unicum.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SteadyEffortTest {

    /** Una corsa costruita secondo per secondo: [speedAt] in m/s, [hrAt] in bpm, [altAt] in m (null = senza GPS). */
    private fun run(
        seconds: Int,
        speedAt: (Int) -> Double,
        hrAt: (Int) -> Double,
        altAt: ((Int) -> Double)? = null
    ): WorkoutDetail {
        val speed = (0..seconds step 2).map { WorkoutSample(it, speedAt(it).toFloat()) }
        val hr = (0..seconds step 2).map { WorkoutSample(it, hrAt(it).toFloat()) }
        var meters = 0.0
        val route = if (altAt == null) emptyList() else (0..seconds step 2).map { t ->
            if (t > 0) meters += speedAt(t) * 2
            // Verso nord: 1° di latitudine ≈ 111.195 m
            RoutePoint(t, 45.0 + meters / 111_195.0, 9.0, altAt(t).toFloat())
        }
        return WorkoutDetail(
            externalId = "r", source = "x", date = "2026-12-01", type = "Corsa", exerciseType = 56,
            startMillis = 0, endMillis = seconds * 1000L, movingSeconds = seconds,
            hr = hr, speed = speed, route = route
        )
    }

    private val easy = 1000.0 / 474  // 7:54 al km

    @Test
    fun steadyRunKeepsAllButTheFirstMinutes() {
        val p = SteadyEffort.steady(run(30 * 60, { easy }, { 155.0 }))!!
        assertEquals(155, p.hr)
        assertEquals(474.0, p.paceSec!!.toDouble(), 2.0)
        // Fuori i primi 3 minuti
        assertTrue(p.seconds in (26 * 60)..(27 * 60 + 10))
    }

    @Test
    fun walkingAndStridesWithTheMinutesAfterAreLeftOut() {
        val d = run(
            40 * 60,
            speedAt = { t ->
                when {
                    t < 120 -> 1.2                       // 2 minuti di cammino
                    t in 1500 until 1520 -> 4.0          // allungo di 20 secondi
                    t in 1800 until 1820 -> 4.0          // secondo allungo
                    else -> easy
                }
            },
            // Battito alto per qualche minuto dopo gli allunghi, poi torna giù
            hrAt = { t -> if (t in 1500 until 1700 || t in 1800 until 2000) 172.0 else 155.0 }
        )
        val p = SteadyEffort.steady(d)!!
        assertEquals(155, p.hr)
        assertEquals(474.0, p.paceSec!!.toDouble(), 3.0)
        // Il tratto tra i due allunghi (1670–1800 s, poco più di 2 minuti) è sotto i 5 minuti: non conta
        assertTrue(p.seconds < (40 * 60 - 120 - 180 - 2 * 170 - 130))
    }

    @Test
    fun structuredFastPiecesAndRecoveriesAreLeftOut() {
        // Soglia dai 10 ai 16 minuti, a ritmo poco più veloce (gli scatti non lo vedrebbero), poi recupero
        val d = run(40 * 60, { t -> if (t in 600 until 960) easy * 1.15 else easy }, { t -> if (t in 600 until 1200) 168.0 else 155.0 })
        val segments = listOf(
            WorkoutAnalysis.IntervalSegment(WorkoutAnalysis.IntervalKind.WARM_UP, null, 0, 600, 1266.0, 474, 155, 160),
            WorkoutAnalysis.IntervalSegment(WorkoutAnalysis.IntervalKind.WORK, 1, 600, 960, 870.0, 414, 168, 172),
            WorkoutAnalysis.IntervalSegment(WorkoutAnalysis.IntervalKind.REST, 1, 960, 1080, 250.0, 480, 165, 170),
            WorkoutAnalysis.IntervalSegment(WorkoutAnalysis.IntervalKind.COOL_DOWN, null, 1080, 2400, 2785.0, 474, 155, 160)
        )
        assertEquals(155, SteadyEffort.steady(d, segments)!!.hr)
        // Senza la struttura la soglia (+15%) resterebbe dentro e alzerebbe il battito
        assertTrue(SteadyEffort.steady(d)!!.hr!! > 155)
    }

    @Test
    fun uphillBecomesFasterFlatPace() {
        val flat = SteadyEffort.steady(run(30 * 60, { easy }, { 155.0 }, altAt = { 120.0 }))!!
        // Salita costante del 3%: allo stesso ritmo vero il passo in piano è più veloce
        val hill = SteadyEffort.steady(run(30 * 60, { easy }, { 155.0 }, altAt = { t -> 120.0 + easy * t * 0.03 }))!!
        assertEquals(474.0, flat.paceSec!!.toDouble(), 3.0)
        assertTrue("${hill.paceSec}", hill.paceSec!! < flat.paceSec!! - 30)
        assertEquals(1.0, SteadyEffort.gradeCost(0.0), 1e-9)
        assertTrue(SteadyEffort.gradeCost(-0.03) < 1.0)
    }

    @Test
    fun gpsAltitudeNoiseOnFlatGroundIsIgnored() {
        // Come nei giardini: l'altitudine del GPS oscilla di qualche metro senza salite vere
        val noisy = SteadyEffort.steady(run(30 * 60, { easy }, { 155.0 }, altAt = { t -> 110.0 + 4 * Math.sin(t / 120.0) }))!!
        assertEquals(474.0, noisy.paceSec!!.toDouble(), 2.0)
    }

    @Test
    fun correctedRunLooksOnlyAtTheRealRun() {
        // Come il 15/9: 15' di riscaldamento lento, 17' di corsa vera a 6:17, 24' di defaticamento lento
        val d = run(56 * 60, { t -> if (t in 900 until 1920) 1000.0 / 377 else 1000.0 / 530 }, { t -> if (t in 900 until 1920) 160.0 else 125.0 })
        // Senza il tratto della correzione la corsa vera sembra uno scatto e resta il resto
        assertEquals(125, SteadyEffort.steady(d)!!.hr)
        val real = SteadyEffort.steady(d, range = 900 to 1920)!!
        assertEquals(160, real.hr)
        assertEquals(377.0, real.paceSec!!.toDouble(), 3.0)
    }

    @Test
    fun tooShortOrWithoutSeriesGivesNothing() {
        assertNull(SteadyEffort.steady(run(11 * 60, { easy }, { 155.0 })))
        assertNull(SteadyEffort.steady(run(30 * 60, { easy }, { 155.0 }).copy(hr = emptyList())))
    }
}
