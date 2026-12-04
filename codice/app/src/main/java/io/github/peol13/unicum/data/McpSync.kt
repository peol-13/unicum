package io.github.peol13.unicum.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.peol13.unicum.BuildConfig
import io.github.peol13.unicum.i18n.tr
import io.github.peol13.unicum.i18n.trp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL

/** Una richiesta di scrittura dell'AI, come arriva dal server ([kind] e [payload]: vedi mcp/src/tools.ts). */
@Serializable
data class McpWrite(val id: String, val createdAt: Long = 0L, val kind: String, val payload: JsonObject)

/** Esito da mandare al server: "applied" (confermata e fatta) o "rejected" (scartata o non applicabile). */
@Serializable
data class McpAck(val id: String, val status: String, val message: String? = null)

/**
 * Collegamento al server MCP (1.5, prova): manda la copia dei dati ([McpSnapshot]) e riceve le richieste di scrittura
 * dell'AI, che restano **in attesa finché l'utente non le accetta** ([apply]) o le scarta ([reject]). Acceso solo se
 * `mcp_url` e `mcp_token` sono in `personal.properties`.
 *
 * Programma: le sedute scritte dall'AI vanno sempre nel programma dell'app. Se il programma veniva da Notion, alla prima
 * richiesta accettata l'app copia tutte le sedute di Notion (con le modifiche fatte nell'app e gli stessi id), scollega
 * Notion e poi applica la richiesta: come se le avessi scritte tutte a mano (scelta dell'utente del 3/12/2026).
 */
object McpSync {
    private const val PREFS = "mcp"
    /**
     * Ogni 6 ore si guardano 400 giorni, le altre volte gli ultimi 14; in entrambi i casi si manda solo quello che è
     * cambiato dall'ultimo invio ([McpDiff]). Una volta a settimana la copia completa sostituisce tutto sul server
     * (rimette a posto eventuali differenze, es. server svuotato).
     */
    private const val FULL_EVERY_MS = 6 * 3_600_000L
    private const val RESET_EVERY_MS = 7 * 24 * 3_600_000L
    private const val MIN_INTERVAL_MS = 5 * 60_000L
    private const val FULL_DAYS = 400
    private const val RECENT_DAYS = 14

    private lateinit var prefs: SharedPreferences
    private lateinit var appContext: Context
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val mutex = Mutex()

    val enabled: Boolean get() = BuildConfig.PERSONAL_MCP_URL.isNotBlank() && BuildConfig.PERSONAL_MCP_TOKEN.isNotBlank()

    /** Richieste dell'AI in attesa di conferma (la UI le mostra). */
    var pending by mutableStateOf<List<McpWrite>>(emptyList())
        private set
    var lastSyncMillis by mutableStateOf(0L)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    @Synchronized
    fun init(context: Context) {
        if (::prefs.isInitialized) return
        appContext = context.applicationContext
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        pending = prefs.getString("pending", null)
            ?.let { runCatching { json.decodeFromString(ListSerializer(McpWrite.serializer()), it) }.getOrNull() }.orEmpty()
        lastSyncMillis = prefs.getLong("last", 0L)
    }

    private fun savePending(list: List<McpWrite>) {
        pending = list
        prefs.edit().putString("pending", json.encodeToString(ListSerializer(McpWrite.serializer()), list)).apply()
    }

    private fun unsentAcks(): List<McpAck> = prefs.getString("acks", null)
        ?.let { runCatching { json.decodeFromString(ListSerializer(McpAck.serializer()), it) }.getOrNull() }.orEmpty()

    private fun saveAcks(list: List<McpAck>) {
        prefs.edit().putString("acks", json.encodeToString(ListSerializer(McpAck.serializer()), list)).apply()
    }

