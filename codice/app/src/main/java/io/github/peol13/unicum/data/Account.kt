package io.github.peol13.unicum.data

import android.content.Context
import android.content.SharedPreferences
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

    val serverUrl: String get() = BuildConfig.ACCOUNT_SERVER_URL.trimEnd('/')

    private var ready = false

    fun init(context: Context) {
        if (ready) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        ready = true
        val sealed = prefs.getString(KEY_TOKEN, null)
        // Token illeggibile (chiave del Keystore persa) = si riparte da "non entrato"
        if (sealed != null && SecretBox.open(sealed) == null) clearLocal() else email = prefs.getString(KEY_EMAIL, null)
    }

    private fun token(): String? = prefs.getString(KEY_TOKEN, null)?.let { SecretBox.open(it) }

    private fun clearLocal() {
        prefs.edit().clear().apply()
        email = null
    }

    /** Errore da mostrare all'utente (già tradotto). */
    class AccountException(message: String, val retryIn: Int = 0) : Exception(message)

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
        } catch (_: SessionExpired) {
            clearLocal()
        } catch (_: Exception) {
        }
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

    private suspend fun call(method: String, path: String, body: JSONObject?, auth: Boolean = true): JSONObject =
        withContext(Dispatchers.IO) {
            val conn = URL(serverUrl + path).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = method
                conn.connectTimeout = 15_000
                conn.readTimeout = 30_000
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
        "dati non validi" -> tr("Il codice ha 6 cifre")
        "accesso google non valido" -> tr("Accesso con Google non riuscito: riprova")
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
