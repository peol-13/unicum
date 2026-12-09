package io.github.peol13.unicum

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.peol13.unicum.data.LocalPlan
import io.github.peol13.unicum.data.UnicaLocal
import io.github.peol13.unicum.data.UnicaLogic
import io.github.peol13.unicum.data.UnicaTools
import io.github.peol13.unicum.data.UnicaUndo
import io.github.peol13.unicum.data.UserSettings
import io.github.peol13.unicum.data.db.UnicumDatabase
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * Gli strumenti di Unica ([UnicaTools]) sul telefono: leggono e scrivono i dati veri dell'app. Database in memoria,
 * solo emulatore (vedi [TestSafety]).
 */
@RunWith(AndroidJUnit4::class)
class UnicaToolsTest {
    private lateinit var context: Context
    private var db: UnicumDatabase? = null
    private val yes = UnicaTools.Confirm { true }
    private val no = UnicaTools.Confirm { false }
    private val today = LocalDate.now().toString()

    @Before
    fun prepara() {
        TestSafety.requireEmulator()
        context = InstrumentationRegistry.getInstrumentation().targetContext
        db = TestSafety.useInMemoryDatabase(context)
        runBlocking { UnicumAppState.initPersistence(context) }
        UserSettings.init(context)
        LocalPlan.init(context)
    }

    @After
    fun ripulisci() {
        if (::context.isInitialized) LocalPlan.data.runs.forEach { LocalPlan.delete(it.id) }
        TestSafety.release(db)
    }

    private fun attendi(descrizione: String, timeoutMs: Long = 6000, condizione: () -> Boolean) {
        val limite = System.currentTimeMillis() + timeoutMs
        while (!condizione()) {
            if (System.currentTimeMillis() > limite) throw AssertionError("Timeout: $descrizione")
            Thread.sleep(50)
        }
    }

    private fun run(name: String, args: JSONObject, confirm: UnicaTools.Confirm = yes): UnicaTools.Out =
        runBlocking { UnicaTools.run(context, name, args.toString(), confirm) }

    private fun voci(vararg v: Pair<String, Int>) = JSONArray(v.map { JSONObject().put("alimento", it.first).put("grammi", it.second) })

    @Test
    fun cerca_alimenti_trova_le_mandorle() {
        val out = run("cerca_alimenti", JSONObject().put("query", "mandorle"))
        assertTrue(out.reply, out.reply.contains("kcal_100g"))
    }

    @Test
    fun aggiungi_pasto_scrive_e_modifica_e_elimina() {
        val nome = JSONArray(run("cerca_alimenti", JSONObject().put("query", "mandorle")).reply).getJSONObject(0).getString("nome")
        val out = run("aggiungi_pasto", JSONObject().put("tipo", "merenda").put("voci", voci(nome to 30)))
        assertTrue(out.reply, out.reply.startsWith("ok"))
        attendi("il pasto compare") { UnicumAppState.dayData.meals.size == 1 }
        val m = UnicumAppState.dayData.meals.first()
        assertEquals("Merenda", m.mealType)
        assertEquals(30, m.quantityGrams)

        // lettura: i pasti del giorno con id
        val days = run("giorni", JSONObject().put("parti", JSONArray(listOf("pasti", "energia")))).reply
        assertTrue(days, days.contains(nome) && days.contains("\"id\""))

        // modifica i grammi
        val kcalPrima = m.calories
        val ed = run("modifica_pasto", JSONObject().put("id", m.id).put("grammi", 60))
        assertTrue(ed.reply, ed.reply.startsWith("ok"))
        attendi("i grammi cambiano") { UnicumAppState.dayData.meals.firstOrNull()?.quantityGrams == 60 }
        assertTrue(UnicumAppState.dayData.meals.first().calories > kcalPrima)

        // eliminazione: senza conferma resta, con conferma sparisce
        val declined = run("elimina", JSONObject().put("cosa", "pasto").put("id", m.id.toString()), no)
        assertTrue(declined.reply, declined.reply.startsWith("annullato"))
        assertEquals(1, UnicumAppState.dayData.meals.size)
        val done = run("elimina", JSONObject().put("cosa", "pasto").put("id", m.id.toString()), yes)
        assertTrue(done.reply, done.reply.startsWith("ok"))
        attendi("il pasto sparisce") { UnicumAppState.dayData.meals.isEmpty() }
    }