    /** Manda i dati e prende le richieste nuove; con [force] = false non più di una volta ogni 5 minuti. */
    suspend fun sync(context: Context, force: Boolean = false) {
        if (!enabled) return
        init(context)
        // Dentro i 5 minuti niente nuova copia dei dati, ma le richieste nuove dell'AI si prendono comunque
        val dataDue = force || System.currentTimeMillis() - lastSyncMillis >= MIN_INTERVAL_MS
        mutex.withLock {
            withContext(Dispatchers.IO) {
                try {
                    sendAcks()
                    if (!dataDue) {
                        addWrites(request("GET", "/api/writes", null))
                        error = null
                        return@withContext
                    }
                    val started = System.currentTimeMillis()
                    val reset = started - prefs.getLong("reset", 0L) > RESET_EVERY_MS
                    val wide = reset || started - prefs.getLong("full", 0L) > FULL_EVERY_MS
                    val days = if (wide) FULL_DAYS else RECENT_DAYS
                    val snap = McpSnapshot.build(context, days, reset, BuildConfig.VERSION_NAME)
                    val body: JsonObject
                    val sent: Map<String, String>
                    if (reset) {
                        // Copia completa: sostituisce tutto, e le impronte ripartono da qui
                        val d = McpDiff.diff(snap, UnicumRepository.lastDays(days).first(), emptyMap())
                        body = snap
                        sent = d.sent
                    } else {
                        val d = McpDiff.diff(snap, UnicumRepository.lastDays(days).first(), loadSent())
                        body = d.snapshot
                        sent = d.sent
                    }
                    addWrites(request("POST", "/api/sync", json.encodeToString(JsonObject.serializer(), body)))
                    saveSent(sent)
                    val now = System.currentTimeMillis()
                    lastSyncMillis = now
                    prefs.edit().putLong("last", now)
                        .apply { if (wide) putLong("full", now) }
                        .apply { if (reset) putLong("reset", now) }
                        .apply()
                    error = null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = e.message ?: e.javaClass.simpleName
                }
            }
        }
    }

    private val sentSerializer = kotlinx.serialization.builtins.MapSerializer(String.serializer(), String.serializer())

    /** Impronte di quello che il server ha già ([McpDiff]); file a parte, non nelle preferenze (sono centinaia). */
    private fun sentFile(): java.io.File = java.io.File(appContext.filesDir, "mcp_sent.json")

    private fun loadSent(): Map<String, String> =
        runCatching { json.decodeFromString(sentSerializer, sentFile().readText()) }.getOrDefault(emptyMap())

    private fun saveSent(map: Map<String, String>) {
        runCatching { sentFile().writeText(json.encodeToString(sentSerializer, map)) }
    }

    /** Aggiunge alle richieste in attesa quelle nuove della risposta del server (campo "writes"). */
    private fun addWrites(reply: String) {
        val writes = json.parseToJsonElement(reply).jsonObject["writes"]?.jsonArray.orEmpty()
            .mapNotNull { runCatching { json.decodeFromJsonElement(McpWrite.serializer(), it) }.getOrNull() }
        val known = pending.map { it.id }.toSet() + unsentAcks().map { it.id }
        val fresh = writes.filter { it.id !in known }
        if (fresh.isNotEmpty()) savePending(pending + fresh)
    }

    private fun sendAcks() {
        val acks = unsentAcks()
        if (acks.isEmpty()) return
        request("POST", "/api/writes/ack", json.encodeToString(JsonObject.serializer(), JsonObject(mapOf("results" to json.encodeToJsonElement(ListSerializer(McpAck.serializer()), acks)))))
        saveAcks(emptyList())
    }

