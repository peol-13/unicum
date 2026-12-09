package io.github.peol13.unicum.data

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.peol13.unicum.BuildConfig
import io.github.peol13.unicum.i18n.I18n
import io.github.peol13.unicum.i18n.tr
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.io.ByteArrayOutputStream
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Account di UNICUM (server `account/`): serve solo per il backup sul cloud e per l'AI, il resto dell'app non lo
 * chiede mai. Accesso e registrazione sono la stessa procedura: email → codice a 6 cifre → fatto.
 * Il token di sessione sta nelle preferenze `account` cifrato con una chiave del Keystore (non esce dal telefono,
 * e il file non entra nei backup di Android: su un altro telefono si rientra con un nuovo codice).
 */
object AccountStore {
    private const val PREFS = "account"
    private const val KEY_EMAIL = "email"
    private const val KEY_TOKEN = "token"

    private lateinit var prefs: SharedPreferences

    /** Email dell'account con cui si è entrati, null = non si è entrati. Osservabile dalla UI. */
    var email by mutableStateOf<String?>(null)
        private set

    val signedIn: Boolean get() = email != null

    /** Nome, cognome e data di nascita (aaaa-mm-gg), tutti facoltativi; [photoAt] = quando è stata caricata la foto. */
    data class Profile(val firstName: String? = null, val lastName: String? = null, val birthDate: String? = null, val photoAt: Long? = null) {
        val fullName: String get() = listOfNotNull(firstName, lastName).joinToString(" ")
    }

    var profile by mutableStateOf(Profile())
        private set

    /** Il profilo è già stato letto dal server (o salvato) almeno una volta su questo telefono. */
    var profileKnown by mutableStateOf(false)
        private set

    /** Nome, cognome e data di nascita sono obbligatori: finché mancano l'app li chiede dopo l'accesso. */
    val profileComplete: Boolean get() = !profile.firstName.isNullOrBlank() && !profile.lastName.isNullOrBlank() && !profile.birthDate.isNullOrBlank()

    /** Foto del profilo (tenuta anche in un file del telefono), null = nessuna. */
    var photo by mutableStateOf<Bitmap?>(null)
        private set

    private lateinit var appContext: Context
    private val photoFile get() = java.io.File(appContext.filesDir, "account_photo.jpg")

    val serverUrl: String get() = BuildConfig.ACCOUNT_SERVER_URL.trimEnd('/')

    private var ready = false

    fun init(context: Context) {
        if (ready) return
        appContext = context.applicationContext
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        ready = true
        val sealed = prefs.getString(KEY_TOKEN, null)
        // Token illeggibile (chiave del Keystore persa) = si riparte da "non entrato"
        if (sealed != null && SecretBox.open(sealed) == null) clearLocal() else email = prefs.getString(KEY_EMAIL, null)
        if (email != null) {
            profile = Profile(
                prefs.getString("first", null), prefs.getString("last", null), prefs.getString("birth", null),
                prefs.getLong("photo_at", 0L).takeIf { it > 0 }
            )
            profileKnown = prefs.getBoolean("profile_known", false)
            photo = runCatching { BitmapFactory.decodeFile(photoFile.path) }.getOrNull()
        }
    }

    private fun token(): String? = prefs.getString(KEY_TOKEN, null)?.let { SecretBox.open(it) }

    private fun clearLocal() {
        prefs.edit().clear().apply()
        email = null
        profile = Profile()
        profileKnown = false
        photo = null
        runCatching { photoFile.delete() }
    }

    /** Errore da mostrare all'utente (già tradotto). */
    open class AccountException(message: String, val retryIn: Int = 0) : Exception(message)

    /** Il server vuole il consenso esplicito a Unica (mai dato, o ritirato). */
    class ConsentRequired : AccountException(tr("Per usare Unica serve il tuo consenso: riprova."))

    /** Finiti per oggi i messaggi o le foto del piano (contati sul server). */
    class LimitReached(val kind: String) : AccountException(
        if (kind == "foto") tr("Hai finito le foto di oggi: Unica torna domani.") else tr("Hai finito i messaggi di oggi: Unica torna domani.")
    )

    /** Chiede al server di mandare il codice. Ritorna dopo quanti secondi se ne può chiedere un altro. */
    suspend fun requestCode(context: Context, address: String): Int {
        init(context)
        val body = JSONObject().put("email", address.trim()).put("lang", I18n.language.code)
        val res = call("POST", "/v1/code", body, auth = false)
        return res.optInt("retryIn", 45)
    }

