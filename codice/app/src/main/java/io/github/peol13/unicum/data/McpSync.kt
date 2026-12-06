package io.github.peol13.unicum.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.peol13.unicum.BuildConfig
import io.github.peol13.unicum.UnicumAppState
import io.github.peol13.unicum.i18n.lfmt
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

/** Un'AI collegata all'utente (dal server: `/api/links`). */
@Serializable
data class McpLink(val id: String, val client: String, val scope: List<String> = emptyList(), val createdAt: Long = 0L, val lastUsedAt: Long = 0L) {
    val canPropose: Boolean get() = "proponi" in scope
}

/** Cosa chiede un collegamento aperto dal link `/collega/<id>` (dal server: `/api/link/<id>`). */
@Serializable
data class McpLinkInfo(val client: String, val redirectHost: String = "", val scope: List<String> = emptyList(), val ageSeconds: Int = 0, val expiresInSeconds: Int = 0)

/**
 * "La tua AI" (1.5): manda la copia dei dati ([McpSnapshot]) al server di UNICUM e riceve le richieste di scrittura
 * dell'AI, che **si applicano da sole** alla sincronizzazione (scelta dell'utente del 5/12/2026: se sono sbagliate si
 * correggono a mano). Aspettano "Accetta" o "Scarta" solo quelle che tolgono qualcosa ([needsConfirmation]).
 * Spento finché l'utente non lo attiva dando il consenso ([activate]): solo allora l'app chiede al server un token
 * casuale (niente account), salvato in preferenze escluse dal backup. [deleteAccount] = "Scollega e cancella".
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
    private const val CHUNK_DAYS = 45
    private const val CHUNK_WORKOUTS = 25

    private lateinit var prefs: SharedPreferences
    private lateinit var appContext: Context
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val mutex = Mutex()

    /** Versione del testo del consenso: se cambia in modo sostanziale, va richiesto di nuovo. */
    const val CONSENT_VERSION = 1
    val serverUrl: String get() = BuildConfig.MCP_SERVER_URL.trimEnd('/')
    /** L'indirizzo da incollare tra i connettori dell'AI. */
    val connectorUrl: String get() = "$serverUrl/mcp"

    /** Token dell'app (null = "La tua AI" spenta). */
    var token by mutableStateOf<String?>(null)
        private set
    val enabled: Boolean get() = token != null

    /** Collegamento aperto da un link /collega/<id> (App Link o QR), da confermare; [linkFromOutside] = aperto da un'altra app. */
    var linkRequest by mutableStateOf<String?>(null)
    var linkFromOutside = false

    /**
     * Il link viene dal bottone "Apri UNICUM" della pagina (`?m=1`, solo sul telefono): pagina e app sono sullo stesso
     * telefono, quindi il ritorno all'AI lo apre l'app (va dritto nell'app dell'AI). Con il QR dal computer no.
     */
    var linkHandoff = false

    /** Richieste dell'AI non ancora applicate (la UI mostra quelle che aspettano conferma). */
    var pending by mutableStateOf<List<McpWrite>>(emptyList())
        private set
    /** Perché l'ultima richiesta applicata da sola non è andata (la UI lo dice una volta). */
    var applyProblem by mutableStateOf<String?>(null)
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
        token = prefs.getString("token", null)
    }

    /** Id di un link `https://<server>/collega/<id>`, o null se l'indirizzo non è uno di questi. */
    fun linkIdOf(uri: android.net.Uri?): String? {
        if (uri == null || uri.scheme != "https" || uri.host != android.net.Uri.parse(serverUrl).host) return null
        val seg = uri.pathSegments
        return if (seg.size == 2 && seg[0] == "collega" && Regex("^[A-Za-z0-9_-]{10,60}$").matches(seg[1])) seg[1] else null
    }

    /**
     * Attiva "La tua AI" dopo il consenso: nuovo utente sul server (token casuale), poi il primo invio dei dati.
     * Le richieste e le impronte del prototipo (server di prima) si buttano. null = fatto, altrimenti il problema.
     */
    suspend fun activate(context: Context): String? {
        init(context)
        if (enabled) return null
        return withContext(Dispatchers.IO) {
            try {
                val reply = request("POST", "/api/register", "{}", auth = false)
                val t = json.parseToJsonElement(reply).jsonObject["token"]?.jsonPrimitive?.contentOrNull
                    ?: return@withContext tr("Risposta del server non valida")
                resetLocal()
                prefs.edit().putString("token", t).putLong("consentAt", System.currentTimeMillis())
                    .putInt("consentVersion", CONSENT_VERSION).apply()
                token = t
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.message ?: e.javaClass.simpleName
            }
        }
    }

    /** Toglie dal telefono tutto quello che riguarda il server (token, richieste, impronte di quanto mandato). */
    private fun resetLocal() {
        prefs.edit().remove("token").remove("pending").remove("acks").remove("last").remove("full").remove("reset")
            .remove("consentAt").remove("consentVersion").apply()
        runCatching { sentFile().delete() }
        token = null
        pending = emptyList()
        lastSyncMillis = 0L
        error = null
    }

    /** "Scollega e cancella": cancella sul server dati, richieste e AI collegate, poi spegne tutto sul telefono. */
    suspend fun deleteAccount(context: Context): String? {
        init(context)
        if (!enabled) return null
        return withContext(Dispatchers.IO) {
            mutex.withLock {
                try {
                    request("DELETE", "/api/account", null)
                    resetLocal()
                    null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Unauthorized) {
                    // Già cancellato sul server (es. dopo 30 giorni senza invii)
                    resetLocal()
                    null
                } catch (e: Exception) {
                    e.message ?: e.javaClass.simpleName
                }
            }
        }
    }

    /** Codice di riserva da scrivere nella pagina di collegamento (8 caratteri, 10 minuti). */
    suspend fun pairCode(context: Context): Result<Pair<String, Int>> = call(context) {
        val o = json.parseToJsonElement(request("POST", "/api/pair-code", "{}")).jsonObject
        (o["code"]!!.jsonPrimitive.content) to (o["expiresInSeconds"]?.jsonPrimitive?.intOrNull ?: 600)
    }

    suspend fun links(context: Context): Result<List<McpLink>> = call(context) {
        val arr = json.parseToJsonElement(request("GET", "/api/links", null)).jsonObject["links"]?.jsonArray.orEmpty()
        arr.map { json.decodeFromJsonElement(McpLink.serializer(), it) }
    }

    suspend fun revoke(context: Context, id: String): Result<Unit> = call(context) { request("DELETE", "/api/links/$id", null); Unit }

    /** Cosa chiede il collegamento aperto dal link; null nel risultato = scaduto o già usato. */
    suspend fun linkInfo(context: Context, id: String): Result<McpLinkInfo?> = call(context) {
        try {
            json.decodeFromString(McpLinkInfo.serializer(), request("GET", "/api/link/$id", null))
        } catch (e: NotFound) {
            null
        }
    }

    /** Esito della conferma: [ok] = false se la richiesta era scaduta; [back] = indirizzo dell'AI da aprire (handoff). */
    class LinkDecision(val ok: Boolean, val back: String? = null)

    /** Conferma o rifiuta il collegamento; [propose] = l'AI può anche proporre modifiche. */
    suspend fun decideLink(context: Context, id: String, approve: Boolean, propose: Boolean): Result<LinkDecision> = call(context) {
        val body = buildString {
            append("{\"approve\":").append(approve)
            append(",\"scope\":\"").append(if (propose) "leggi proponi" else "leggi").append("\"")
            if (linkHandoff) append(",\"handoff\":true")
            append("}")
        }
        try {
            val res = json.parseToJsonElement(request("POST", "/api/link/$id", body)).jsonObject
            val back = res["redirect"]?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("https://") }
            LinkDecision(true, back)
        } catch (e: NotFound) {
            LinkDecision(false)
        }
    }

    private suspend fun <T> call(context: Context, block: () -> T): Result<T> {
        init(context)
        return withContext(Dispatchers.IO) {
            try {
                Result.success(block())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Unauthorized) {
                resetLocal()
                Result.failure(e)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    private class Unauthorized : java.io.IOException("HTTP 401")
    private class NotFound : java.io.IOException("HTTP 404")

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
        init(context)
        if (!enabled) return
        // Dentro i 5 minuti niente nuova copia dei dati, ma le richieste nuove dell'AI si prendono comunque
        val dataDue = force || System.currentTimeMillis() - lastSyncMillis >= MIN_INTERVAL_MS
        mutex.withLock {
            withContext(Dispatchers.IO) {
                try {
                    sendAcks()
                    if (dataDue) push(context) else addWrites(request("GET", "/api/writes", null))
                    if (applyAutomatic(context)) {
                        // Esito e dati nuovi subito al server, così l'AI li vede
                        sendAcks()
                        push(context)
                    }
                    error = null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Unauthorized) {
                    // L'utente non c'è più sul server (cancellato, o fermo da 30 giorni): si riattiva da capo
                    resetLocal()
                } catch (e: Exception) {
                    error = e.message ?: e.javaClass.simpleName
                }
            }
        }
    }

    /** Manda al server quello che è cambiato e prende le richieste nuove dalla risposta. */
    private suspend fun push(context: Context) {
        val started = System.currentTimeMillis()
        val reset = started - prefs.getLong("reset", 0L) > RESET_EVERY_MS
        val wide = reset || started - prefs.getLong("full", 0L) > FULL_EVERY_MS
        val days = if (wide) FULL_DAYS else RECENT_DAYS
        val snap = McpSnapshot.build(context, days, reset, BuildConfig.VERSION_NAME)
        // Copia completa: sostituisce tutto, e le impronte ripartono da qui
        val d = McpDiff.diff(snap, UnicumRepository.lastDays(days).first(), if (reset) emptyMap() else loadSent())
        sendInChunks(if (reset) snap else d.snapshot)
        saveSent(d.sent)
        val now = System.currentTimeMillis()
        lastSyncMillis = now
        prefs.edit().putLong("last", now)
            .apply { if (wide) putLong("full", now) }
            .apply { if (reset) putLong("reset", now) }
            .apply()
    }

    /** Applica le richieste che non hanno bisogno di conferma. true = ce n'erano. */
    private suspend fun applyAutomatic(context: Context): Boolean {
        NotionPlan.init(context)
        var done = false
        while (true) {
            val w = pending.firstOrNull { !needsConfirmation(it) } ?: break
            val problem = withContext(Dispatchers.Main) { apply(context, w) }
            if (problem != null) applyProblem = problem
            done = true
        }
        if (done) UnicumAppState.reloadFromDatabase(context)
        return done
    }

    /**
     * Si chiede conferma solo per quello che a mano non si recupera: togliere una seduta, o la prima modifica del
     * programma quando viene da Notion (l'app lo copia e scollega Notion).
     */
    fun needsConfirmation(w: McpWrite): Boolean =
        w.kind == "delete_planned" || (NotionPlan.connected && (w.kind == "add_planned" || w.kind == "update_planned"))

    /**
     * Manda la copia a pezzi (al massimo [CHUNK_DAYS] giorni e [CHUNK_WORKOUTS] allenamenti per richiesta): il server
     * gratuito ha pochi millisecondi di calcolo per richiesta. Il primo pezzo porta i dati generali, le cancellazioni e
     * l'eventuale "copia completa"; gli altri solo giorni e allenamenti.
     */
    private fun sendInChunks(body: JsonObject) {
        val days = body["days"]?.jsonArray.orEmpty()
        val workouts = body["workouts"]?.jsonArray.orEmpty()
        val dayParts = days.chunked(CHUNK_DAYS)
        val workoutParts = workouts.chunked(CHUNK_WORKOUTS)
        val n = maxOf(1, dayParts.size, workoutParts.size)
        for (i in 0 until n) {
            val part = if (i == 0) JsonObject(body + mapOf(
                "days" to JsonArray(dayParts.getOrElse(0) { emptyList() }),
                "workouts" to JsonArray(workoutParts.getOrElse(0) { emptyList() })
            )) else JsonObject(mapOf(
                "schema" to body["schema"]!!,
                "generatedAt" to body["generatedAt"]!!,
                "full" to JsonPrimitive(false),
                "days" to JsonArray(dayParts.getOrElse(i) { emptyList() }),
                "workouts" to JsonArray(workoutParts.getOrElse(i) { emptyList() })
            ))
            addWrites(request("POST", "/api/sync", json.encodeToString(JsonObject.serializer(), part)))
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

    private fun request(method: String, path: String, body: String?, auth: Boolean = true): String {
        val conn = URL(serverUrl + path).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            if (auth) conn.setRequestProperty("Authorization", "Bearer " + (token ?: throw Unauthorized()))
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                val bytes = body.toByteArray(Charsets.UTF_8)
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.outputStream.use { it.write(bytes) }
            }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code == 401) throw Unauthorized()
            if (code == 404) throw NotFound()
            if (code == 413) throw java.io.IOException(tr("Spazio sul server esaurito"))
            if (code == 429) throw java.io.IOException(tr("Troppe richieste: riprova tra un minuto"))
            if (code !in 200..299) throw java.io.IOException("HTTP $code")
            return text
        } finally {
            conn.disconnect()
        }
    }

    // ---- applicazione ----

    /** Applica la richiesta: la applica ai dati dell'app. null = fatto, altrimenti il motivo per cui non si è potuta applicare. */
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
                val list = runs.joinToString("\n") { r ->
                    "• " + listOfNotNull(
                        r.str("date"), r.str("name"), r.str("kind"), r.num("km")?.let { "${num(it)} km" },
                        r.int("minutes")?.let { "$it min" }, r.str("pace")?.let { "$it/km" }
                    ).joinToString(" · ") + (r.str("structure")?.let { "\n   $it" } ?: "")
                }
                val more = ""
                val notion = if (NotionPlan.connected) "\n\n" + tr("Il programma passa da Notion all'app: le sedute di Notion vengono copiate nell'app e Notion si scollega.") else ""
                "$head$span\n$list$more$notion"
            }
            "update_planned" -> tr("Modificare la seduta \"%s\"", planName(p.str("id"))) + "\n" +
                p["changes"]?.jsonObject.orEmpty().entries.joinToString("\n") { (k, v) -> "• $k: ${v.jsonPrimitive.contentOrNull}" }
            "delete_planned" -> tr("Togliere la seduta \"%s\" dal programma", planName(p.str("id")))
            "add_meals" -> {
                val meals = p["meals"]?.jsonArray.orEmpty().map { it.jsonObject }
                trp(meals.size, "Registrare %d cibo nel diario", "Registrare %d cibi nel diario") + "\n" +
                    meals.joinToString("\n") {
                        "• ${it.str("date")} ${MealTime.label(it.str("mealType") ?: "")}: ${it.str("name")} ${it.num("grams")?.toInt() ?: ""} g · ${it.num("kcal")?.toInt() ?: 0} kcal"
                    }
            }
            "set_meal_plan" -> {
                val days = p["days"]?.jsonArray.orEmpty().map { it.jsonObject }.sortedBy { it.str("date") ?: "" }
                val dates = days.mapNotNull { it.str("date") }
                trp(days.size, "Scrivere il piano dei pasti di %d giorno", "Scrivere il piano dei pasti di %d giorni") +
                    (if (dates.size > 1) " (${dates.first()} → ${dates.last()})" else "") + "\n" +
                    days.joinToString("\n") { d ->
                        "${d.str("date")}\n" + d["meals"]?.jsonObject.orEmpty().entries.joinToString("\n") { (type, foods) ->
                            "• ${MealTime.label(type)}: " + ((foods as? JsonArray) ?: JsonArray(emptyList())).joinToString(", ") { f ->
                                val o = f.jsonObject
                                (o.str("name") ?: "") + (o.num("grams")?.let { " ${it.toInt()} g" } ?: "")
                            }
                        }
                    }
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

    private fun num(v: Double): String = if (v % 1.0 == 0.0) v.toInt().toString() else lfmt("%.1f", v)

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
                    val known = McpFoods.known(context)
                    val meals = items.map { m ->
                        val type = m.str("mealType") ?: MealTime.OTHER
                        val minute = m.str("time")?.split(":")?.let { (h, mm) -> h.toInt() * 60 + mm.toInt() }
                        val name = McpFoods.cleanName(m.str("name") ?: "")
                        val grams = (m.num("grams") ?: 0.0).toInt()
                        // Alimento che l'app ha (o prodotto con codice a barre): valgono i suoi dati, non quelli dell'AI
                        val food = if (grams > 0) McpFoods.resolve(context, name, m.str("barcode"), known) else null
                        food?.portion(grams, type, minute ?: defaultMinute(type)) ?: Meal(
                            name = name,
                            calories = (m.num("kcal") ?: 0.0).toInt(),
                            mealType = type,
                            quantityGrams = grams,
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
                val known = McpFoods.known(context)
                p["days"]?.jsonArray.orEmpty().forEach { d ->
                    val day = d.jsonObject
                    val date = day.str("date") ?: return@forEach
                    day["meals"]?.jsonObject.orEmpty().forEach { (type, foods) ->
                        MealPlan.setMeal(date, type, (foods as JsonArray).map { f ->
                            val o = f.jsonObject
                            val name = McpFoods.cleanName(o.str("name") ?: "")
                            PlanFood(
                                McpFoods.resolve(context, name, o.str("barcode"), known) ?: Food(
                                    name, (o.num("kcalPer100g") ?: 0.0).toInt(),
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
