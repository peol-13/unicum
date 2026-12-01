package io.github.peol13.unicum

import android.app.Application
import io.github.peol13.unicum.i18n.I18n

/** Prima di qualunque schermata, widget, notifica o lavoro in background: la lingua dell'app. */
class UnicumApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Dati arrivati dal backup di Google su un telefono nuovo: via quello che valeva solo per il telefono di prima
        io.github.peol13.unicum.data.RestoreGuard.check(this)
        I18n.init(this)
        // Chiusure per errore: tipo di errore e punto del codice, nel conteggio anonimo (inviati alla prossima apertura)
        io.github.peol13.unicum.data.AnonCount.installCrashHandler(this)
    }
}