    /** Controlla il codice: se è giusto crea l'account (se manca), entra e ritorna true se l'account è nuovo. */
    suspend fun verify(context: Context, address: String, code: String): Boolean {
        init(context)
        val body = JSONObject().put("email", address.trim()).put("code", code.trim())
            .put("device", listOf(Build.MANUFACTURER, Build.MODEL).filter { it.isNotBlank() }.joinToString(" ").take(60))
        val res = call("POST", "/v1/verify", body, auth = false)
        val token = res.optString("token")
        val mail = res.optString("email")
        if (token.isEmpty() || mail.isEmpty()) throw AccountException(tr("Risposta del server non valida"))
        prefs.edit().putString(KEY_TOKEN, SecretBox.seal(token)).putString(KEY_EMAIL, mail).apply()
        email = mail
        return res.optBoolean("created")
    }

    /** Accesso con Google disponibile (c'è l'ID cliente della build). */
    val googleAvailable: Boolean get() = BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank()

    /**
     * Accesso con Google: il telefono fa scegliere l'account, il server controlla l'ID token e crea l'account se manca.
     * [activityContext] deve essere un'Activity. Ritorna false se l'utente ha chiuso la finestra senza scegliere.
     */
    suspend fun signInWithGoogle(activityContext: Context): Boolean {
        init(activityContext)
        if (!googleAvailable) throw AccountException(tr("Accesso con Google non ancora configurato"))
        val option = GetGoogleIdOption.Builder()
            .setServerClientId(BuildConfig.GOOGLE_WEB_CLIENT_ID)
            .setFilterByAuthorizedAccounts(false)
            .setAutoSelectEnabled(false)
            .build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        val idToken = try {
            val credential = CredentialManager.create(activityContext).getCredential(activityContext, request).credential
            if (credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                GoogleIdTokenCredential.createFrom(credential.data).idToken
            } else throw AccountException(tr("Accesso con Google non riuscito: riprova"))
        } catch (e: GetCredentialCancellationException) {
            return false
        } catch (e: NoCredentialException) {
            throw AccountException(tr("Non c'è nessun account Google su questo telefono: aggiungilo dalle impostazioni di Android"))
        } catch (e: GetCredentialException) {
            throw AccountException(tr("Accesso con Google non riuscito: riprova"))
        } catch (e: GoogleIdTokenParsingException) {
            throw AccountException(tr("Accesso con Google non riuscito: riprova"))
        }
        val body = JSONObject().put("idToken", idToken)
            .put("device", listOf(Build.MANUFACTURER, Build.MODEL).filter { it.isNotBlank() }.joinToString(" ").take(60))
        val res = call("POST", "/v1/google", body, auth = false)
        val token = res.optString("token")
        val mail = res.optString("email")
        if (token.isEmpty() || mail.isEmpty()) throw AccountException(tr("Accesso con Google non riuscito: riprova"))
        prefs.edit().putString(KEY_TOKEN, SecretBox.seal(token)).putString(KEY_EMAIL, mail).apply()
        email = mail
        runCatching { refresh(activityContext) }
        return true
    }

