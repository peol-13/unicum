package io.github.peol13.unicum.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class DrinkInsightsTest {
    private val zone = ZoneOffset.UTC
    private val start = LocalDate.of(2026, 10, 1)
    private val h = 3_600_000L

    private fun at(day: LocalDate, hour: Double) = day.atStartOfDay(zone).toInstant().toEpochMilli() + (hour * h).toLong()

    /** Una notte che inizia alle 23 di [day] e finisce il giorno dopo. */
    private fun night(day: LocalDate, minutes: Int, deepRem: Int = 0) = SleepNight(
        day.plusDays(1).toString(), at(day, 23.0), at(day, 23.0) + minutes * 60_000L, minutes, deepRem / 2, deepRem / 2, 200, 20, "x"
    )

    private fun input(
        days: List<LocalDate>,
        doses: List<CaffeineDose> = emptyList(),
        nights: List<SleepNight> = emptyList(),
        hrv: Map<LocalDate, Double> = emptyMap(),
        runs: List<RunSample> = emptyList(),
        water: Map<LocalDate, Int> = emptyMap()
    ) = DrinkInsights.Input(
        trackedDays = days.toSet(), doses = doses, waterMl = water, waterGoalMl = days.associateWith { 2000 },
        nights = nights, hrv = hrv, runs = runs, zone = zone
    )

    @Test
    fun `caffeina della sera e notti piu corte`() {
        val days = (0L until 10).map { start.plusDays(it) }
        // Nei giorni pari un caffè doppio alle 21 (a letto oltre la soglia), nei dispari uno alle 8
        val doses = days.mapIndexed { i, d -> CaffeineDose(at(d, if (i % 2 == 0) 21.0 else 8.0), 130.0) }
        val nights = days.mapIndexed { i, d -> night(d, if (i % 2 == 0) 400 else 450, if (i % 2 == 0) 100 else 130) }
        val hrv = days.mapIndexed { i, d -> d.plusDays(1) to if (i % 2 == 0) 40.0 else 50.0 }.toMap()
        val sleep = DrinkInsights.compute(input(days, doses, nights, hrv))[0]
        assertTrue(sleep.ready)
        assertEquals(5, sleep.casesWith)
        assertEquals(5, sleep.casesWithout)
        assertTrue(sleep.text, sleep.text.contains("50 minuti in meno di sonno"))
        assertTrue(sleep.text, sleep.text.contains("30 minuti in meno di sonno profondo e REM"))
        assertTrue(sleep.text, sleep.text.contains("HRV più bassa del 20%"))
    }

    @Test
    fun `senza abbastanza notti dice quante ne mancano`() {
        val days = (0L until 3).map { start.plusDays(it) }
        val nights = days.map { night(it, 420) }
        val sleep = DrinkInsights.compute(input(days, nights = nights))[0]
        assertFalse(sleep.ready)
        assertTrue(sleep.text, sleep.text.contains("ora 0 con più di 50 mg a letto e 3 con meno"))
    }

    @Test
    fun `i giorni senza bevande registrate non contano`() {
        val days = (0L until 10).map { start.plusDays(it) }
        val nights = days.map { night(it, 420) }
        val sleep = DrinkInsights.compute(input(emptyList(), nights = nights))[0]
        assertFalse(sleep.ready)
        assertEquals(0, sleep.casesWith + sleep.casesWithout)
    }

    @Test
    fun `caffeina prima della corsa`() {
        val days = (0L until 8).map { start.plusDays(it) }
        // Corse alle 18; nei giorni pari un caffè alle 17 (in corpo alla partenza), nei dispari niente
        val doses = days.filterIndexed { i, _ -> i % 2 == 0 }.map { CaffeineDose(at(it, 17.0), 100.0) }
        val runs = days.mapIndexed { i, d -> RunSample(at(d, 18.0), if (i % 2 == 0) 1.05 else 1.0, if (i % 2 == 0) 5 else 6) }
        val run = DrinkInsights.compute(input(days, doses, runs = runs))[1]
        assertTrue(run.ready)
        assertTrue(run.text, run.text.contains("il 5% più veloce a parità di battito"))
        assertTrue(run.text, run.text.contains("sforzo percepito più basso di 1"))
        assertTrue(run.text, run.text.contains("60 minuti prima della partenza"))
    }

    @Test
    fun `acqua e HRV della notte dopo`() {
        val days = (0L until 10).map { start.plusDays(it) }
        val water = days.mapIndexed { i, d -> d to if (i % 2 == 0) 2200 else 1000 }.toMap()
        val hrv = days.mapIndexed { i, d -> d.plusDays(1) to if (i % 2 == 0) 55.0 else 50.0 }.toMap()
        val w = DrinkInsights.compute(input(days, hrv = hrv, water = water))[2]
        assertTrue(w.ready)
        assertTrue(w.text, w.text.contains("HRV più alta del 10%"))
    }
}
