package io.github.peol13.unicum.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.peol13.unicum.BuildConfig
import io.github.peol13.unicum.UnicumAppState
import io.github.peol13.unicum.i18n.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Backup e sincronizzazione sul cloud, sull'account di UNICUM (server `account/`): ce l'ha chiunque abbia un account,
 * senza interruttore. Ogni dispositivo con lo stesso account **legge e scrive** la stessa copia, così si tengono allineati:
 * - ogni [SYNC_INTERVAL_MS] (all'apertura e in background) guarda se sul server c'è una copia più nuova di quella già
 *   vista; se sì la scarica e unisce **solo i dati** (pasti, allenamenti, alimenti, bevande, sensazioni e percorsi delle
 *   corse) senza duplicare; impostazioni, scarpe, obiettivi e programmi NON si sincronizzano da soli (si ripristinano
 *   dalla pagina Backup);
 * - poi, se qui c'è qualcosa di nuovo rispetto alla copia del server, la riscrive (copia dell'esportazione manuale, senza
 *   il token di Notion, compressa e cifrata dal server).
 * L'unione solo aggiunge: una cosa cancellata su un dispositivo può tornare dall'altro.
 * Prima di sovrascrivere si guarda l'ultima copia: se ha molti più dati di questa non la sostituisce e chiede conferma.
 */
object CloudBackup {
    private const val PREFS = "cloudbackup"

    /** Ogni quanto si guarda il server (alle aperture dell'app e in background): al massimo ogni mezz'ora. */
    const val SYNC_INTERVAL_MS = 30 * 60_000L

    data class State(
        /** Email dell'account a cui si riferisce lo stato: cambiando account si riparte da zero. */
        val owner: String? = null,
        val setUpMillis: Long = 0L,
        val lastSuccessMillis: Long = 0L,
        val lastBytes: Long = 0L,
        val lastError: String? = null,
        val held: String? = null,
        /** Ultima volta che si è guardato il server con successo (copia nuova scaricata o no). */
        val lastReadMillis: Long = 0L,
        /** Ultimo tentativo di sincronizzazione, riuscito o no: serve a non chiamare il server a ogni apertura. */
        val lastAttemptMillis: Long = 0L,
        /** Data (del server) dell'ultima copia già unita o scritta da qui. */
        val seenRemoteMillis: Long = 0L,
        /** Impronta dei dati scritti l'ultima volta: se non cambia non si riscrive. */
        val lastHash: String? = null
    )

    sealed interface Outcome {
        data object NotConfigured : Outcome
        data object NotDue : Outcome
        data class Saved(val bytes: Long) : Outcome
        /** Letto il server (con o senza novità) e niente di nuovo da scrivere. */
        data object UpToDate : Outcome
        data class Held(val message: String) : Outcome
        data class Failed(val message: String) : Outcome
    }

    /** Cosa c'è sul server (data, dimensione, conteggi), null = nessuna copia. */
    data class RemoteInfo(val createdAt: Long, val bytes: Long, val meals: Int, val feedback: Int, val device: String)

    var state by mutableStateOf(State())
        private set

    private lateinit var prefs: SharedPreferences
    private val runLock = Mutex()

