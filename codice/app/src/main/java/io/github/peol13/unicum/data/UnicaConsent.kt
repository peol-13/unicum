package io.github.peol13.unicum.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Il consenso esplicito a mandare i dati a Unica (sono dati relativi alla salute: l'informativa promette di chiederlo la
 * prima volta). Il server lo registra (`/v1/ai/consent`) e senza rifiuta le richieste; qui resta solo una copia per sapere
 * se chiederlo prima di partire. Se cambia in modo sostanziale il testo si aumenta [VERSION] e lo si richiede.
 */
object UnicaConsent {
    /** Deve coincidere con `CONSENT_VERSION` del Worker (`account/src/aiquota.ts`). */
    const val VERSION = 1

    /** Cambia a ogni modifica: chi lo legge in una composable si aggiorna da solo. */
    private var version by mutableIntStateOf(0)

    /** La finestra di consenso è aperta. */
    var asking by mutableStateOf(false)
        private set

    private var after: (() -> Unit)? = null

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("unica", Context.MODE_PRIVATE)

    fun granted(context: Context): Boolean {
        version // per ricomporre dopo ogni cambio
        return prefs(context).getInt("consent_v", 0) >= VERSION
    }

    /** Esegue [then] se il consenso c'è; altrimenti apre la finestra e lo esegue solo dopo "Accetto". */
    fun require(context: Context, then: () -> Unit) {
        if (granted(context)) { then(); return }
        after = then
        asking = true
    }

    /** Il server dice che manca (mai dato, ritirato o testo aggiornato): la copia locale non vale più. */
    fun forget(context: Context) {
        prefs(context).edit().remove("consent_v").apply()
        version++
    }

    /** "Accetto": prima il server, poi la copia locale; solo se è andato a buon fine si prosegue. */
    suspend fun accept(context: Context) {
        AccountStore.aiConsent()
        prefs(context).edit().putInt("consent_v", VERSION).apply()
        version++
        asking = false
        val next = after
        after = null
        next?.invoke()
    }

    fun decline() {
        asking = false
        after = null
    }

    /** Ritira il consenso (Profilo → Account): da qui in poi Unica non parte finché non lo si dà di nuovo. */
    suspend fun withdraw(context: Context) {
        AccountStore.aiConsentWithdraw()
        forget(context)
    }
}