    @Test
    fun alimento_sconosciuto_non_scrive_niente() {
        val out = run("aggiungi_pasto", JSONObject().put("tipo", "Pranzo").put("voci", voci("zzzqqq inesistente" to 100)))
        assertTrue(out.reply, out.reply.startsWith("errore"))
        Thread.sleep(300)
        assertEquals(0, UnicumAppState.dayData.meals.size)
    }

    @Test
    fun data_e_ora_sbagliate_danno_errore_chiaro() {
        val nome = JSONArray(run("cerca_alimenti", JSONObject().put("query", "mela")).reply).getJSONObject(0).getString("nome")
        val out = run("aggiungi_pasto", JSONObject().put("tipo", "Cena").put("data", "ieri").put("voci", voci(nome to 100)))
        assertTrue(out.reply, out.reply.startsWith("errore") && out.reply.contains("data non valida"))
        val out2 = run("aggiungi_pasto", JSONObject().put("tipo", "Cena").put("ora", "25:99").put("voci", voci(nome to 100)))
        assertTrue(out2.reply, out2.reply.startsWith("errore"))
    }

    @Test
    fun bevanda_e_allenamento_si_scrivono_e_si_leggono() {
        val b = run("aggiungi_bevanda", JSONObject().put("tipo", "espresso"))
        assertTrue(b.reply, b.reply.startsWith("ok"))
        val w = run("aggiungi_allenamento", JSONObject().put("sport", "Corsa").put("minuti", 30).put("km", 5))
        assertTrue(w.reply, w.reply.startsWith("ok"))
        attendi("l'allenamento compare") { UnicumAppState.dayData.activities.isNotEmpty() }
        val days = run("giorni", JSONObject().put("parti", JSONArray(listOf("bevande", "attivita")))).reply
        assertTrue(days, days.contains("bevande") && days.contains("attivita") && days.contains("Corsa"))
        val bad = run("aggiungi_bevanda", JSONObject().put("tipo", "xyzzy"))
        assertTrue(bad.reply, bad.reply.startsWith("errore"))
    }

    @Test
    fun programma_aggiungi_modifica_elimina() {
        val sedute = JSONArray().put(JSONObject().put("nome", "Lento 8 km").put("data", today).put("sport", "Corsa").put("km", 8))
        val a = run("aggiungi_sedute", JSONObject().put("sedute", sedute))
        assertTrue(a.reply, a.reply.startsWith("ok"))
        val list = JSONObject(run("programma", JSONObject().put("tipo", "allenamento")).reply).getJSONArray("sedute")
        assertEquals(1, list.length())
        val id = list.getJSONObject(0).getString("id")
        val e = run("modifica_seduta", JSONObject().put("id", id).put("stato", "Saltata").put("km", 6))
        assertTrue(e.reply, e.reply.startsWith("ok"))
        val after = LocalPlan.runs.first { it.id == id }
        assertEquals("Saltata", after.status)
        assertEquals(6.0, after.km!!, 0.001)
        assertTrue(run("elimina", JSONObject().put("cosa", "seduta").put("id", id), no).reply.startsWith("annullato"))
        assertEquals(1, LocalPlan.runs.size)
        assertTrue(run("elimina", JSONObject().put("cosa", "seduta").put("id", id)).reply.startsWith("ok"))
        assertTrue(LocalPlan.runs.isEmpty())
    }

