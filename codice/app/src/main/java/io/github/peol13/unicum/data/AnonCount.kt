package io.github.peol13.unicum.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import io.github.peol13.unicum.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * **Conteggio anonimo delle aperture**, per tutti, senza chiedere e senza interruttore (scelta dell'utente, 26/11/2026).
 *
 * Diverso dalle [UsageStats] (facoltative, con il codice dell'installazione): qui **non c'è nessun codice**,
 * quindi nessun invio si può collegare a un altro né a un telefono. Rientra nelle statistiche che il Garante
 * tratta come "tecniche" (linee guida cookie e altri strumenti di tracciamento, 10/6/2021, par. 7.2):
 * solo statistiche aggregate su questa app, nessun identificatore, servizio che non salva l'IP e non riusa i dati.
 *
 * - Una volta al giorno, alla prima apertura, l'app manda a GoatCounter ([BuildConfig.ANON_COUNT_URL]) conteggi
 *   separati tra loro: "aperta oggi", versione, fascia di anzianità dell'installazione, lingua, versione di Android,
 *   funzioni collegate, schermata principale e tema; per i giorni passati, una volta ciascuna, le schermate aperte
 *   (il nome, non quante volte). Ogni voce è un conteggio a sé, con una sessione casuale usa e getta: dal servizio
 *   non si possono incrociare.
 * - Mai dati di salute, pasti, allenamenti, profilo, nomi o codici.
 * - Le build di debug (telefono di chi sviluppa) e gli emulatori non inviano niente ([DevDevice]), salvo
 *   [BuildConfig.ANON_COUNT_DEBUG] per le prove.
 * - Senza indirizzo o chiave (chi compila il codice per sé) il conteggio è spento.
 *
 * Perché ogni apertura arrivi davvero (29/11/2026): il giorno si segna subito, all'apertura, senza aspettare la rete;
 * l'invio gira fuori dalla schermata (un'occhiata di due secondi non lo annulla), e se non riesce lo riprova il
 * lavoro in background ([BackgroundSync]) con le informazioni salvate all'apertura. L'ora di oggi la mette
 * GoatCounter: con quella del telefono un orologio avanti di pochi secondi faceva rifiutare il conteggio ("nel futuro").
 *
 * **Eventi** (dalla 1.3.0, 1/12/2026): conteggi a sé, ognuno al massimo una volta al giorno, inviati appena possibile
 * (all'apertura, quando l'app va in secondo piano, dal lavoro in background), senza aspettare il giorno dopo: chi apre
 * l'app una volta sola e non torna più viene contato lo stesso. Sono:
 * - `/prima-apertura` e `/ritorno/dN` (ancora usata N giorni o più dopo la prima apertura), solo per chi installa da
 *   zero una versione che li ha: chi aggiorna non ha una prima apertura nota e non entra nei ritorni;
 * - `/aggiornamento/…` una volta dopo ogni aggiornamento (da quale versione, se dall'app);
 * - `/frequenza-7g/N` una volta a settimana: in quanti dei 7 giorni prima l'app è stata aperta;
 * - `/azione/…` (pasto, bevanda, scanner…: solo che è successo, mai cosa né quanto), `/aperta-da/…` (widget o
 *   notifica), `/setup/…` (passi della configurazione iniziale raggiunti);
 * - `/crash/versione/errore/file-riga`: tipo di errore e punto del codice, mai il messaggio (potrebbe contenere dati).
 * Nel blocco giornaliero ci sono anche i permessi (`/permesso/health-connect/…`, `/permesso/notifiche/…`).
 */
object AnonCount {
    private const val PREFS = "anon_count"
    private const val K_OPEN_DAYS = "open_days"
    private const val K_SCREENS = "screens"
    private const val K_LAST_SENT = "last_sent"
    private const val K_FEATURES = "features"
    private const val K_LANGUAGE = "language"
    private const val K_EVENTS = "events"
    private const val K_EVENTS_DONE = "events_done"
    /** Primo giorno di apertura (installazione da zero) o [NO_COHORT] (aggiornamento: prima apertura non nota). */
    private const val K_FIRST_DAY = "first_day"
    private const val NO_COHORT = "aggiornata"
    private const val K_MILESTONES = "milestones"
    private const val K_VERSION = "version"
    /** Versione che l'aggiornamento nell'app stava installando (per sapere da dove arriva il prossimo aggiornamento). */
    private const val K_UPDATE_VIA_APP = "update_via_app"
    private const val K_USE_DAYS = "use_days"
    private const val K_TRACK_FROM = "track_from"
    private const val K_FREQ_LAST = "freq_last"

    /** Extra degli Intent che aprono l'app da un widget o da una notifica: da dove (es. "widget-calorie"). */
    const val EXTRA_FROM = "io.github.peol13.unicum.FROM"
    /** Invii per volta al massimo: oltre, il resto parte il giorno dopo. */
    private const val MAX_REQUESTS = 5

    /** L'invio non dipende dalla schermata: se l'app si chiude subito, finisce lo stesso. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sending = Mutex()

    private lateinit var prefs: SharedPreferences
    private var installDay: LocalDate? = null
    /** Installazione da zero, mai aggiornata (Android: prima installazione = ultimo aggiornamento). */
    private var freshInstall = false

    /** Indirizzo e chiave presenti: senza, il conteggio non parte. */
    val available: Boolean get() = BuildConfig.ANON_COUNT_URL.isNotBlank() && BuildConfig.ANON_COUNT_TOKEN.isNotBlank()

    private val active: Boolean
        get() = available && ::prefs.isInitialized && (BuildConfig.ANON_COUNT_DEBUG || !DevDevice.notCounted)

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val info = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        installDay = info?.let { Instant.ofEpochMilli(it.firstInstallTime).atZone(ZoneId.systemDefault()).toLocalDate() }
        freshInstall = info != null && info.firstInstallTime == info.lastUpdateTime
    }

    /**
     * Chiusure per errore: prima di lasciar chiudere l'app si segna l'evento (solo tipo di errore e punto del codice),
     * inviato alla prossima apertura. Da chiamare all'avvio del processo ([io.github.peol13.unicum.UnicumApplication]).
     */
    fun installCrashHandler(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                val path = AnonHits.crashPath(BuildConfig.VERSION_NAME, error)
                // commit, non apply: il processo sta per chiudersi
                p.edit().putString(K_EVENTS, AnonHits.addEvent(p.getString(K_EVENTS, null), LocalDate.now(), path)).commit()
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Una schermata aperta oggi (solo il nome, senza id). Conta una volta per giorno. */
    fun screen(name: String, today: LocalDate = LocalDate.now()) {
        if (!active) return
        prefs.edit().putString(K_SCREENS, AnonHits.addScreen(prefs.getString(K_SCREENS, null), today, name)).apply()
    }

    /**
     * Un evento di oggi ([path] come "/azione/pasto"): conta una volta per giorno, si invia appena possibile.
     * Solo cose senza valori: mai cosa, quanto o un nome.
     */
    fun event(path: String, today: LocalDate = LocalDate.now()) {
        if (!active) return
        recordEvent(path, today)
    }

    /** Un'azione usata oggi (es. "pasto", "codice-a-barre"): solo che è successo. */
    fun action(name: String) = event("/azione/$name")

    private fun recordEvent(path: String, today: LocalDate) {
        if (AnonHits.isDone(prefs.getString(K_EVENTS_DONE, null), today, path)) return
        prefs.edit().putString(K_EVENTS, AnonHits.addEvent(prefs.getString(K_EVENTS, null), today, path)).apply()
    }

    /** L'aggiornamento nell'app sta installando [version]: al prossimo avvio con quella versione, "dall'app". */
    fun updateStarted(version: String) {
        if (!::prefs.isInitialized) return
        prefs.edit().putString(K_UPDATE_VIA_APP, WhatsNew.core(version)).apply()
    }

    /**
     * L'app è stata aperta: segna oggi tra i giorni d'uso (subito, senza rete) con le informazioni da inviare,
     * poi prova a inviare quello che manca, fuori dalla schermata. [permissions] = stato dei permessi
     * (es. "perm_health-connect/tutti"), letto fuori dalla schermata perché Health Connect risponde in modo asincrono.
     */
    fun opened(
        features: List<String>,
        today: LocalDate = LocalDate.now(),
        permissions: suspend () -> List<String> = { emptyList() },
    ) {
        if (!active) return
        prefs.edit()
            .putString(K_OPEN_DAYS, UsageCounts.addDay(prefs.getString(K_OPEN_DAYS, null), today))
            .putString(K_USE_DAYS, AnonHits.recentDays(prefs.getString(K_USE_DAYS, null), today))
            .putString(K_FEATURES, features.distinct().joinToString(","))
            .putString(K_LANGUAGE, io.github.peol13.unicum.i18n.I18n.language.code)
            .apply()
        openEvents(today)
        scope.launch {
            val perms = runCatching { permissions() }.getOrDefault(emptyList())
            if (perms.isNotEmpty()) {
                prefs.edit().putString(K_FEATURES, (features + perms).distinct().joinToString(",")).apply()
            }
            sendIfDue(today)
        }
    }

    /** Eventi decisi all'apertura: prima apertura e ritorni, aggiornamento, frequenza settimanale. */
    private fun openEvents(today: LocalDate) {
        val edit = prefs.edit()
        // Prima apertura e ritorni
        val first = prefs.getString(K_FIRST_DAY, null)
        if (first == null) {
            if (freshInstall) {
                edit.putString(K_FIRST_DAY, today.toString())
                recordEvent("/prima-apertura", today)
            } else {
                edit.putString(K_FIRST_DAY, NO_COHORT)
            }
            edit.putString(K_TRACK_FROM, today.toString())
        } else if (first != NO_COHORT) {
            val firstDay = runCatching { LocalDate.parse(first) }.getOrNull()
            if (firstDay != null) {
                val done = prefs.getString(K_MILESTONES, null)
                val due = AnonHits.dueMilestones(firstDay, today, done)
                due.forEach { recordEvent("/ritorno/d$it", today) }
                if (due.isNotEmpty()) edit.putString(K_MILESTONES, AnonHits.addMilestones(done, due))
            }
        }
        // Aggiornamento: da quale versione e se dall'aggiornamento nell'app
        val current = WhatsNew.core(BuildConfig.VERSION_NAME)
        val previous = prefs.getString(K_VERSION, null)
        if (previous != current) {
            if (first != null || !freshInstall) {
                // Senza versione salvata: prima della 1.3.0 (1.2.x se c'era già il conteggio anonimo, altrimenti più vecchia)
                val from = previous ?: if (prefs.contains(K_LAST_SENT)) "1.2" else "precedente"
                val via = when {
                    previous == null -> "sconosciuto"
                    prefs.getString(K_UPDATE_VIA_APP, null) == current -> "app"
                    else -> "altro"
                }
                recordEvent(AnonHits.updatePath(from, current), today)
                recordEvent("/aggiornamento/via/$via", today)
            }
            edit.putString(K_VERSION, current).remove(K_UPDATE_VIA_APP)
        }
        // Frequenza: una volta a settimana, solo con almeno 7 giorni di storia segnata
        val trackFrom = prefs.getString(K_TRACK_FROM, null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: today
        val lastFreq = prefs.getString(K_FREQ_LAST, null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        if (!trackFrom.isAfter(today.minusDays(7)) && (lastFreq == null || !lastFreq.isAfter(today.minusDays(7)))) {
            val n = AnonHits.daysUsedBefore(prefs.getString(K_USE_DAYS, null), today, 7)
            recordEvent("/frequenza-7g/$n", today)
            edit.putString(K_FREQ_LAST, today.toString())
        }
        edit.apply()
    }

    /** L'app va in secondo piano: invia gli eventi di oggi (azioni, passi della configurazione…) senza aspettare. */
    fun flush() {
        if (!active) return
        scope.launch { sendEvents(LocalDate.now()) }
    }

    /**
     * Invia i giorni d'uso non ancora inviati (oggi compreso) e le schermate dei giorni passati, al massimo una volta
     * al giorno, poi gli eventi in attesa. Lo chiama [opened] e, ad app chiusa, [BackgroundSync] (che non segna nessun
     * giorno: manda solo quelli già segnati da un'apertura vera). Se l'invio non riesce resta tutto e si riprova.
     */
    suspend fun sendIfDue(today: LocalDate = LocalDate.now()) {
        if (!active) return
        sendDaily(today)
        sendEvents(today)
    }

    /** Eventi in attesa (di oggi e dei giorni passati): tutti subito, fino a [MAX_REQUESTS] richieste. */
    private suspend fun sendEvents(today: LocalDate) {
        sending.withLock {
            repeat(MAX_REQUESTS) {
                val batch = AnonHits.eventBatch(prefs.getString(K_EVENTS, null), today)
                if (batch.hits.isEmpty()) return
                if (!post(AnonHits.body(batch.hits))) return
                prefs.edit()
                    .putString(K_EVENTS, AnonHits.eventsWithout(prefs.getString(K_EVENTS, null), batch.sent))
                    .putString(K_EVENTS_DONE, AnonHits.markDone(prefs.getString(K_EVENTS_DONE, null), batch.sent, today))
                    .apply()
                delay(400)
            }
        }
    }

    private suspend fun sendDaily(today: LocalDate) {
        sending.withLock {
            if (prefs.getString(K_LAST_SENT, null) == today.toString()) return
            val info = AnonHits.Info(
                version = BuildConfig.VERSION_NAME,
                androidSdk = Build.VERSION.SDK_INT,
                language = prefs.getString(K_LANGUAGE, null).orEmpty(),
                features = prefs.getString(K_FEATURES, null)?.split(",")?.filter { it.isNotBlank() }.orEmpty(),
                installDay = installDay,
            )
            var sentSomething = false
            repeat(MAX_REQUESTS) {
                val batch = AnonHits.build(
                    openDays = prefs.getString(K_OPEN_DAYS, null),
                    screens = prefs.getString(K_SCREENS, null),
                    today = today,
                    info = info,
                    now = Instant.now(),
                )
                if (batch.hits.isEmpty()) {
                    if (sentSomething) prefs.edit().putString(K_LAST_SENT, today.toString()).apply()
                    return
                }
                if (!post(AnonHits.body(batch.hits))) return
                sentSomething = true
                // Si tolgono solo le cose inviate: un'apertura arrivata nel frattempo resta per il prossimo invio
                prefs.edit()
                    .putString(K_OPEN_DAYS, AnonHits.without(prefs.getString(K_OPEN_DAYS, null), batch.sentDays))
                    .putString(K_SCREENS, AnonHits.screensWithout(prefs.getString(K_SCREENS, null), batch.sentScreenDays))
                    .apply()
                delay(400) // GoatCounter: al massimo 4 richieste al secondo
            }
            prefs.edit().putString(K_LAST_SENT, today.toString()).apply()
        }
    }

    private suspend fun post(body: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val conn = (URL(BuildConfig.ANON_COUNT_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                instanceFollowRedirects = false
                connectTimeout = 8_000
                readTimeout = 12_000
                setRequestProperty("User-Agent", AppInfo.USER_AGENT)
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Authorization", "Bearer " + BuildConfig.ANON_COUNT_TOKEN)
            }
            try {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                conn.responseCode in 200..299
            } finally {
                conn.disconnect()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }
}

/** Costruzione dei conteggi da inviare. Logica pura, con test. */
object AnonHits {
    /** Al massimo tanti giorni arretrati per invio (un telefono rimasto a lungo senza rete non manda una valanga). */
    const val MAX_DAYS = 7
    /** GoatCounter accetta al massimo 100 conteggi per richiesta: oltre, il resto va nella richiesta dopo. */
    const val MAX_HITS = 100

    data class Info(
        val version: String,
        val androidSdk: Int,
        val language: String,
        val features: List<String>,
        val installDay: LocalDate?,
    )

    /** [createdAt] null = adesso, con l'ora di GoatCounter (solo per oggi). */
    data class Hit(val path: String, val title: String, val createdAt: Instant?)

    /** I conteggi e i giorni che contengono (da togliere dal telefono se l'invio riesce). */
    data class Batch(val hits: List<Hit>, val sentDays: List<String>, val sentScreenDays: List<String>)

    /** Fascia di anzianità dell'installazione nel giorno [day]: larga apposta, perché non renda riconoscibile nessuno. */
    fun ageBand(installDay: LocalDate?, day: LocalDate): String {
        if (installDay == null) return "sconosciuta"
        val days = ChronoUnit.DAYS.between(installDay, day)
        return when {
            days <= 1 -> "nuova"
            days <= 7 -> "2-7-giorni"
            days <= 30 -> "8-30-giorni"
            else -> "oltre-30-giorni"
        }
    }

    private fun clean(s: String) = s.lowercase().replace(Regex("[^a-z0-9._-]+"), "-").trim('-').take(40).ifEmpty { "altro" }

    /** Schermate per giorno, salvate come "2026-11-25|Home;2026-11-25|Diario" (ogni nome una volta per giorno). */
    fun addScreen(text: String?, day: LocalDate, name: String): String {
        val entry = day.toString() + "|" + name.replace(Regex("[|;\\s]+"), "_").take(40)
        val list = text?.split(";")?.filter { it.isNotBlank() } ?: emptyList()
        return if (entry in list) text.orEmpty() else (list + entry).joinToString(";")
    }

    private fun screensByDay(text: String?): Map<String, List<String>> =
        text?.split(";")?.mapNotNull { e ->
            val p = e.split("|")
            if (p.size == 2 && p[0].length == 10 && p[1].isNotBlank()) p[0] to p[1] else null
        }?.groupBy({ it.first }, { it.second }) ?: emptyMap()

    fun without(daysText: String?, sent: List<String>): String =
        daysText?.split(",")?.filter { it.length == 10 && it !in sent }?.joinToString(",").orEmpty()

    fun screensWithout(text: String?, sentDays: List<String>): String =
        text?.split(";")?.filter { it.isNotBlank() && it.substringBefore("|") !in sentDays }?.joinToString(";").orEmpty()

    /**
     * Mezzogiorno UTC di un giorno passato; per oggi niente, così l'ora la mette GoatCounter: GoatCounter rifiuta
     * i conteggi "nel futuro", e un telefono con l'orologio avanti anche di pochi secondi non sarebbe mai contato.
     */
    @Suppress("UNUSED_PARAMETER")
    private fun at(day: LocalDate, today: LocalDate, now: Instant): Instant? =
        if (day == today) null else day.atTime(12, 0).toInstant(ZoneOffset.UTC)

    fun build(openDays: String?, screens: String?, today: LocalDate, info: Info, now: Instant, maxHits: Int = MAX_HITS): Batch {
        val days = openDays?.split(",")?.filter { it.length == 10 && it <= today.toString() }?.distinct()?.sorted()
            ?.takeLast(MAX_DAYS) ?: emptyList()
        val byDay = screensByDay(screens).filterKeys { it < today.toString() }
        val screenDays = byDay.keys.sorted().takeLast(MAX_DAYS)
        val hits = mutableListOf<Hit>()
        val sentDays = mutableListOf<String>()
        val sentScreenDays = mutableListOf<String>()
        // Un giorno alla volta, tutto intero: se non ci sta più, resta per la richiesta dopo (il primo entra sempre)
        fun fits(block: List<Hit>) = hits.isEmpty() || hits.size + block.size <= maxHits
        for (d in days) {
            val day = LocalDate.parse(d)
            val t = at(day, today, now)
            val block = mutableListOf<Hit>()
            block += Hit("/aperta", "Aperta (installazioni attive)", t)
            block += Hit("/versione/" + clean(info.version), "Versione " + info.version, t)
            block += Hit("/anzianita/" + ageBand(info.installDay, day), "Anzianità dell'installazione", t)
            block += Hit("/lingua/" + clean(info.language.ifBlank { "sistema" }), "Lingua dell'app", t)
            block += Hit("/android/" + info.androidSdk, "Versione di Android (API)", t)
            for (f in info.features.distinct()) {
                block += when {
                    f.startsWith("home_") -> Hit("/schermata-principale/" + clean(f.removePrefix("home_")), "Schermata principale", t)
                    f.startsWith("tema_") -> Hit("/tema/" + clean(f.removePrefix("tema_")), "Tema", t)
                    f.startsWith("perm_") -> Hit(
                        "/permesso/" + f.removePrefix("perm_").split("/").joinToString("/") { clean(it) }, "Permesso", t
                    )
                    else -> Hit("/funzione/" + clean(f), "Funzione collegata", t)
                }
            }
            if (!fits(block)) break
            hits += block
            sentDays += d
        }
        for (d in screenDays) {
            val t = at(LocalDate.parse(d), today, now)
            val block = byDay.getValue(d).distinct().map { Hit("/schermata/" + clean(it), "Schermata aperta", t) }
            if (!fits(block)) break
            hits += block
            sentScreenDays += d
        }
        return Batch(hits, sentDays, sentScreenDays)
    }

    // ---------- Eventi (vedi [AnonCount]) ----------

    /** Giorni dopo la prima apertura per i ritorni: `/ritorno/dN` = usata N giorni o più dopo la prima apertura. */
    val MILESTONES = listOf(1, 3, 7, 14, 30, 60)
    /** Eventi più vecchi di così si buttano (telefono rimasto a lungo senza rete o escluso). */
    const val EVENT_KEEP_DAYS = 14L
    private const val MAX_EVENTS = 300

    private fun entries(text: String?): List<Pair<String, String>> =
        text?.split(";")?.mapNotNull { e ->
            val i = e.indexOf('|')
            if (i == 10 && e.length > 11) e.substring(0, 10) to e.substring(11) else null
        } ?: emptyList()

    private fun join(list: List<Pair<String, String>>) = list.joinToString(";") { it.first + "|" + it.second }

    /** Percorso di un evento: parti pulite, minuscole, senza separatori del salvataggio. */
    fun eventPath(path: String): String =
        "/" + path.split("/").filter { it.isNotBlank() }.joinToString("/") { clean(it) }

    /** Aggiunge un evento del giorno [day] (una volta per giorno), buttando quelli troppo vecchi. */
    fun addEvent(text: String?, day: LocalDate, path: String): String {
        val p = if (path.startsWith("/crash/")) path else eventPath(path)
        val keepFrom = day.minusDays(EVENT_KEEP_DAYS).toString()
        val list = entries(text).filter { it.first >= keepFrom }
        val entry = day.toString() to p
        return join((if (entry in list) list else list + entry).takeLast(MAX_EVENTS))
    }

    /** Già inviato oggi (non va rimesso in attesa). */
    fun isDone(doneText: String?, day: LocalDate, path: String): Boolean {
        val p = if (path.startsWith("/crash/")) path else eventPath(path)
        return (day.toString() to p) in entries(doneText)
    }

    /** Segna come inviati, tenendo solo oggi e ieri (bastano per non contare due volte la stessa cosa). */
    fun markDone(doneText: String?, sent: List<Pair<String, String>>, today: LocalDate): String {
        val keepFrom = today.minusDays(1).toString()
        return join((entries(doneText) + sent).distinct().filter { it.first >= keepFrom })
    }

    fun eventsWithout(text: String?, sent: List<Pair<String, String>>): String = join(entries(text).filter { it !in sent })

    data class EventBatch(val hits: List<Hit>, val sent: List<Pair<String, String>>)

    private fun eventTitle(path: String): String = when {
        path == "/prima-apertura" -> "Prima apertura"
        path.startsWith("/ritorno/") -> "Ancora usata dopo N giorni"
        path.startsWith("/aggiornamento/") -> "Aggiornamento"
        path.startsWith("/frequenza-7g/") -> "Giorni d'uso nei 7 precedenti"
        path.startsWith("/azione/") -> "Azione usata"
        path.startsWith("/aperta-da/") -> "Aperta da"
        path.startsWith("/setup/") -> "Configurazione iniziale"
        path.startsWith("/crash/") -> "Chiusura per errore"
        else -> "Evento"
    }

    /** Eventi da inviare (oggi compreso; nessuno nel futuro), i più vecchi prima, al massimo [maxHits]. */
    fun eventBatch(text: String?, today: LocalDate, maxHits: Int = MAX_HITS): EventBatch {
        val t = today.toString()
        val pending = entries(text).filter { it.first <= t }.sortedBy { it.first }.take(maxHits)
        val hits = pending.map { (d, p) -> Hit(p, eventTitle(p), at(LocalDate.parse(d), today, Instant.EPOCH)) }
        return EventBatch(hits, pending)
    }

    /** Ritorni da segnare oggi: soglie raggiunte e non ancora segnate ([done] = "1,3"). */
    fun dueMilestones(firstDay: LocalDate, today: LocalDate, done: String?): List<Int> {
        val already = done?.split(",")?.mapNotNull { it.toIntOrNull() }?.toSet() ?: emptySet()
        val days = ChronoUnit.DAYS.between(firstDay, today)
        return MILESTONES.filter { it <= days && it !in already }
    }

    fun addMilestones(done: String?, more: List<Int>): String =
        ((done?.split(",")?.mapNotNull { it.toIntOrNull() } ?: emptyList()) + more).distinct().sorted().joinToString(",")

    /** Giorni d'uso degli ultimi 35 giorni, oggi compreso (per la frequenza settimanale). */
    fun recentDays(text: String?, today: LocalDate): String {
        val from = today.minusDays(35).toString()
        return ((text?.split(",") ?: emptyList()) + today.toString())
            .filter { it.length == 10 && it >= from && it <= today.toString() }.distinct().sorted().joinToString(",")
    }

    /** In quanti degli [n] giorni prima di [today] (oggi escluso) l'app è stata aperta. */
    fun daysUsedBefore(text: String?, today: LocalDate, n: Int): Int {
        val from = today.minusDays(n.toLong()).toString()
        return (text?.split(",") ?: emptyList()).filter { it.length == 10 && it >= from && it < today.toString() }.distinct().size
    }

    /** "/aggiornamento/da/1.2.0/a/1.3.0": da quale versione (solo versione, niente suffissi di build). */
    fun updatePath(from: String, to: String): String = "/aggiornamento/da/" + clean(from) + "/a/" + clean(to)

    /** Maiuscole e punti restano (nomi di classi e file); il resto diventa "-". */
    private fun cleanCase(s: String) = s.replace(Regex("[^A-Za-z0-9._-]+"), "-").trim('-').take(60).ifEmpty { "altro" }

    /**
     * "/crash/1.3.0/IllegalStateException/BodyCompositionCard.kt-281": tipo dell'errore all'origine (la causa più
     * profonda) e primo punto del codice di UNICUM in cui è passato (altrimenti il primo in assoluto). Mai il messaggio
     * dell'errore: potrebbe contenere dati.
     */
    fun crashPath(version: String, error: Throwable): String {
        var root = error
        repeat(8) { root = root.cause?.takeIf { it !== root } ?: return@repeat }
        val frames = root.stackTrace
        val frame = frames.firstOrNull { it.className.startsWith("io.github.peol13.unicum") } ?: frames.firstOrNull()
        val where = when {
            frame == null -> "sconosciuto"
            frame.fileName != null && frame.fileName != "SourceFile" ->
                frame.fileName + if (frame.lineNumber > 0) "-" + frame.lineNumber else ""
            else -> frame.className.substringAfterLast('.') + "." + frame.methodName
        }
        return "/crash/" + clean(WhatsNew.core(version)) + "/" + cleanCase(root.javaClass.simpleName) + "/" + cleanCase(where)
    }

    /**
     * Corpo per l'API di GoatCounter. Ogni conteggio ha una "sessione" casuale nuova, mai salvata né riusata:
     * GoatCounter conta una visita per sessione, quindi così ogni conteggio vale uno e nessuno si collega a un altro.
     * (Con `no_sessions` GoatCounter li unisce tutti in una sola visita: provato il 26/11/2026.)
     */
    fun body(hits: List<Hit>, newSession: () -> String = { UUID.randomUUID().toString() }): String = buildJsonObject {
        put("hits", buildJsonArray {
            for (h in hits) add(buildJsonObject {
                put("path", h.path)
                put("title", h.title)
                h.createdAt?.let { put("created_at", JsonPrimitive(it.truncatedTo(ChronoUnit.SECONDS).toString())) }
                put("session", newSession())
            })
        })
    }.toString()
}
