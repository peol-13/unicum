package io.github.peol13.unicum.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.peol13.unicum.BuildConfig

/**
 * Dispositivi di chi sviluppa, che non devono mai entrare nei numeri: le build di debug (il telefono di chi
 * sviluppa), gli emulatori (le prove, anche con la release) e i dispositivi esclusi a mano con l'interruttore
 * nascosto (7 tocchi sulla versione in fondo al Profilo: il tablet di prova con la release). Da lì non partono
 * né il conteggio anonimo ([AnonCount]) né le statistiche dettagliate ([UsageStats]).
 */
object DevDevice {
    private const val PREFS = "dev_device"
    private const val K_EXCLUDED = "excluded"
    /** Tocchi sulla versione che accendono o spengono l'esclusione. */
    const val TAPS = 7

    private var prefs: SharedPreferences? = null

    /** Escluso a mano dall'interruttore nascosto. */
    var excluded by mutableStateOf(false)
        private set

    /** Da chiamare all'avvio, prima di [AnonCount] e [UsageStats]. */
    fun init(context: Context) {
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        excluded = p.getBoolean(K_EXCLUDED, false)
    }

    fun toggleExcluded() {
        excluded = !excluded
        prefs?.edit()?.putBoolean(K_EXCLUDED, excluded)?.apply()
    }

    val isEmulator: Boolean by lazy {
        looksLikeEmulator(Build.FINGERPRINT.orEmpty(), Build.MODEL.orEmpty(), Build.HARDWARE.orEmpty(), Build.PRODUCT.orEmpty())
    }

    /** true = non si invia niente da questo dispositivo. */
    val notCounted: Boolean get() = BuildConfig.DEBUG || isEmulator || excluded

    /** Emulatore di Android Studio (e simili): logica pura, con test. */
    fun looksLikeEmulator(fingerprint: String, model: String, hardware: String, product: String): Boolean =
        fingerprint.startsWith("generic") || fingerprint.contains("emulator") || fingerprint.contains("sdk_gphone") ||
            model.startsWith("sdk_gphone") || model.contains("Emulator") || model.contains("Android SDK built for") ||
            hardware == "goldfish" || hardware == "ranchu" ||
            product.startsWith("sdk") || product.contains("emulator") || product.contains("simulator")
}
