package io.github.peol13.unicum.data

import io.github.peol13.unicum.data.BodyMeasurement.Problem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BodyMeasurementTest {
    private fun check(w: String, mass: String = "", pct: String = "", imperial: Boolean = false) =
        BodyMeasurement.check(w, mass, pct, imperial)

    @Test
    fun `il peso basta, con la virgola o il punto`() {
        val c = check("72,5")
        assertTrue(c.ok)
        assertEquals(72.5, c.weightKg!!, 1e-9)
        assertNull(c.fatPct)
        assertEquals(72.5, check("72.5").weightKg!!, 1e-9)
    }

    @Test
    fun `senza peso non si salva, anche con il grasso`() {
        assertEquals(Problem.NO_WEIGHT, check("", pct = "18").problem)
        assertEquals(Problem.NO_WEIGHT, check("", mass = "13").problem)
        assertFalse(check("").ok)
    }

    @Test
    fun `peso fuori misura`() {
        assertEquals(Problem.WEIGHT_RANGE, check("7,25").problem)
        assertEquals(Problem.WEIGHT_RANGE, check("725").problem)
    }

    @Test
    fun `la massa grassa diventa una percentuale`() {
        val c = check("80", mass = "16")
        assertTrue(c.ok)
        assertEquals(20.0, c.fatPct!!, 1e-9)
    }

    @Test
    fun `la percentuale scritta vince se torna con la massa grassa`() {
        val c = check("80", mass = "16", pct = "20,5")
        assertTrue(c.ok)
        assertEquals(20.5, c.fatPct!!, 1e-9)
        assertEquals(Problem.MISMATCH, check("80", mass = "16", pct = "25").problem)
    }

    @Test
    fun `grasso fuori misura`() {
        assertEquals(Problem.PCT_RANGE, check("80", pct = "90").problem)
        assertEquals(Problem.PCT_RANGE, check("80", pct = "0").problem)
        assertEquals(Problem.MASS_RANGE, check("80", mass = "79").problem)
    }

    @Test
    fun `in libbre si salva in kg`() {
        val c = check("176,4", mass = "35,3", imperial = true)
        assertTrue(c.ok)
        assertEquals(80.0, c.weightKg!!, 0.05)
        assertEquals(20.0, c.fatPct!!, 0.1)
    }

    @Test
    fun `nei campi solo cifre e un separatore`() {
        assertEquals("72,5", BodyMeasurement.cleanInput("72,5"))
        assertEquals("72.55", BodyMeasurement.cleanInput("72.555"))
        assertEquals("725", BodyMeasurement.cleanInput("7a2-5"))
        assertEquals("72,53", BodyMeasurement.cleanInput("72,5,3"))
        assertEquals("18,5", BodyMeasurement.cleanInput("18,55", 1))
        assertEquals("5", BodyMeasurement.cleanInput(",5"))
    }

    @Test
    fun `la misura scritta a mano vince sulle altre fonti`() {
        assertTrue(SourceInfo.isUnicum("io.github.peol13.unicum"))
        val rows = listOf("com.sec.android.app.shealth", "io.github.peol13.unicum", "com.ultrahuman.android")
        assertEquals("io.github.peol13.unicum", SourceInfo.preferred(rows) { it })
    }
}
