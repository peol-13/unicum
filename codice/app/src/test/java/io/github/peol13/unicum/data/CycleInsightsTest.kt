package io.github.peol13.unicum.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CycleInsightsTest {
    private fun d(s: String) = LocalDate.parse(s)

    @Test
    fun mediePerFaseSoloConAbbastanzaGiorni() {
        val today = d("2026-11-29")
        val data = CycleData(periods = listOf(CyclePeriod("2026-11-01", "2026-11-05"), CyclePeriod("2026-11-29", null)))
        val phases = CycleInsights.phases(data, today, d("2026-11-01"))
        assertEquals(CyclePhase.MENSTRUAL, phases[d("2026-11-02")])
        assertEquals(CyclePhase.LUTEAL, phases[d("2026-11-20")])
        // HRV più bassa nella fase luteale
        val hrv = phases.mapValues { (_, ph) -> if (ph == CyclePhase.LUTEAL) 40.0 else 50.0 }
        val m = CycleInsights.byPhase(phases, hrv, CycleInsights.NATURAL)!!
        assertEquals(40.0, m.of(CyclePhase.LUTEAL)!!.mean, 0.0)
        assertEquals(50.0, m.of(CyclePhase.FOLLICULAR)!!.mean, 0.0)
        assertTrue(m.overall in 40.0..50.0)

        // Due soli giorni di dati nella fase follicolare: quella fase non compare
        val few = mapOf(d("2026-11-06") to 50.0, d("2026-11-07") to 51.0, d("2026-11-20") to 40.0,
            d("2026-11-21") to 41.0, d("2026-11-22") to 42.0, d("2026-11-02") to 45.0, d("2026-11-03") to 44.0, d("2026-11-04") to 46.0)
        val m2 = CycleInsights.byPhase(phases, few, CycleInsights.NATURAL)!!
        assertNull(m2.of(CyclePhase.FOLLICULAR))
        assertEquals(2, m2.values.size)
    }

    @Test
    fun senzaConfrontoNienteRisultato() {
        val phases = mapOf(d("2026-11-01") to CyclePhase.MENSTRUAL, d("2026-11-02") to CyclePhase.MENSTRUAL, d("2026-11-03") to CyclePhase.MENSTRUAL)
        assertNull(CycleInsights.byPhase(phases, phases.mapValues { 1.0 }, CycleInsights.NATURAL))
    }

    @Test
    fun temperaturaPerGiornoDelCiclo() {
        val temps = mapOf(d("2026-11-01") to 36.1, d("2026-11-15") to 36.4, d("2026-11-30") to 36.0)
        assertEquals(mapOf(1 to 36.1, 15 to 36.4), CycleInsights.byCycleDay(temps, d("2026-11-01"), d("2026-11-29")))
    }
}
