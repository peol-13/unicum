package io.github.peol13.unicum.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import io.github.peol13.unicum.BuildConfig
import org.json.JSONObject
import java.time.LocalDate

/**
 * Quanto si può usare Unica oggi (piano gratuito, decisione dell'utente del 9/12/2026): **2 foto di cibo** e **5 messaggi** al giorno;
 * premium (UnicAI): 4 foto e 15 messaggi. I limiti veri li dice il server (`applyServer`), che li conta lui: qui restano
 * l'ultimo valore noto e il conto mostrato.
 * Ogni contatore è **unico**: le foto contano allo stesso modo dalla ricerca degli alimenti e da "Aggiungi pasto con AI",
 * i messaggi contano tutti, anche quelli a cui risponde il telefono senza modello. Si azzera a mezzanotte (ora del
 * telefono).
 *
 * Il server conta per conto suo (l'app si può manomettere) e rifiuta oltre il limite; l'app conta anche i messaggi a cui
 * risponde il telefono. Chi compila con `ai_test=1` (l'utente, in prova) non ha limiti.
 */
object UnicaQuota {
    enum class Kind(internal val key: String) {
        PHOTO("foto"), MESSAGE("messaggi");

        /** Il limite del piano di oggi (gratuito: 2 foto, 5 messaggi). */
        val limit: Int get() = if (this == PHOTO) photoLimit else messageLimit
    }

    private var photoLimit by mutableIntStateOf(2)
    private var messageLimit by mutableIntStateOf(5)
    private var loaded = false

    /** Unica compare nell'app (pillola, icona nella ricerca, voce del +). Per ora solo nelle build di prova. */
    val visible: Boolean get() = BuildConfig.AI_TEST

    /** Senza limiti: chi la sta provando. */
    val unlimited: Boolean get() = BuildConfig.AI_TEST

    /** Cambia a ogni uso: chi lo legge in una composable si aggiorna da solo. */
    private var version by mutableIntStateOf(0)

    /** Conto di un giorno: logica pura (con test). */
    data class Counts(val day: String = "", val photos: Int = 0, val messages: Int = 0) {
        /** Lo stesso conto visto nel giorno [today]: se è cambiato giorno riparte da zero. */
        fun on(today: String): Counts = if (day == today) this else Counts(today)
        fun used(kind: Kind) = if (kind == Kind.PHOTO) photos else messages
        fun left(kind: Kind) = (kind.limit - used(kind)).coerceAtLeast(0)
        fun plus(kind: Kind) = if (kind == Kind.PHOTO) copy(photos = photos + 1) else copy(messages = messages + 1)
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("unica", Context.MODE_PRIVATE)

    private fun load(context: Context) {
        if (loaded) return
        val p = prefs(context)
        photoLimit = p.getInt("limit_foto", 2)
        messageLimit = p.getInt("limit_messaggi", 5)
        loaded = true
    }

    /**
     * Quello che il server dice dopo ogni richiesta: `{plan, photos:{used,limit}, messages:{used,limit}}`. I limiti del piano si
     * aggiornano; il conto di oggi non scende mai sotto quello del server (conta solo le richieste che gli arrivano).
     */
    fun applyServer(context: Context, quota: JSONObject) {
        load(context)
        val photos = quota.optJSONObject("photos")
        val messages = quota.optJSONObject("messages")
        if (photos == null || messages == null) return
        photoLimit = photos.optInt("limit", photoLimit).coerceAtLeast(0)
        messageLimit = messages.optInt("limit", messageLimit).coerceAtLeast(0)
        val c = counts(context)
        val merged = c.copy(photos = maxOf(c.photos, photos.optInt("used")), messages = maxOf(c.messages, messages.optInt("used")))
        prefs(context).edit().putInt("limit_foto", photoLimit).putInt("limit_messaggi", messageLimit)
            .putString("quota_day", merged.day).putInt("quota_foto", merged.photos).putInt("quota_messaggi", merged.messages).apply()
        version++
    }

    private fun counts(context: Context): Counts {
        load(context)
        val p = prefs(context)
        return Counts(p.getString("quota_day", "").orEmpty(), p.getInt("quota_foto", 0), p.getInt("quota_messaggi", 0))
            .on(LocalDate.now().toString())
    }

    /** Quante ne restano oggi; null = senza limiti. */
    fun left(context: Context, kind: Kind): Int? {
        version // per ricomporre dopo ogni uso
        return if (unlimited) null else counts(context).left(kind)
    }

    fun canUse(context: Context, kind: Kind): Boolean = (left(context, kind) ?: 1) > 0

    /** Segna un uso (dopo che il server ha risposto: un errore di rete non si paga). */
    fun spend(context: Context, kind: Kind) {
        val c = counts(context).plus(kind)
        prefs(context).edit().putString("quota_day", c.day).putInt("quota_foto", c.photos).putInt("quota_messaggi", c.messages).apply()
        version++
    }
}