    @Test
    fun spostare_una_seduta_dice_prima_e_dopo_e_si_annulla() {
        val domani = LocalDate.now().plusDays(1).toString()
        val sedute = JSONArray().put(JSONObject().put("nome", "Lento").put("data", today)).put(JSONObject().put("nome", "Ripetute").put("data", domani))
        val added = run("aggiungi_sedute", JSONObject().put("sedute", sedute))
        val id = LocalPlan.runs.first { it.name == "Lento" }.id
        val moved = run("modifica_seduta", JSONObject().put("id", id).put("data", domani))
        assertTrue(moved.reply, moved.reply.contains("→") && moved.reply.contains("Attenzione") && moved.reply.contains("Ripetute"))
        assertEquals(null, runBlocking { UnicaUndo.run(context, moved.undo!!) })
        assertEquals(today, LocalPlan.runs.first { it.id == id }.date)
        // Cambiata dopo: l'annulla vecchio non la tocca
        val again = run("modifica_seduta", JSONObject().put("id", id).put("km", 5))
        run("modifica_seduta", JSONObject().put("id", id).put("km", 9))
        assertTrue(runBlocking { UnicaUndo.run(context, again.undo!!) } != null)
        assertEquals(9.0, LocalPlan.runs.first { it.id == id }.km!!, 0.001)
        assertEquals(null, runBlocking { UnicaUndo.run(context, added.undo!!) })
        assertTrue(LocalPlan.runs.isEmpty())
    }

    @Test
    fun un_pasto_scritto_da_unica_si_annulla() {
        val nome = JSONArray(run("cerca_alimenti", JSONObject().put("query", "mandorle")).reply).getJSONObject(0).getString("nome")
        val out = run("aggiungi_pasto", JSONObject().put("tipo", "Pranzo").put("voci", voci(nome to 30)))
        attendi("il pasto compare") { UnicumAppState.dayData.meals.size == 1 }
        assertEquals(null, runBlocking { UnicaUndo.run(context, out.undo!!) })
        attendi("il pasto sparisce") { UnicumAppState.dayData.meals.isEmpty() }
    }

    @Test
    fun il_pasto_capito_si_stima_o_si_scrive() {
        val m = UnicaLogic.ParsedMeal(tipo = "Cena", voci = listOf(UnicaLogic.MealItem("banana", 120.0), UnicaLogic.MealItem("mandorle", 30.0)))
        val stima = runBlocking { UnicaTools.meal(context, m, write = false) }
        assertTrue(stima.reply, stima.step == null && stima.reply.contains("kcal"))
        val out = runBlocking { UnicaTools.meal(context, m, write = true) }
        assertTrue(out.reply, out.reply.contains("(id ") && out.undo != null)
        attendi("i due alimenti compaiono") { UnicumAppState.dayData.meals.size == 2 }
        assertEquals(null, runBlocking { UnicaUndo.run(context, out.undo!!) })
        attendi("spariscono") { UnicumAppState.dayData.meals.isEmpty() }
    }

    private fun locale(frase: String) = runBlocking {
        UnicaLocal.parse(frase, LocalDate.now())?.let { UnicaTools.local(context, it) }
    }

    @Test
    fun i_testi_facili_si_fanno_senza_modello() {
        assertTrue(locale("30 g di mandorle a merenda")!!.single().undo != null)
        attendi("il pasto compare") { UnicumAppState.dayData.meals.size == 1 }
        assertEquals("Merenda", UnicumAppState.dayData.meals.first().mealType)
        val bevande = locale("due bicchieri d'acqua")!!
        assertTrue(bevande.size == 2 && bevande.all { it.reply.startsWith("ok") })
        val kcal = locale("quante calorie ho mangiato oggi?")!!.single().reply
        assertTrue(kcal, kcal.contains("kcal"))
        val acqua = locale("quanta acqua ho bevuto oggi?")!!.single().reply
        assertTrue(acqua, acqua.contains("400"))
        // Alimento sconosciuto o nessun dato: ci pensa il modello
        assertEquals(null, locale("30 g di zzzqqq"))
        assertEquals(null, locale("quanto ho dormito oggi?"))
    }

    @Test
    fun a_pezzi_correzioni_e_domande_nuove_senza_modello() {
        assertTrue(locale("a merenda ho mangiato due banane")!!.single().undo != null)
        attendi("la banana compare") { UnicumAppState.dayData.meals.size == 1 }
        val grammi = UnicumAppState.dayData.meals.first().quantityGrams
        assertTrue("$grammi", grammi > 100)
        assertTrue(locale("le banane erano 90 g")!!.single().undo != null)
        attendi("la quantità cambia") { UnicumAppState.dayData.meals.first().quantityGrams == 90 }
        val mangiato = locale("cosa ho mangiato oggi?")!!.single().reply
        assertTrue(mangiato, mangiato.contains("Merenda") && mangiato.contains("90 g"))
        locale("un caffè")
        val caffe = locale("quanta caffeina ho preso oggi?")!!.single().reply
        assertTrue(caffe, caffe.contains("caffeina"))
    }

