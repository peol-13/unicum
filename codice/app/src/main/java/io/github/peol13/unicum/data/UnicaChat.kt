package io.github.peol13.unicum.data

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * Chat con Unica (prova): il modello gira sul server (`/v1/ai/chat`, gpt-oss su Groq per i testi, Mistral su Workers AI per foto e pasti), ma **i dati restano sul
 * telefono**: quando il modello vuole cercare un alimento o scrivere un pasto chiede all'app, che lo fa qui (`UnicaTools`)
 * e gli rimanda l'esito. Scritture senza conferma (scelta dell'utente del 5/12/2026); gli alimenti vengono solo dal
 * database dell'app, mai inventati.
 */
object UnicaChat {
    class Call(val id: String, val name: String, val arguments: String)

    /** [role]: "user", "assistant" o "tool" ([toolCallId] = la richiesta a cui risponde). */
    class Msg(val role: String, val text: String, val toolCalls: List<Call> = emptyList(), val toolCallId: String? = null)

    /** Esito di un giro completo (domanda → eventuali strumenti → risposta): testo finale, passaggi e costo totale. */
    class Turn(val text: String, val steps: List<String>, val neurons: Double, val promptTokens: Int, val completionTokens: Int, val ms: Int, val pending: String? = null, val model: String = "")

    private const val MAX_STEPS = 8

    /**
     * Manda la conversazione [history] (già con l'ultimo messaggio dell'utente) e finché il modello chiede strumenti li
     * esegue e rimanda l'esito; aggiunge a [history] tutto quello che succede. [onStep] riceve ogni azione fatta
     * sull'app, con l'id della richiesta, (da chiamare sul thread principale: lo è, se lo è il chiamante).
     */
    suspend fun turn(context: Context, history: MutableList<Msg>, image: ByteArray?, confirm: UnicaTools.Confirm, onStep: (UnicaTools.Out, String) -> Unit): Turn {
        var neurons = 0.0
        var pin = 0
        var pout = 0
        var ms = 0
        val steps = ArrayList<String>()
        val models = LinkedHashSet<String>()
        val recentUser = history.filter { it.role == "user" }.takeLast(2).map { it.text }.toTypedArray()
        val said = recentUser.toList()
        val last = said.lastOrNull().orEmpty()
        // Testi facili: li fa il telefono, senza modello
        if (image == null) localTurn(context, history, last, confirm, onStep)?.let { return it }
        // Foto o "ho mangiato…": una sola chiamata che dice alimenti e grammi, il resto lo fa l'app
        if (image != null || UnicaLogic.isMealLog(last)) mealTurn(context, history, image, last, onStep)?.let { return it }
        val topics = UnicaLogic.topics(history)
        // Dopo un giro di sole scritture riuscite bastano gli stessi strumenti (di solito manca solo la risposta)
        var justWrote: Set<String>? = null
        for (round in 0 until MAX_STEPS) {
            val body = JSONObject()
                .put("messages", messagesJson(history))
                .put("tools", justWrote?.let { UnicaTools.definitionsNamed(it) } ?: UnicaTools.definitionsFor(*recentUser, about = topics))
                .put("topics", JSONArray(topics.toList()))
                .put("context", contextText(context, topics))
                // Il server conta un messaggio solo al primo giro; i successivi (strumenti) contano come chiamate
                .put("round", round)
                // Facile = niente dati da leggere, o solo la risposta dopo una scrittura riuscita: il server la manda al modello
                // più leggero e tiene il più forte per le analisi
                .put("easy", justWrote != null || topics.isEmpty())
            val res = AccountStore.aiRequest(body)
            val usage = res.optJSONObject("usage")
            neurons += usage?.optDouble("neurons", 0.0) ?: 0.0
            pin += usage?.optInt("prompt_tokens") ?: 0
            pout += usage?.optInt("completion_tokens") ?: 0
            ms += res.optInt("ms")
            models += shortModel(res.optString("model"))
            val text = res.optString("text").trim()
            val calls = res.optJSONArray("toolCalls")?.let { a ->
                (0 until a.length()).map { a.getJSONObject(it).let { c -> Call(c.optString("id"), c.optString("name"), c.optString("arguments")) } }
            }.orEmpty()
            history += Msg("assistant", text, calls)
            if (calls.isEmpty()) return Turn(text, steps, neurons, pin, pout, ms, model = models.joinToString(" + "))
            var allWritten = true
            for (c in calls) {
                val out = withContext(Dispatchers.Default) { UnicaTools.run(context, c.name, c.arguments, confirm, recentUser.toList()) }
                history += Msg("tool", out.reply, toolCallId = c.id)
                if (out.step == null) allWritten = false
                out.step?.let { steps += it; onStep(out, c.id) }
            }
            justWrote = if (allWritten) calls.map { it.name }.toSet() else null
        }
        return Turn("Non sono riuscita a finire: riprova con una richiesta più semplice.", steps, neurons, pin, pout, ms, model = models.joinToString(" + "))
    }

