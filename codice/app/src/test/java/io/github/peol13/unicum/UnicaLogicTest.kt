package io.github.peol13.unicum

import io.github.peol13.unicum.data.PlannedRun
import io.github.peol13.unicum.data.UnicaChat
import io.github.peol13.unicum.data.UnicaLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class UnicaLogicTest {
    private val all = listOf(
        "panoramica", "giorni", "allenamenti", "programma", "cerca_alimenti", "aggiungi_pasto", "modifica_pasto", "elimina",
        "aggiungi_bevanda", "aggiungi_allenamento", "sensazioni_allenamento", "aggiungi_sedute", "modifica_seduta", "imposta_piano_pasti"
    )

    private fun run(name: String, date: String, status: String = "Da fare") =
        PlannedRun(id = "id-$name", name = name, date = date, status = status, kind = "Facile", km = 7.0)

    @Test
    fun il_markdown_diventa_grassetto_vero() {
        val r = UnicaLogic.rich("## Domani\n* **Lungo** di 12 km\n- riposo, 2 * 3 e ** da solo")
        assertEquals("Domani\n• Lungo di 12 km\n• riposo, 2 * 3 e ** da solo", r.text)
        assertEquals(listOf("Domani", "Lungo"), r.bold.map { r.text.substring(it) })
    }

    @Test
    fun le_domande_della_prova_non_possono_modificare() {
        listOf(
            "se questa settimana mi posso allenare solo giovedì. Mi consigli di cambiare allenamento o tenermelo di giovedì e saltare quello di martedì.",
            "anche in relazione al ai prossimi allenamenti?",
            "quale è piu utile per essere al top giovedi per il test?",
            "posso spostare quello di oggi a giovedi se è meglio",
            "quale dei 2 è meglio per essere al top per i 5 km di giovedi prossimo? considera che la scelta va fatta su un allenamento che farò giovedi"
        ).forEach {
            assertTrue(it, UnicaLogic.isOnlyAdvice(it))
            assertFalse(it, "modifica_seduta" in UnicaLogic.toolNames(listOf(it), all))
        }
    }

    @Test
    fun gli_ordini_possono_modificare() {
        listOf(
            "forse è meglio solo il ritmo ggara giovedi. lascia solo quello e l'altra corsa lasciala su martedì ma segnala come saltata",
            "puoi spostare il lungo a giovedì?",
            "sposta la corsa a domani"
        ).forEach {
            assertFalse(it, UnicaLogic.isOnlyAdvice(it))
            assertTrue(it, "modifica_seduta" in UnicaLogic.toolNames(listOf(it), all))
        }
        // "sì" dopo una proposta tiene il contesto di prima
        assertTrue("modifica_seduta" in UnicaLogic.toolNames(listOf("quale corsa è meglio?", "sì fallo"), all))
    }

    @Test
    fun si_mandano_solo_gli_strumenti_che_servono() {
        val meal = UnicaLogic.toolNames(listOf("ho mangiato 30 g di mandorle a merenda"), all)
        assertTrue("aggiungi_pasto" in meal)
        assertFalse("modifica_seduta" in meal)
        fun user(t: String) = UnicaChat.Msg("user", t)
        assertEquals(setOf(UnicaLogic.TOPIC_MEALS), UnicaLogic.topics(listOf(user("ho mangiato 30 g di mandorle"))))
        // La prova dell'8/12: dopo un pasto, "croccole" e "si al posto della cotolette" restano pasti
        val chat = listOf(user(""), UnicaChat.Msg("assistant", "Scritto in Cena", toolCallId = "pasto1"), user("croccole"), user("si al posto della cotolette"))
        assertEquals(setOf(UnicaLogic.TOPIC_MEALS), UnicaLogic.topics(chat))
        assertEquals(emptySet<String>(), UnicaLogic.topics(listOf(user("ciao"))))
        assertEquals(setOf(UnicaLogic.TOPIC_TRAINING), UnicaLogic.topics(chat + user("quale corsa faccio?")))
        assertTrue("sostituisci_alimento" in UnicaLogic.toolNames(listOf("croccole"), all + "sostituisci_alimento", setOf(UnicaLogic.TOPIC_MEALS)))
        val plan = UnicaLogic.toolNames(listOf("sposta la corsa a giovedì"), all)
        assertFalse("aggiungi_pasto" in plan)
        assertTrue(plan.size <= 4)
        // Non si capisce: tutti
        assertEquals(all, UnicaLogic.toolNames(listOf("ciao"), all))
    }

    @Test
    fun il_calendario_dice_i_giorni_e_quelli_vuoti() {
        val text = UnicaLogic.calendar(LocalDate.parse("2026-12-07"), listOf(run("Lungo", "2026-12-07"), run("Test", "2026-12-17")))
        assertTrue(text, text.contains("lun 7/12 2026-12-07 (OGGI): «Lungo» [id id-Lungo]"))
        assertTrue(text, text.contains("mar 8/12 2026-12-08: niente"))
        assertTrue(text, text.contains("gio 17/12 2026-12-17: «Test»"))
        // Di domenica la settimana è ancora quella cominciata il lunedì prima
        assertTrue(UnicaLogic.calendar(LocalDate.parse("2026-12-13"), emptyList()).contains("lun 7/12"))
    }

    @Test
    fun la_modifica_si_legge_con_prima_e_dopo() {
        val old = run("Scarico pre-test", "2026-12-15")
        assertEquals("data mar 15/12 → gio 10/12", UnicaLogic.changes(old, old.copy(date = "2026-12-10")))
        assertEquals("stato Da fare → Saltata", UnicaLogic.changes(old, old.copy(status = "Saltata")))
        assertEquals("", UnicaLogic.changes(old, old))
    }

    @Test
    fun la_cronologia_vecchia_perde_gli_strumenti() {
        fun turn(n: Int) = listOf(
            UnicaChat.Msg("user", "domanda $n"),
            UnicaChat.Msg("assistant", "", listOf(UnicaChat.Call("c$n", "programma", "{}"))),
            UnicaChat.Msg("tool", "x".repeat(2000), toolCallId = "c$n"),
            UnicaChat.Msg("assistant", "risposta $n")
        )
        val out = UnicaLogic.compact(turn(1) + turn(2) + UnicaChat.Msg("user", "domanda 3"))
        assertEquals(listOf("user", "assistant", "user", "assistant", "tool", "assistant", "user"), out.map { it.role })
        assertTrue(out[4].text.length < 700)
        // Il giro in corso resta intero
        assertEquals(2000, UnicaLogic.compact(turn(1).dropLast(1))[2].text.length)
    }
}