    @Test
    fun un_alimento_sbagliato_si_sostituisce_e_non_si_raddoppia() {
        val m = UnicaLogic.ParsedMeal(tipo = "Cena", voci = listOf(UnicaLogic.MealItem("banana", 120.0), UnicaLogic.MealItem("mandorle", 30.0)))
        runBlocking { UnicaTools.meal(context, m, write = true) }
        attendi("due voci") { UnicumAppState.dayData.meals.size == 2 }
        val out = locale("non è banana ma mela")!!.single()
        attendi("la mela al posto della banana") { UnicumAppState.dayData.meals.size == 2 && UnicumAppState.dayData.meals.none { it.name.contains("Banana") } }
        assertTrue(out.step!!, out.step!!.contains("→"))
        // Il modello che riscrive tutto il pasto non crea doppioni
        val nomi = UnicumAppState.dayData.meals.map { it.name to it.quantityGrams }
        val again = run("aggiungi_pasto", JSONObject().put("tipo", "Cena").put("voci", voci(*nomi.toTypedArray())))
        assertTrue(again.reply, again.step == null && again.reply.startsWith("non scritto"))
        assertEquals(null, runBlocking { UnicaUndo.run(context, out.undo!!) })
        attendi("torna la banana") { UnicumAppState.dayData.meals.size == 2 && UnicumAppState.dayData.meals.any { it.name.contains("Banana") } }
    }

    @Test
    fun piano_pasti_si_scrive_e_si_legge() {
        val nome = JSONArray(run("cerca_alimenti", JSONObject().put("query", "pasta")).reply).getJSONObject(0).getString("nome")
        val giorni = JSONArray().put(JSONObject().put("data", today).put("tipo", "Pranzo").put("voci", voci(nome to 80)))
        val out = run("imposta_piano_pasti", JSONObject().put("giorni", giorni))
        assertTrue(out.reply, out.reply.startsWith("ok"))
        val plan = run("programma", JSONObject().put("tipo", "pasti")).reply
        assertTrue(plan, plan.contains(today) && plan.contains(nome))
    }

    @Test
    fun letture_senza_dati_non_vanno_in_errore() {
        assertTrue(run("panoramica", JSONObject()).reply.contains("profilo"))
        assertFalse(run("giorni", JSONObject()).reply.startsWith("errore"))
        assertFalse(run("allenamenti", JSONObject()).reply.startsWith("errore"))
        assertTrue(run("giorni", JSONObject().put("da", "2020-01-01").put("a", "2026-12-01")).reply.startsWith("errore"))
        assertTrue(run("allenamenti", JSONObject().put("id", "non-esiste")).reply.startsWith("errore"))
        assertTrue(run("strumento_finto", JSONObject()).reply.startsWith("errore"))
    }

    @Test
    fun definizioni_valide_e_esportate_per_le_prove_sul_modello() {
        val defs = UnicaTools.definitions
        assertTrue("al massimo 20 strumenti (limite del server)", defs.length() in 1..20)
        val names = (0 until defs.length()).map { defs.getJSONObject(it).getString("name") }
        assertEquals(names.size, names.toSet().size)
        context.getExternalFilesDir(null)?.let { java.io.File(it, "unica-tools.json").writeText(defs.toString()) }
    }

    @Test
    fun ricerca_cerca_anche_online_quando_l_app_non_basta() {
        // "crespelle" non è nel database dell'app: deve provare Open Food Facts (se manca la rete lo dice, non va in errore)
        val out = run("cerca_alimenti", JSONObject().put("query", "crespelle")).reply
        context.getExternalFilesDir(null)?.let { java.io.File(it, "unica-search.txt").writeText(out) }
        assertTrue(out, out.startsWith("[") && out.contains("online") || out.contains("nemmeno online") || out.contains("ricerca online non è riuscita"))
        // un alimento dell'app resta dell'app
        val local = run("cerca_alimenti", JSONObject().put("query", "mandorle")).reply
        assertTrue(local, local.contains("\"origine\":\"app\""))
    }
}
