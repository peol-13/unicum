package io.github.peol13.unicum

import io.github.peol13.unicum.data.UnicaLocal
import io.github.peol13.unicum.data.UnicaLogic
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class UnicaLocalTest {
    private val today = LocalDate.parse("2026-12-07")
    private fun parse(t: String) = UnicaLocal.parse(t, today)
    private fun meal(t: String) = (parse(t) as UnicaLocal.Meal).meal
    private fun drinks(t: String) = (parse(t) as UnicaLocal.Drinks).drinks
    private fun item(name: String, g: Int) = UnicaLogic.MealItem(name, g.toDouble())

    @Test
    fun i_pasti_con_i_grammi_si_capiscono() {
        assertEquals(UnicaLogic.ParsedMeal("Merenda", "", "16:30", listOf(item("mandorle", 30))), meal("30 g di mandorle a merenda"))
        assertEquals(listOf(item("pasta", 80), item("mela", 150)), meal("A pranzo ho mangiato 80g di pasta e 150 grammi di mela.").voci)
        assertEquals("2026-12-06", meal("ieri a cena 100 g di petto di pollo, pane 50 g").data)
        assertEquals("", meal("200 g di yogurt greco").tipo)
    }

    @Test
    fun le_bevande_si_capiscono() {
        assertEquals(listOf(UnicaLocal.Drink("Espresso", 1)), drinks("un caffè"))
        assertEquals(listOf(UnicaLocal.Drink("Bicchiere d'acqua", 2)), drinks("ho bevuto due bicchieri d'acqua"))
        assertEquals(listOf(UnicaLocal.Drink("Cappuccino", 1, time = "08:00")), drinks("a colazione un cappuccino"))
        assertEquals(500, drinks("500 ml di acqua").single().ml)
        assertEquals(2, drinks("un caffè e una borraccia").size)
    }

    @Test
    fun le_domande_tipiche_si_capiscono() {
        assertEquals(UnicaLocal.Question(UnicaLocal.About.SLEEP, UnicaLocal.Period.WEEK), parse("quanto ho dormito questa settimana?"))
        assertEquals(UnicaLocal.Question(UnicaLocal.About.KCAL, UnicaLocal.Period.TODAY), parse("Quante calorie ho mangiato oggi?"))
        assertEquals(UnicaLocal.Question(UnicaLocal.About.WATER, UnicaLocal.Period.YESTERDAY), parse("quanta acqua ho bevuto ieri"))
    }

    @Test
    fun le_domande_scritte_corte_e_le_correzioni() {
        val kcal = UnicaLocal.Question(UnicaLocal.About.KCAL, UnicaLocal.Period.TODAY)
        listOf("calorie mangiate oggi ", "calorie di oggi", "quante calorie oggi?", "quanto ho mangiato oggi").forEach { assertEquals(it, kcal, parse(it)) }
        assertEquals(UnicaLocal.Question(UnicaLocal.About.SLEEP, UnicaLocal.Period.WEEK), parse("ore di sonno questa settimana"))
        assertEquals(UnicaLocal.Replace("cotoletta", "croccole findus"), parse("non è cotoletta ma croccole  findus"))
        assertEquals(UnicaLocal.Replace("cotolette", "croccole"), parse("metti le croccole al posto delle cotolette"))
        assertEquals(UnicaLocal.Replace("riso", "pasta"), parse("sostituisci il riso con la pasta"))
        assertEquals(null, parse("si al posto della cotolette"))
        assertEquals(null, parse("ho bevuto acqua oggi"))
    }

    @Test
    fun le_nuove_richieste_si_capiscono() {
        val sleepToday = UnicaLocal.Question(UnicaLocal.About.SLEEP, UnicaLocal.Period.TODAY)
        listOf("come ho dormito sta notte?", "come ho dormito stanotte", "com'è andato il sonno?").forEach { assertEquals(it, sleepToday, parse(it)) }
        assertEquals(UnicaLocal.Question(UnicaLocal.About.SLEEP, UnicaLocal.Period.WEEK), parse("Come ho dormito questa settimana?"))
        assertEquals(UnicaLocal.Question(UnicaLocal.About.HRV, UnicaLocal.Period.TODAY), parse("com'è l'hrv oggi?"))
        assertEquals(UnicaLocal.Eaten(UnicaLocal.Period.YESTERDAY), parse("cosa ho mangiato ieri?"))
        assertEquals(UnicaLocal.Plan(today.plusDays(1)), parse("che allenamento ho domani?"))
        // today è lunedì
        assertEquals(UnicaLocal.Session(today, null, true), parse("segna saltata la corsa di oggi"))
        assertEquals(UnicaLocal.Session(today, today.plusDays(4), false), parse("sposta l'allenamento di oggi a venerdì"))
        assertEquals(UnicaLocal.Grams("mandorle", 20), parse("le mandorle erano 20 g"))
        val banana = parse("a merenda ho mangiato due banane") as UnicaLocal.Meal
        assertEquals(mapOf(0 to 2), banana.units)
        assertEquals("banane", banana.meal.voci.single().alimento)
    }

    @Test
    fun nel_dubbio_si_passa_al_modello() {
        listOf(
            "una banana", "200g e una banana media", "come mai ho dormito male?", "sposta la corsa a quando vuoi", "togli 30 g di mandorle", "30 g di mandorle erano troppe, mettine 20",
            "a pranzo ho mangiato 80 g di pasta e bevuto un caffè", "domani a pranzo 80 g di pasta", "mezzo panino 50 g",
            "a pranzo 80 g di riso e a cena 100 g di pollo", "quanto ho dormito rispetto al mese scorso?", "quante calorie ho mangiato a pranzo?",
            "posso mangiare 30 g di mandorle?", "ciao"
        ).forEach { assertEquals(it, null, parse(it)) }
    }
}
