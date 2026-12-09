package io.github.peol13.unicum.data

/** Quando serve un nuovo backup e quando è il caso di avvisare l'utente (logica pura, con test). */
object AutoBackupPolicy {
    /** Un backup al giorno: si rifà se l'ultimo riuscito ha più di 20 ore (così non slitta di un'ora ogni giorno). */
    const val MIN_INTERVAL_MS = 20 * 3_600_000L

    /** Oltre questo tempo senza un backup riuscito l'app avvisa. */
    const val STALE_AFTER_MS = 3 * 86_400_000L

    fun isDue(lastSuccessMillis: Long, nowMillis: Long): Boolean = nowMillis - lastSuccessMillis >= MIN_INTERVAL_MS

    enum class Health { OFF, OK, STALE, ERROR, HELD }

    /**
     * Stato da mostrare: spento, a posto, fermo da troppo (nessun backup riuscito negli ultimi giorni) oppure con un
     * errore o un blocco. [setUpMillis] serve a non avvisare subito dopo averlo attivato.
     */
    fun health(
        enabled: Boolean, lastSuccessMillis: Long, setUpMillis: Long, nowMillis: Long, error: String?, held: String?
    ): Health = when {
        !enabled -> Health.OFF
        held != null -> Health.HELD
        nowMillis - maxOf(lastSuccessMillis, setUpMillis) > STALE_AFTER_MS -> Health.STALE
        error != null && lastSuccessMillis == 0L -> Health.ERROR
        error != null && nowMillis - lastSuccessMillis > MIN_INTERVAL_MS * 2 -> Health.ERROR
        else -> Health.OK
    }
}
