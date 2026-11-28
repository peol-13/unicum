package io.github.peol13.unicum.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class FoodUsageTest {
    private val today = LocalDate.parse("2026-11-28")

    private fun rows(name: String, type: String, vararg dates: String) = dates.map { UsageRow(name, type, it) }

    @Test
    fun `prima il piu usato negli ultimi 90 giorni, poi in tutto, poi il piu recente`() {
        val usage = rows("Yogurt", "Colazione", "2026-11-20", "2026-11-21", "2026-11-22") +
            rows("Pane", "Colazione", "2026-11-27", "2026-11-26") +
            // tante volte ma un anno fa: le abitudini cambiano, conta meno
            rows("Biscotti", "Colazione", "2025-10-01", "2025-10-02", "2025-10-03", "2025-10-04") +
            rows("Mela", "Colazione", "2026-11-25", "2026-11-24")
        assertEquals(listOf("Yogurt", "Pane", "Mela", "Biscotti"), FoodUsage.ranking(usage, today))
    }

    @Test
    fun `conta solo il pasto scelto, e per gli spuntini tutti gli spuntini`() {
        val usage = rows("Pasta", "Pranzo", "2026-11-27", "2026-11-26", "2026-11-25") +
            rows("Yogurt", "Colazione", "2026-11-27") +
            rows("Barretta", "Spuntino mattina", "2026-11-27", "2026-11-26") +
            rows("Mela", "Altro", "2026-11-27")
        assertEquals(listOf("Yogurt"), FoodUsage.rankingFor(usage, "Colazione", today))
        assertEquals(listOf("Pasta"), FoodUsage.rankingFor(usage, "pranzo", today))
        assertEquals(listOf("Barretta", "Mela"), FoodUsage.rankingFor(usage, "Altro", today))
        assertEquals(listOf("Barretta", "Mela"), FoodUsage.rankingFor(usage, "Merenda", today))
    }

    private fun meal(name: String, type: String? = null) = SavedMeal(name, emptyList(), type)

    @Test
    fun `un pasto salvato appartiene al pasto in cui e stato salvato`() {
        assertTrue(meal("La mia colazione", "Colazione").isFor("Colazione"))
        assertFalse(meal("La mia colazione", "Colazione").isFor("Cena"))
        // Gli spuntini con un nome proprio valgono come "Altro"
        assertTrue(meal("Frutta secca", "Altro").isFor("Spuntino mattina"))
    }

    @Test
    fun `i pasti salvati senza tipo lo prendono dal nome o dal primo uso`() {
        assertTrue(meal("Colazione").isFor("Colazione"))
        assertTrue(meal("cena").isFor("Cena"))
        val untyped = meal("Il solito")
        assertFalse(untyped.isFor("Pranzo"))
        assertEquals("Pranzo", untyped.learnedType("Pranzo")!!.mealType)
        assertEquals("Altro", untyped.learnedType("Spuntino mattina")!!.mealType)
        // Chi ha già un tipo non lo cambia usandolo altrove
        assertNull(meal("Colazione").learnedType("Cena"))
        assertNull(meal("Pasto", "Pranzo").learnedType("Cena"))
    }

    @Test
    fun `prima i pasti salvati di questo pasto, poi gli altri`() {
        val list = listOf(meal("Pranzo veloce", "Pranzo"), meal("Colazione"), meal("Brunch", "Colazione"), meal("Il solito"))
        val (mine, others) = SavedMeal.splitFor(list, "Colazione")
        assertEquals(listOf("Colazione", "Brunch"), mine.map { it.name })
        assertEquals(listOf("Pranzo veloce", "Il solito"), others.map { it.name })
    }
}