class UnicaMealTest {
    @Test
    fun i_campi_non_chiesti_di_una_seduta_si_ignorano() {
        val said = listOf("forse è meglio solo il ritmo ggara giovedi. lascia solo quello e l'altra corsa lasciala su martedì ma segnala come saltata")
        assertEquals(setOf("nome", "km", "minuti", "focus"), UnicaLogic.unrequestedFields(listOf("id", "stato", "data", "nome", "km", "minuti", "focus"), said))
        assertEquals(emptySet<String>(), UnicaLogic.unrequestedFields(listOf("id", "km"), listOf("porta il lungo a 8 km")))
    }

    @Test
    fun solo_i_pasti_nuovi_vanno_in_una_chiamata() {
        listOf("a pranzo ho mangiato 80 g di pasta", "come merenda 30 g di mandorle", "ho mangiato una banana", "cena: due uova e pane")
            .forEach { assertTrue(it, UnicaLogic.isMealLog(it)) }
        listOf(
            "quante calorie ho mangiato oggi?", "a pranzo erano 100 g invece di 80", "togli la banana che ho mangiato", "cosa posso mangiare a cena",
            "ho mangiato una mela e bevuto un caffè", "domani a pranzo metti la pasta nel piano", "se mi alleno a pranzo", "200g e una banana media"
        ).forEach { assertFalse(it, UnicaLogic.isMealLog(it)) }
        assertTrue(UnicaLogic.asksOnlyEstimate("quante calorie ha?"))
        assertFalse(UnicaLogic.asksOnlyEstimate("sono crespelle, poi una banana"))
        assertFalse(UnicaLogic.asksOnlyEstimate("registra questo, quante calorie sono?"))
    }

    @Test
    fun il_pasto_si_legge_anche_con_parole_intorno() {
        val m = UnicaLogic.parseMeal("Ecco:\n```json\n{\"tipo\":\"Cena\",\"data\":null,\"voci\":[{\"alimento\":\"banana\",\"grammi\":\"120\"},{\"alimento\":\"\",\"grammi\":5}],\"altro\":1}\n```")!!
        assertEquals("Cena", m.tipo)
        assertEquals(listOf(UnicaLogic.MealItem("banana", 120.0)), m.voci)
        assertEquals(m, UnicaLogic.parseMeal(UnicaLogic.encodeMeal(m)))
        assertEquals(null, UnicaLogic.parseMeal("Non vedo cibo"))
        assertEquals("Colazione", UnicaLogic.mealTypeAt(8 * 60))
        assertEquals("Merenda", UnicaLogic.mealTypeAt(16 * 60))
    }
}