    /** Controlla che la sessione valga ancora: se il server dice di no si esce, se manca la rete non si fa niente. */
    suspend fun refresh(context: Context) {
        init(context)
        if (!signedIn) return
        try {
            val res = call("GET", "/v1/me", null)
            res.optString("email").takeIf { it.isNotEmpty() }?.let {
                prefs.edit().putString(KEY_EMAIL, it).apply()
                email = it
            }
            applyProfile(res)
            val remoteAt = profile.photoAt
            if (remoteAt == null) {
                if (photo != null) { photo = null; runCatching { photoFile.delete() } }
            } else if (photo == null || prefs.getLong("photo_cached_at", 0L) != remoteAt) {
                val bytes = authed("GET", "/v1/photo")
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp != null) {
                    withContext(Dispatchers.IO) { photoFile.writeBytes(bytes) }
                    prefs.edit().putLong("photo_cached_at", remoteAt).apply()
                    photo = bmp
                }
            }
        } catch (_: SessionExpired) {
            clearLocal()
        } catch (_: Exception) {
        }
    }

    private fun applyProfile(res: JSONObject) {
        fun str(k: String) = if (res.isNull(k)) null else res.optString(k).takeIf { it.isNotEmpty() }
        val p = Profile(str("firstName"), str("lastName"), str("birthDate"), if (res.isNull("photoAt")) null else res.optLong("photoAt").takeIf { it > 0 })
        profile = p
        profileKnown = true
        prefs.edit().putBoolean("profile_known", true).putString("first", p.firstName).putString("last", p.lastName).putString("birth", p.birthDate)
            .putLong("photo_at", p.photoAt ?: 0L).apply()
    }

    /** Salva nome, cognome e data di nascita (vuoti = non indicati). */
    suspend fun saveProfile(context: Context, firstName: String, lastName: String, birthDate: String) {
        init(context)
        val body = JSONObject().put("firstName", firstName.trim()).put("lastName", lastName.trim()).put("birthDate", birthDate)
        try {
            applyProfile(call("PUT", "/v1/profile", body))
        } catch (_: SessionExpired) {
            clearLocal()
            throw AccountException(tr("Sessione scaduta: accedi di nuovo"))
        }
    }

    /** Ritaglia al centro in quadrato, riduce a 256 px e manda la foto come JPEG (pochi kB). */
    suspend fun setPhoto(context: Context, uri: Uri) {
        init(context)
        val jpeg = withContext(Dispatchers.IO) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 256) sample *= 2
            val src = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: throw AccountException(tr("Non riesco a leggere questa foto"))
            val side = minOf(src.width, src.height)
            val square = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
            val small = Bitmap.createScaledBitmap(square, 256, 256, true)
            ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 82, it) }.toByteArray()
        }
        applyProfile(JSONObject(String(authed("PUT", "/v1/photo", jpeg), Charsets.UTF_8)))
        withContext(Dispatchers.IO) { photoFile.writeBytes(jpeg) }
        prefs.edit().putLong("photo_cached_at", profile.photoAt ?: 0L).apply()
        photo = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
    }

    suspend fun removePhoto(context: Context) {
        init(context)
        applyProfile(JSONObject(String(authed("POST", "/v1/photo/delete", ByteArray(0)), Charsets.UTF_8)))
        photo = null
        runCatching { photoFile.delete() }
    }

    /** Esce da questo telefono (e toglie la sessione dal server, se raggiungibile). */
    suspend fun signOut(context: Context) {
        init(context)
        runCatching { call("POST", "/v1/logout", JSONObject()) }
        clearLocal()
        // Così al prossimo accesso Google fa scegliere di nuovo l'account
        runCatching { CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest()) }
    }

    /** Cancella l'account e quello che lo riguarda sul server; da questo telefono si esce solo se il server conferma. */
    suspend fun deleteAccount(context: Context) {
        init(context)
        try {
            call("POST", "/v1/account/delete", JSONObject())
        } catch (_: SessionExpired) {
            // già non esiste più
        }
        clearLocal()
    }

    private class SessionExpired : Exception()

    /**
     * Chiamata con la sessione per dati binari (il backup). Esce con [AccountException] già tradotta; se il server dice
     * 401 la sessione è scaduta e si esce dall'account in locale.
     */
    suspend fun authed(method: String, path: String, body: ByteArray? = null, headers: Map<String, String> = emptyMap()): ByteArray =
        withContext(Dispatchers.IO) {
            val tok = token() ?: throw AccountException(tr("Accedi per usare il backup sul cloud"))
            val conn = URL(serverUrl + path).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = method
                conn.connectTimeout = 15_000
                conn.readTimeout = 120_000
                conn.setRequestProperty("Authorization", "Bearer $tok")
                headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
                if (body != null) {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/octet-stream")
                    conn.setFixedLengthStreamingMode(body.size)
                    conn.outputStream.use { it.write(body) }
                }
                val code = conn.responseCode
                val bytes = (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
                if (code in 200..299) return@withContext bytes
                if (code == 401) {
                    clearLocal()
                    throw AccountException(tr("Sessione scaduta: accedi di nuovo"))
                }
                val json = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull() ?: JSONObject()
                throw AccountException(
                    when {
                        code == 404 -> tr("Nessun backup sul cloud da ripristinare")
                        code == 413 -> tr("Il backup è troppo grande per il cloud")
                        code == 503 -> tr("Il backup sul cloud non è ancora attivo sul server")
                        else -> errorText(code, json)
                    }
                )
            } catch (e: java.io.IOException) {
                throw AccountException(tr("Nessuna connessione al server: controlla la rete e riprova"))
            } finally {
                conn.disconnect()
            }
        }

    /**
     * Una richiesta a Unica (rotta `/v1/ai/chat`, solo con l'account): il corpo lo prepara [UnicaChat]. Se la sessione
     * è scaduta si esce dall'account in locale.
     */
    suspend fun aiRequest(body: JSONObject): JSONObject = try {
        call("POST", "/v1/ai/chat", body, readMs = 90_000).also { res -> res.optJSONObject("quota")?.let { UnicaQuota.applyServer(appContext, it) } }
    } catch (_: SessionExpired) {
        clearLocal()
        throw AccountException(tr("Sessione scaduta: accedi di nuovo"))
    }

    /** Dà il consenso esplicito a mandare i dati a Unica (il server lo registra: senza, rifiuta le richieste). */
    suspend fun aiConsent() {
        try {
            call("POST", "/v1/ai/consent", JSONObject().put("version", UnicaConsent.VERSION))
        } catch (_: SessionExpired) {
            clearLocal()
            throw AccountException(tr("Sessione scaduta: accedi di nuovo"))
        }
    }

    /** Stato dei fornitori di AI di oggi (solo per chi prova: piano "tester" sul server). */
    suspend fun aiProviders(): JSONObject = try {
        call("GET", "/v1/ai/providers", null)
    } catch (_: SessionExpired) {
        clearLocal()
        throw AccountException(tr("Sessione scaduta: accedi di nuovo"))
    }

    /** Ritira il consenso: da quel momento il server rifiuta le richieste a Unica. */
    suspend fun aiConsentWithdraw() {
        try {
            call("POST", "/v1/ai/consent/withdraw", JSONObject())
        } catch (_: SessionExpired) {
            clearLocal()
            throw AccountException(tr("Sessione scaduta: accedi di nuovo"))
        }
    }

    /** Foto scelta dal telefono → JPEG con il lato lungo al massimo [maxSide] px (meno quota, per i cibi basta). */
    suspend fun aiPhoto(context: Context, uri: Uri, maxSide: Int = 768): ByteArray = withContext(Dispatchers.IO) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val src = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: throw AccountException(tr("Non riesco a leggere questa foto"))
        val k = maxSide.toFloat() / maxOf(src.width, src.height)
        val small = if (k < 1f) Bitmap.createScaledBitmap(src, (src.width * k).toInt(), (src.height * k).toInt(), true) else src
        ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
    }

    private suspend fun call(method: String, path: String, body: JSONObject?, auth: Boolean = true, readMs: Int = 30_000): JSONObject =
        withContext(Dispatchers.IO) {
            val conn = URL(serverUrl + path).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = method
                conn.connectTimeout = 15_000
                conn.readTimeout = readMs
                if (auth) conn.setRequestProperty("Authorization", "Bearer " + (token() ?: throw SessionExpired()))
                if (body != null) {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    val bytes = body.toString().toByteArray(Charsets.UTF_8)
                    conn.setFixedLengthStreamingMode(bytes.size)
                    conn.outputStream.use { it.write(bytes) }
                }
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
                val json = runCatching { JSONObject(text) }.getOrNull() ?: JSONObject()
                if (code in 200..299) return@withContext json
                if (code == 401 && auth) throw SessionExpired()
                if (code == 403 && json.optString("error") == "consenso") {
                    UnicaConsent.forget(appContext)
                    throw ConsentRequired()
                }
                if (code == 429 && json.optString("error") == "limite") {
                    json.optJSONObject("quota")?.let { UnicaQuota.applyServer(appContext, it) }
                    throw LimitReached(json.optString("kind"))
                }
                throw AccountException(errorText(code, json), json.optInt("retryIn", 0))
            } catch (e: java.io.IOException) {
                throw AccountException(tr("Nessuna connessione al server: controlla la rete e riprova"))
            } finally {
                conn.disconnect()
            }
        }

    private fun errorText(status: Int, json: JSONObject): String = when (json.optString("error")) {
        "email non valida" -> tr("Controlla l'indirizzo email")
        "codice errato" -> tr("Codice sbagliato: controlla le cifre")
        "codice scaduto" -> tr("Codice scaduto: chiedine uno nuovo")
        "troppo presto" -> tr("Aspetta qualche secondo prima di chiedere un altro codice")
        "troppi codici" -> tr("Troppi codici richiesti: riprova tra un'ora")
        "email non inviata" -> tr("Non sono riuscito a mandare l'email: riprova tra poco")
        "dati non validi" -> tr("Controlla i dati inseriti")
        "foto troppo grande" -> tr("La foto è troppo grande")
        "foto non valida" -> tr("Questa foto non va bene: provane un'altra")
        "accesso google non valido" -> tr("Accesso con Google non riuscito: riprova")
        "ai non configurata" -> tr("L'AI non è ancora attiva sul server")
        "google non configurato" -> tr("Accesso con Google non ancora configurato")
        else -> if (status == 429) tr("Troppe richieste: riprova tra un minuto") else tr("Errore del server (%d)", status)
    }
}

/** Cifratura AES-GCM con una chiave del Keystore di Android: serve a non tenere il token in chiaro nelle preferenze. */
private object SecretBox {
    private const val ALIAS = "unicum_account_key"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(android.security.keystore.KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            android.security.keystore.KeyGenParameterSpec.Builder(
                ALIAS,
                android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun seal(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val ct = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(c.iv + ct, Base64.NO_WRAP)
    }

    fun open(sealed: String): String? = runCatching {
        val raw = Base64.decode(sealed, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw.copyOfRange(0, 12)))
        String(c.doFinal(raw, 12, raw.size - 12), Charsets.UTF_8)
    }.getOrNull()
}