    /** Quello che il telefono capisce da solo; null = va al modello. La cronologia lo riceve come una risposta qualsiasi. */
    private suspend fun localTurn(context: Context, history: MutableList<Msg>, said: String, confirm: UnicaTools.Confirm, onStep: (UnicaTools.Out, String) -> Unit): Turn? {
        val request = UnicaLocal.parse(said, LocalDate.now()) ?: return null
        val results = withContext(Dispatchers.Default) { runCatching { UnicaTools.local(context, request, writtenIds(history), confirm) }.getOrNull() } ?: return null
        val steps = ArrayList<String>()
        results.forEachIndexed { i, out ->
            val id = "locale" + System.currentTimeMillis() + "-" + i
            history += Msg("assistant", out.reply, toolCallId = id)
            out.step?.let { steps += it; onStep(out, id) }
        }
        val text = if (steps.isEmpty()) results.joinToString("\n") { it.reply } else "Fatto."
        return Turn(text, steps, 0.0, 0, 0, 0, model = "telefono")
    }

    /**
     * Il pasto in una sola chiamata, senza strumenti né cronologia. Null = il modello non ha trovato cibo in una frase
     * (si continua con la chat normale). [Turn.pending] = stima non scritta, da registrare col tasto.
     */
    private suspend fun mealTurn(context: Context, history: MutableList<Msg>, image: ByteArray?, said: String, onStep: (UnicaTools.Out, String) -> Unit): Turn? {
        val body = JSONObject()
            .put("mode", "pasto")
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", said)))
            .put("context", contextText(context, emptySet()))
        if (image != null) body.put("image", Base64.encodeToString(image, Base64.NO_WRAP))
        val res = AccountStore.aiRequest(body)
        val usage = res.optJSONObject("usage")
        val neurons = usage?.optDouble("neurons", 0.0) ?: 0.0
        val pin = usage?.optInt("prompt_tokens") ?: 0
        val pout = usage?.optInt("completion_tokens") ?: 0
        val ms = res.optInt("ms")
        val parsed = UnicaLogic.parseMeal(res.optString("text"))
        fun answer(text: String, pending: String? = null, steps: List<String> = emptyList()) =
            Turn(text, steps, neurons, pin, pout, ms, pending, shortModel(res.optString("model")))
        if (parsed == null || parsed.voci.isEmpty()) {
            if (image == null) {
                // La chiamata è stata pagata anche se si passa alla chat normale: si conta lo stesso
                UnicaStore.addNeurons(context, neurons)
                return null
            }
            val text = parsed?.nota?.ifBlank { null } ?: "Non riesco a riconoscere il cibo nella foto: scrivimi cos'è e quanto."
            history += Msg("assistant", text)
            return answer(text)
        }
        val write = image == null || !UnicaLogic.asksOnlyEstimate(said)
        val out = withContext(Dispatchers.Default) { UnicaTools.meal(context, parsed, write) }
        val id = "pasto" + System.currentTimeMillis()
        history += Msg("assistant", out.reply, toolCallId = id)
        if (out.step != null) {
            onStep(out, id)
            return answer("Fatto. Le quantità sono stimate: se qualcosa non torna, annulla o dimmi cosa correggere.".takeIf { image != null }
                ?: "Fatto. Se qualcosa non torna, annulla o dimmi cosa correggere.", steps = listOf(out.step))
        }
        return answer(out.reply, pending = if (write) null else UnicaLogic.encodeMeal(parsed))
    }

    /** "openai/gpt-oss-120b" → "gpt-oss-120b"; il nome lungo di Mistral → "mistral". */
    private fun shortModel(name: String): String =
        if (name.contains("mistral")) "mistral" else name.substringAfterLast('/')

    /** Gli id delle voci scritte in questa chat (stanno nelle risposte come "id 12"). */
    private fun writtenIds(history: List<Msg>): List<Long> =
        history.filter { it.role != "user" }.flatMap { m -> Regex("\\bid (\\d+)\\b").findAll(m.text).map { it.groupValues[1].toLong() }.toList() }

    private fun messagesJson(history: List<Msg>): JSONArray {
        val arr = JSONArray()
        for (m in UnicaLogic.compact(history)) {
            val o = JSONObject().put("role", m.role).put("content", m.text)
            if (m.toolCalls.isNotEmpty()) {
                o.put("toolCalls", JSONArray(m.toolCalls.map { JSONObject().put("id", it.id).put("name", it.name).put("arguments", it.arguments) }))
            }
            m.toolCallId?.let { o.put("toolCallId", it) }
            arr.put(o)
        }
        return arr
    }

    /** Data e ora di adesso, i nomi dei pasti e, se si parla di allenamento, il programma: il modello non li sa. */
    private fun contextText(context: Context, topics: Set<String>): String {
        val d = LocalDate.now()
        val day = d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ITALIAN)
        val now = MealTime.format(MealTime.now())
        val base = "Oggi è $day $d, sono le $now. I tipi di pasto dell'app sono Colazione, Pranzo, Cena; per merende e spuntini usa il tipo Merenda."
        if (UnicaLogic.TOPIC_TRAINING !in topics) return base
        NotionPlan.init(context); LocalPlan.init(context); PlanEdits.init(context)
        return base + "\n\n" + UnicaLogic.calendar(d, TrainingPlan.runs)
    }
}