    private fun request(method: String, path: String, body: String?): String {
        val conn = URL(BuildConfig.PERSONAL_MCP_URL.trimEnd('/') + path).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            conn.setRequestProperty("Authorization", "Bearer " + BuildConfig.PERSONAL_MCP_TOKEN)
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                val bytes = body.toByteArray(Charsets.UTF_8)
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.outputStream.use { it.write(bytes) }
            }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw java.io.IOException("HTTP $code ${text.take(200)}")
            return text
        } finally {
            conn.disconnect()
        }
    }

    // ---- conferma dell'utente ----

    /** Accetta la richiesta: la applica ai dati dell'app. null = fatto, altrimenti il motivo per cui non si è potuta applicare. */
    suspend fun apply(context: Context, w: McpWrite): String? {
        init(context)
        val problem = runCatching { applyWrite(context, w) }.getOrElse { it.message ?: "errore" }
        finish(w, if (problem == null) McpAck(w.id, "applied") else McpAck(w.id, "rejected", problem))
        return problem
    }

    fun reject(context: Context, w: McpWrite) {
        init(context)
        finish(w, McpAck(w.id, "rejected", "scartata dall'utente"))
    }

    private fun finish(w: McpWrite, ack: McpAck) {
        savePending(pending.filter { it.id != w.id })
        saveAcks(unsentAcks() + ack)
    }

    /** Il testo della richiesta da mostrare all'utente prima della conferma. */
    fun describe(w: McpWrite): String {
        val p = w.payload
        return when (w.kind) {
            "add_planned" -> {
                val runs = p["runs"]?.jsonArray.orEmpty().map { it.jsonObject }
                val dates = runs.mapNotNull { it.str("date") }.sorted()
                val head = trp(runs.size, "Aggiungere %d seduta al programma", "Aggiungere %d sedute al programma")
                val span = if (dates.size > 1 && dates.first() != dates.last()) " (${dates.first()} → ${dates.last()})" else ""
                val list = runs.take(6).joinToString("\n") { "• ${it.str("date") ?: ""} ${it.str("name") ?: ""}" }
                val more = if (runs.size > 6) "\n…" else ""
                val notion = if (NotionPlan.connected) "\n\n" + tr("Il programma passa da Notion all'app: le sedute di Notion vengono copiate nell'app e Notion si scollega.") else ""
                "$head$span\n$list$more$notion"
            }
            "update_planned" -> tr("Modificare la seduta \"%s\"", planName(p.str("id"))) + "\n" +
                p["changes"]?.jsonObject.orEmpty().entries.joinToString("\n") { (k, v) -> "• $k: ${v.jsonPrimitive.contentOrNull}" }
            "delete_planned" -> tr("Togliere la seduta \"%s\" dal programma", planName(p.str("id")))
            "add_meals" -> {
                val meals = p["meals"]?.jsonArray.orEmpty().map { it.jsonObject }
                trp(meals.size, "Registrare %d cibo nel diario", "Registrare %d cibi nel diario") + "\n" +
                    meals.take(8).joinToString("\n") { "• ${it.str("date")} ${it.str("mealType")}: ${it.str("name")} ${it.num("grams")?.toInt() ?: ""} g" }
            }
            "set_meal_plan" -> {
                val days = p["days"]?.jsonArray.orEmpty().mapNotNull { it.jsonObject.str("date") }.sorted()
                trp(days.size, "Scrivere il piano dei pasti di %d giorno", "Scrivere il piano dei pasti di %d giorni") +
                    if (days.size > 1) " (${days.first()} → ${days.last()})" else ""
            }
            "workout_feedback" -> tr("Scrivere le sensazioni di un allenamento") + "\n" +
                listOfNotNull(p.str("kind"), p.num("rpe")?.let { "RPE ${it.toInt()}" }, p.str("note")).joinToString(" · ")
            else -> tr("Richiesta non riconosciuta")
        }
    }

    /** Orario di un pasto scritto dall'AI senza ora: tipico del tipo di pasto. */
    private fun defaultMinute(type: String): Int = when (MealTime.baseType(type)) {
        "Colazione" -> 8 * 60
        "Pranzo" -> 13 * 60
        "Cena" -> 20 * 60
        else -> 16 * 60 + 30
    }

    private fun planName(id: String?): String = TrainingPlan.runs.firstOrNull { it.id == id }?.name ?: (id ?: "?")

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.num(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull
    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

    /** Programma nell'app: se arrivava da Notion, lo copia (con gli stessi id) e scollega Notion. */
    private fun ensureLocalPlan(context: Context) {
        NotionPlan.init(context); LocalPlan.init(context); PlanEdits.init(context)
        if (!NotionPlan.connected) return
        val runs = TrainingPlan.runs
        LocalPlan.adopt(runs, "Notion")
        // Le modifiche fatte nell'app sono già dentro le sedute copiate
        PlanEdits.importBackup(PlanEditsData())
        NotionPlan.disconnect()
    }

    private fun JsonObject.toPlanned(id: String): PlannedRun = PlannedRun(
        id = id,
        name = str("name") ?: "",
        date = str("date"),
        kind = str("kind"),
        status = str("status") ?: LocalPlan.STATUS_TODO,
        km = num("km"),
        minutes = int("minutes"),
        pace = str("pace"),
        rpe = int("rpe"),
        structure = str("structure"),
        focus = str("focus"),
        week = int("week"),
        sport = str("sport")
    )

    private suspend fun applyWrite(context: Context, w: McpWrite): String? {
        val p = w.payload
        when (w.kind) {
            "add_planned" -> {
                ensureLocalPlan(context)
                p["runs"]?.jsonArray.orEmpty().forEach { LocalPlan.upsert(it.jsonObject.toPlanned(LocalPlan.newId())) }
            }
            "update_planned" -> {
                ensureLocalPlan(context)
                val id = p.str("id") ?: return tr("Seduta non trovata")
                val old = LocalPlan.runs.firstOrNull { it.id == id } ?: return tr("Seduta non trovata")
                val c = p["changes"]?.jsonObject ?: JsonObject(emptyMap())
                LocalPlan.upsert(
                    old.copy(
                        name = c.str("name") ?: old.name, date = c.str("date") ?: old.date, kind = c.str("kind") ?: old.kind,
                        status = c.str("status") ?: old.status, km = c.num("km") ?: old.km, minutes = c.int("minutes") ?: old.minutes,
                        pace = c.str("pace") ?: old.pace, rpe = c.int("rpe") ?: old.rpe, structure = c.str("structure") ?: old.structure,
                        focus = c.str("focus") ?: old.focus, week = c.int("week") ?: old.week, sport = c.str("sport") ?: old.sport
                    )
                )
            }
            "delete_planned" -> {
                ensureLocalPlan(context)
                val id = p.str("id") ?: return tr("Seduta non trovata")
                if (LocalPlan.runs.none { it.id == id }) return tr("Seduta non trovata")
                LocalPlan.delete(id)
            }
            "add_meals" -> {
                val byDate = p["meals"]?.jsonArray.orEmpty().map { it.jsonObject }.groupBy { it.str("date") ?: "" }
                for ((date, items) in byDate) {
                    if (runCatching { DateUtils.parse(date) }.isFailure) return tr("Data non valida")
                    val meals = items.map { m ->
                        val type = m.str("mealType") ?: MealTime.OTHER
                        val minute = m.str("time")?.split(":")?.let { (h, mm) -> h.toInt() * 60 + mm.toInt() }
                        Meal(
                            name = m.str("name") ?: "",
                            calories = (m.num("kcal") ?: 0.0).toInt(),
                            mealType = type,
                            quantityGrams = (m.num("grams") ?: 0.0).toInt(),
                            protein = (m.num("protein") ?: 0.0).toFloat(),
                            carbohydrates = (m.num("carbs") ?: 0.0).toFloat(),
                            fats = (m.num("fats") ?: 0.0).toFloat(),
                            minuteOfDay = minute ?: defaultMinute(type)
                        )
                    }
                    val ids = UnicumRepository.insertMeals(context, date, meals)
                    HealthConnectWriter.upsertMeals(context, UnicumRepository.mealEntities(context, ids))
                }
            }
            "set_meal_plan" -> {
                MealPlan.init(context)
                p["days"]?.jsonArray.orEmpty().forEach { d ->
                    val day = d.jsonObject
                    val date = day.str("date") ?: return@forEach
                    day["meals"]?.jsonObject.orEmpty().forEach { (type, foods) ->
                        MealPlan.setMeal(date, type, (foods as JsonArray).map { f ->
                            val o = f.jsonObject
                            PlanFood(
                                Food(
                                    o.str("name") ?: "", (o.num("kcalPer100g") ?: 0.0).toInt(),
                                    (o.num("proteinPer100g") ?: 0.0).toFloat(), (o.num("carbsPer100g") ?: 0.0).toFloat(),
                                    (o.num("fatsPer100g") ?: 0.0).toFloat()
                                ),
                                o.num("grams")?.toInt()
                            )
                        })
                    }
                }
            }
            "workout_feedback" -> {
                val id = p.str("workoutId") ?: return tr("Allenamento non trovato")
                if (UnicumRepository.loadWorkoutSummary(context, id) == null) return tr("Allenamento non trovato")
                val old = UnicumRepository.loadWorkoutFeedback(context)[id] ?: WorkoutFeedback()
                UnicumRepository.saveWorkoutFeedback(
                    context, id,
                    old.copy(kind = p.str("kind") ?: old.kind, rpe = p.int("rpe") ?: old.rpe, note = p.str("note") ?: old.note)
                )
            }
            else -> return tr("Richiesta non riconosciuta")
        }
        return null
    }

}
