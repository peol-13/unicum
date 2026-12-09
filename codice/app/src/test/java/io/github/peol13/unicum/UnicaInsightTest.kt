package io.github.peol13.unicum

import io.github.peol13.unicum.data.UnicaInsight
import org.junit.Assert.assertTrue
import org.junit.Test

class UnicaInsightTest {
    private fun night(minutes: Int, bed: Int = 11 * 60, label: String = "lunedì") =
        UnicaInsight.Night(label, minutes, restorative = minutes / 3, efficiency = 90, bedMinute = bed, hrv = 60.0)

    private val usual = List(5) { night(450) }

    private fun has(text: String, vararg parts: String) = parts.forEach { assertTrue("manca «$it» in: $text", it in text) }

    @Test
    fun una_notte_corta_dice_il_giudizio_il_confronto_e_la_caffeina() {
        val text = UnicaInsight.night("Stanotte", night(340, bed = 13 * 60), usual, caffeineMg = 80)
        has(text, "Stanotte hai dormito **poco**", "meno del tuo solito (7 h 30 min)", "A letto alle 01:00", "80 mg di caffeina: può aver pesato")
    }

    @Test
    fun una_notte_normale_non_inventa_problemi() {
        val text = UnicaInsight.night("Stanotte", night(455), usual, caffeineMg = 10)
        has(text, "**bene**", "in linea con le tue ultime notti")
        assertTrue(text, "caffeina" !in text && "HRV" !in text)
    }

    @Test
    fun una_settimana_a_sbalzi_e_irregolare() {
        val text = UnicaInsight.week("Questa settimana", listOf(night(300, label = "lunedì"), night(520, label = "martedì"), night(360)), usual, 1)
        has(text, "**un po' meno del necessario**", "**irregolare**", "57 min a notte in meno", "La notte peggiore lunedì", "la migliore martedì", "Una notte è iniziata")
    }

    @Test
    fun cibo_e_acqua_si_giudicano_sull_obiettivo() {
        has(UnicaInsight.amount("Oggi", "mangiato", "kcal", 2000, listOf(800), true, emptyList()), "**40%**", "ne mancano 1200")
        has(UnicaInsight.amount("Ieri", "mangiato", "kcal", 2000, listOf(2600), false, listOf(2000, 2000, 2000)), "**molto sopra**", "più del tuo solito")
        has(UnicaInsight.caffeine("Oggi", listOf(450), emptyList(), 70), "**troppa**", "può disturbare il sonno")
        has(UnicaInsight.trend("Oggi", "l'HRV è", "ms", listOf(50), listOf(60, 62, 61)), "**sotto** il tuo solito")
    }
}
