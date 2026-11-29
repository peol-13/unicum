package io.github.peol13.unicum.data

import android.content.Context
import android.util.Log

/**
 * Ripristino dal backup di Google (telefono nuovo, o app reinstallata): Android rimette database e preferenze
 * (`res/xml/backup_rules.xml`, `data_extraction_rules.xml`) prima del primo avvio. Nelle preferenze ci sono anche cose
 * che valgono solo per il telefono di prima: "sincronizzato il…", storico di un anno già scaricato, permesso delle
 * notifiche già chiesto. Ripristinate così com'erano, sul telefono nuovo lo storico non si scaricava più (Health Connect
 * dà id nuovi e i dati dopo l'ultimo backup restavano fuori) e la richiesta delle notifiche non compariva (Android 13+:
 * promemoria accesi ma invisibili).
 *
 * Come si riconosce: il file [PREFS] non è nel backup e si scrive al primo avvio. Se manca ma il profilo c'è già e
 * l'app è appena stata installata (non aggiornata), i dati vengono da un ripristino.
 */
object RestoreGuard {
    private const val PREFS = "device_state"
    private const val K_SEEN = "seen"
    private const val SETTINGS = "unicum_settings"

    /** Preferenze di [UserSettings] che valgono solo per il telefono su cui sono state scritte. */
    internal val DEVICE_KEYS = listOf(
        "last_sync", "health_history_v3", "stages_resync_v5", "workout_history_v8",
        "notifications_asked_v1", "duplicate_sessions"
    )

    /** Logica pura (con test): i dati presenti vengono da un ripristino? */
    fun isRestore(markerPresent: Boolean, onboarded: Boolean, firstInstallMillis: Long, lastUpdateMillis: Long): Boolean =
        !markerPresent && onboarded && firstInstallMillis == lastUpdateMillis

    /** Da chiamare all'avvio del processo, prima che [UserSettings] legga le preferenze. */
    fun check(context: Context) {
        val app = context.applicationContext
        val state = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (state.getBoolean(K_SEEN, false)) return
        val settings = app.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE)
        val info = runCatching { app.packageManager.getPackageInfo(app.packageName, 0) }.getOrNull()
        val restored = info != null &&
            isRestore(false, settings.getBoolean("onboarded", false), info.firstInstallTime, info.lastUpdateTime)
        if (restored) {
            settings.edit().apply { DEVICE_KEYS.forEach { remove(it) } }.commit()
            Log.i("UnicumRestore", "dati ripristinati da un backup: sincronizzazione e permessi ripartono da capo")
        }
        state.edit().putBoolean(K_SEEN, true).commit()
    }
}