    @Synchronized
    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        state = State(
            owner = prefs.getString("owner", null),
            setUpMillis = prefs.getLong("set_up", 0L),
            lastSuccessMillis = prefs.getLong("last_success", 0L),
            lastBytes = prefs.getLong("last_bytes", 0L),
            lastError = prefs.getString("error", null),
            held = prefs.getString("held", null),
            lastReadMillis = prefs.getLong("last_read", 0L),
            lastAttemptMillis = prefs.getLong("last_attempt", 0L),
            seenRemoteMillis = prefs.getLong("seen_remote", 0L),
            lastHash = prefs.getString("hash", null)
        )
    }

    private fun save(new: State) {
        state = new
        prefs.edit()
            .putString("owner", new.owner).putLong("set_up", new.setUpMillis)
            .putLong("last_success", new.lastSuccessMillis).putLong("last_bytes", new.lastBytes)
            .putString("error", new.lastError).putString("held", new.held)
            .putLong("last_read", new.lastReadMillis).putLong("last_attempt", new.lastAttemptMillis)
            .putLong("seen_remote", new.seenRemoteMillis).putString("hash", new.lastHash)
            .apply()
    }

    fun health(nowMillis: Long = System.currentTimeMillis()) = state.let {
        AutoBackupPolicy.health(AccountStore.signedIn && it.owner == AccountStore.email, maxOf(it.lastSuccessMillis, it.lastReadMillis), it.setUpMillis, nowMillis, it.lastError, it.held)
    }

    /** Il backup è di chi ha l'account: cambiando account lo stato dell'altro non vale. */
    private fun claim(nowMillis: Long) {
        if (state.owner != AccountStore.email) save(State(owner = AccountStore.email, setUpMillis = nowMillis))
    }

    internal fun gzip(text: String): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(text.toByteArray(Charsets.UTF_8)) }
        return out.toByteArray()
    }

    internal fun gunzip(bytes: ByteArray): String = GZIPInputStream(bytes.inputStream()).use { String(it.readBytes(), Charsets.UTF_8) }

    /** Come [BackupCodec.shrunk], ma contro i conteggi che il server tiene dell'ultima copia. */
    internal fun shrunk(remote: RemoteInfo?, meals: Int, feedback: Int): Boolean {
        if (remote == null) return false
        fun lost(before: Int, after: Int, min: Int) = before >= min && after < before / 2
        return lost(remote.meals, meals, 20) || lost(remote.feedback, feedback, 10)
    }

    suspend fun remoteInfo(context: Context): RemoteInfo? {
        AccountStore.init(context)
        val j = JSONObject(String(AccountStore.authed("GET", "/v1/backup/info"), Charsets.UTF_8))
        if (!j.optBoolean("exists")) return null
        return RemoteInfo(
            createdAt = j.optLong("createdAt") * 1000, bytes = j.optLong("bytes"),
            meals = j.optInt("meals"), feedback = j.optInt("feedback"), device = j.optString("device")
        )
    }

    private fun total(f: BackupFile) = f.meals.size + f.activities.size + f.foods.size + f.drinks.size + f.runFeedback.size

    private fun hashOf(text: String): String {
        val normal = text.replace(Regex("\"exportedAt\"\\s*:\\s*\\d+"), "\"exportedAt\": 0")
        return java.security.MessageDigest.getInstance("SHA-256").digest(normal.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    /**
     * Sincronizza: legge la copia del server se è più nuova (unendo i dati), poi scrive se qui c'è qualcosa di nuovo.
     * Si fa se è passato [SYNC_INTERVAL_MS] dall'ultimo tentativo, o sempre con [force]. Non solleva eccezioni: l'esito è
     * nel valore restituito e in [state].
     */
    suspend fun run(
        context: Context,
        force: Boolean = false,
        overrideHold: Boolean = false,
        nowMillis: Long = System.currentTimeMillis()
    ): Outcome = runLock.withLock {
        withContext(Dispatchers.IO) {
            init(context)
            AccountStore.init(context)
            if (!AccountStore.signedIn) return@withContext Outcome.NotConfigured
            claim(nowMillis)
            if (!force && nowMillis - state.lastAttemptMillis < SYNC_INTERVAL_MS) return@withContext Outcome.NotDue
            try {
                val remote = remoteInfo(context)
                var remoteFile: BackupFile? = null
                var merged = false
                // 1. Lettura: una copia più nuova di quella già vista (scritta da un altro dispositivo)
                if (remote != null && remote.createdAt > state.seenRemoteMillis) {
                    val file = fetch(context)
                    remoteFile = file
                    val plan = UnicumRepository.planImport(context, file)
                    if (plan.hasSyncData) {
                        UnicumRepository.applySync(context, file, plan)
                        merged = true
                    }
                    save(state.copy(seenRemoteMillis = remote.createdAt))
                }
                save(state.copy(lastReadMillis = nowMillis, lastAttemptMillis = nowMillis, lastError = null))
                if (merged) UnicumAppState.afterImport(context)

                // 2. Scrittura: solo se c'è qualcosa che la copia del server non ha
                val text = UnicumRepository.exportBackup(context, includeNotion = false)
                val fresh = BackupCodec.decode(text) ?: error("backup non valido")
                val hash = hashOf(text)
                val worth = if (remoteFile != null) total(fresh) > total(remoteFile)
                else remote == null || hash != state.lastHash
                if (!force && (!worth || (remote == null && total(fresh) == 0))) {
                    save(state.copy(lastHash = hash))
                    return@withContext Outcome.UpToDate
                }
                if (!overrideHold && shrunk(remote, fresh.meals.size, fresh.runFeedback.size)) {
                    val msg = tr(
                        "Il backup di adesso ha %d alimenti nei pasti contro i %d dell'ultimo sul cloud: non l'ho sovrascritto. Se è giusto così, salva comunque.",
                        fresh.meals.size, remote!!.meals
                    )
                    save(state.copy(held = msg, lastError = null))
                    return@withContext Outcome.Held(msg)
                }
                val bytes = gzip(text)
                val reply = AccountStore.authed(
                    "PUT", "/v1/backup", bytes,
                    mapOf(
                        "X-Meals" to fresh.meals.size.toString(), "X-Feedback" to fresh.runFeedback.size.toString(),
                        "X-App-Version" to BuildConfig.VERSION_NAME,
                        "X-Device" to listOf(Build.MANUFACTURER, Build.MODEL).filter { it.isNotBlank() }.joinToString(" ").take(60)
                    )
                )
                val written = runCatching { JSONObject(String(reply, Charsets.UTF_8)).optLong("createdAt") * 1000 }.getOrDefault(0L)
                save(
                    state.copy(
                        lastSuccessMillis = nowMillis, lastBytes = bytes.size.toLong(), lastError = null, held = null,
                        lastHash = hash, seenRemoteMillis = maxOf(state.seenRemoteMillis, written)
                    )
                )
                Outcome.Saved(bytes.size.toLong())
            } catch (e: CancellationException) {
                throw e
            } catch (e: AccountStore.AccountException) {
                save(state.copy(lastError = e.message, lastAttemptMillis = nowMillis))
                Outcome.Failed(e.message ?: "")
            } catch (e: Exception) {
                val msg = tr("Backup sul cloud non riuscito (%s).", e.message ?: e.javaClass.simpleName)
                save(state.copy(lastError = msg, lastAttemptMillis = nowMillis))
                Outcome.Failed(msg)
            }
        }
    }

    /** Scarica l'ultima copia e la legge; l'importazione vera passa dal solito piano con conferma. */
    suspend fun fetch(context: Context): BackupFile {
        AccountStore.init(context)
        val text = withContext(Dispatchers.IO) { gunzip(AccountStore.authed("GET", "/v1/backup")) }
        return BackupCodec.decode(text) ?: throw AccountStore.AccountException(tr("Il file sul cloud non è leggibile."))
    }

    /** Cancella dal server tutte le copie. */
    suspend fun deleteRemote(context: Context) {
        AccountStore.init(context)
        AccountStore.authed("POST", "/v1/backup/delete", ByteArray(0))
    }
}
