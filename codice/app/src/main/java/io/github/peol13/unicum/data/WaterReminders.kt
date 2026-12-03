package io.github.peol13.unicum.data

import io.github.peol13.unicum.i18n.tr

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import io.github.peol13.unicum.R
import io.github.peol13.unicum.data.db.UnicumDatabase
import io.github.peol13.unicum.ui.screens.waterText
import io.github.peol13.unicum.widget.UnicumWidget
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.concurrent.thread
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Promemoria per bere: ogni ora dalle 10 alle 21 si guarda quanta acqua hai bevuto rispetto al ritmo che serve per
 * arrivare all'obiettivo del giorno ([UserSettings.waterGoalMl], con gli allenamenti) entro le 21.
 *
 * - **Indietro** di almeno [BEHIND_MIN_ML]: notifica con quanto manca per rimetterti al passo, al massimo ogni 2 ore.
 * - **Al passo** ma senza bere da 3 ore: un promemoria leggero, al massimo ogni 3 ore.
 * - Obiettivo raggiunto: niente.
 *
 * La notifica ha due pulsanti (bicchiere 200 ml, bottiglietta 500 ml) che registrano l'acqua senza aprire l'app.
 * Parte solo per chi segna l'acqua: se negli ultimi 7 giorni non c'è nessuna acqua (i caffè non contano), l'app crederebbe che tu non
 * beva mai. La logica è in [decide] (pura, con test); le impostazioni stanno con quelle dei promemoria dei pasti.
 */
object WaterReminders {
    private const val PREFS = "unicum_reminders"
    private const val CHANNEL = "water_reminders"
    private const val KEY_ENABLED = "water_reminders_enabled"
    private const val KEY_LAST = "water_reminder_last"
    private const val NOTIFICATION_ID = 400
    private const val REQUEST_CHECK = 401
    private const val TAG = "WaterReminders"
    private const val MINUTE = 60_000L

    /** Da quest'ora l'acqua "dovrebbe" iniziare a salire; alla fine della giornata l'obiettivo è pieno. */
    const val DAY_START_MIN = 8 * 60
    const val DAY_END_MIN = 21 * 60
    /** Primo e ultimo controllo. */
    const val FIRST_CHECK_MIN = 10 * 60
    const val LAST_CHECK_MIN = 21 * 60
    const val BEHIND_MIN_ML = 250
    const val BEHIND_REPEAT_MIN = 120
    const val IDLE_AFTER_MIN = 180
    const val MAX_SUGGEST_ML = 500

    internal const val ACTION_CHECK = "io.github.peol13.unicum.WATER_CHECK"
    internal const val ACTION_ADD = "io.github.peol13.unicum.WATER_ADD"
    internal const val EXTRA_KIND = "water_kind"

    sealed class Reminder {
        /** Sei indietro di [behindMl] rispetto al ritmo; [suggestMl] = quanto bere adesso. */
        data class Behind(val drunkMl: Int, val goalMl: Int, val behindMl: Int, val suggestMl: Int) : Reminder()
        /** Al passo, ma non bevi da [sinceMin] minuti. */
        data class Idle(val drunkMl: Int, val goalMl: Int, val sinceMin: Int) : Reminder()
    }

    /** Quanto avresti dovuto bere entro [minute] per arrivare a [goalMl] alla fine della giornata, in modo regolare. */
    fun expectedMl(goalMl: Int, minute: Int): Int {
        val f = ((minute - DAY_START_MIN).toDouble() / (DAY_END_MIN - DAY_START_MIN)).coerceIn(0.0, 1.0)
        return (goalMl * f).roundToInt()
    }

    /**
     * Logica pura: serve un promemoria adesso? [minute] = minuto del giorno; [lastDrinkMin]/[lastReminderMin] = minuto
     * di oggi dell'ultima acqua e dell'ultimo promemoria (null = nessuno oggi).
     */
    fun decide(minute: Int, goalMl: Int, drunkMl: Int, lastDrinkMin: Int?, lastReminderMin: Int?): Reminder? {
        if (minute < FIRST_CHECK_MIN || minute > LAST_CHECK_MIN + 30 || goalMl <= 0 || drunkMl >= goalMl) return null
        val sinceReminder = lastReminderMin?.let { minute - it } ?: Int.MAX_VALUE
        val behind = expectedMl(goalMl, minute) - drunkMl
        if (behind >= BEHIND_MIN_ML) {
            if (sinceReminder < BEHIND_REPEAT_MIN) return null
            val suggest = (ceil(behind / 50.0) * 50).toInt().coerceAtMost(MAX_SUGGEST_ML)
            return Reminder.Behind(drunkMl, goalMl, behind, suggest)
        }
        // Al passo: solo se è da tanto che non bevi (contando dall'inizio della giornata se oggi non hai ancora bevuto)
        val sinceDrink = minute - (lastDrinkMin ?: DAY_START_MIN)
        if (sinceDrink >= IDLE_AFTER_MIN && sinceReminder >= IDLE_AFTER_MIN) return Reminder.Idle(drunkMl, goalMl, sinceDrink)
        return null
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (enabled) schedule(context) else {
            alarms(context).cancel(checkIntent(context))
            dismiss(context)
        }
    }

    private fun alarms(context: Context) = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private fun checkIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, REQUEST_CHECK, Intent(context, WaterReminderReceiver::class.java).setAction(ACTION_CHECK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun addIntent(context: Context, kind: DrinkKinds.Kind, request: Int): PendingIntent = PendingIntent.getBroadcast(
        context, request,
        Intent(context, WaterReminderReceiver::class.java).setAction(ACTION_ADD).putExtra(EXTRA_KIND, kind.key),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /** Il prossimo controllo: allo scoccare dell'ora, dalle 10 alle 21; dopo le 21 si riparte domani alle 10. */
    internal fun nextCheck(now: LocalDateTime): LocalDateTime {
        val nextHour = now.toLocalDate().atTime(now.hour, 0).plusHours(1)
        val minute = nextHour.hour * 60
        return when {
            nextHour.toLocalDate() != now.toLocalDate() || minute > LAST_CHECK_MIN ->
                now.toLocalDate().plusDays(1).atTime(LocalTime.of(FIRST_CHECK_MIN / 60, 0))
            minute < FIRST_CHECK_MIN -> now.toLocalDate().atTime(LocalTime.of(FIRST_CHECK_MIN / 60, 0))
            else -> nextHour
        }
    }

    /** Programma il prossimo controllo (o lo annulla se i promemoria sono spenti). */
    fun schedule(context: Context) {
        val app = context.applicationContext
        if (!isEnabled(app)) { alarms(app).cancel(checkIntent(app)); return }
        val at = nextCheck(LocalDateTime.now()).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        // Inesatto di proposito (nessun permesso per le sveglie esatte): qualche minuto di ritardo va bene
        alarms(app).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, checkIntent(app))
    }

    private fun minuteOf(millis: Long): Int =
        java.time.Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalTime().let { it.hour * 60 + it.minute }

    /** Il controllo vero (fuori dal thread principale): legge acqua e obiettivo di oggi e, se serve, avvisa. */
    internal fun check(context: Context, now: Long = System.currentTimeMillis()) {
        val app = context.applicationContext
        if (!isEnabled(app)) return
        UserSettings.init(app)
        val today = DateUtils.today()
        // Solo per chi segna l'acqua: chi segna solo i caffè risulterebbe sempre a zero
        val water = UnicumDatabase.get(app).dao().drinksBetween(today.minusDays(6).toString(), today.toString())
            .filter { DrinkKinds.isWater(it.kind) }
        if (water.isEmpty()) return
        val day = runBlocking { DrinkData.history(app, 1, today) }.last()
        val lastDrink = water.filter { it.date == today.toString() }.maxOfOrNull { it.takenAt }
        val p = prefs(app)
        val lastReminder = p.getLong(KEY_LAST, 0L).takeIf { it > 0 && DateUtils.isToday(dateOf(it)) }
        val reminder = decide(minuteOf(now), day.goalMl, day.waterMl, lastDrink?.let(::minuteOf), lastReminder?.let(::minuteOf)) ?: return
        notify(app, reminder)
        p.edit().putLong(KEY_LAST, now).apply()
    }

    private fun dateOf(millis: Long): String =
        java.time.Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate().toString()

    private fun notify(context: Context, r: Reminder) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.areNotificationsEnabled()) return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, tr("Promemoria acqua"), NotificationManager.IMPORTANCE_DEFAULT))
        val (title, text) = when (r) {
            is Reminder.Behind -> tr("Bevi un po' d'acqua") to
                tr("Oggi %s su %s: per stare al passo con l'obiettivo bevi circa %s.", waterText(r.drunkMl), waterText(r.goalMl), waterText(r.suggestMl))
            is Reminder.Idle -> tr("Non bevi da %d ore", r.sinceMin / 60) to
                tr("Oggi %s su %s.", waterText(r.drunkMl), waterText(r.goalMl))
        }
        val glass = DrinkKinds.WATER_GLASS
        val bottle = DrinkKinds.WATER_BOTTLE
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(UnicumWidget.openAppIntent(context, NOTIFICATION_ID, null, from = "notifica-acqua"))
            .setAutoCancel(true)
            .addAction(0, "+ ${glass.ml} ml", addIntent(context, glass, 402))
            .addAction(0, "+ ${bottle.ml} ml", addIntent(context, bottle, 403))
            .build()
        nm.notify(NOTIFICATION_ID, n)
    }

    /** Toglie il promemoria (acqua appena registrata, dall'app o dalla notifica). */
    fun dismiss(context: Context) {
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIFICATION_ID)
    }

    /** Pulsante della notifica: registra l'acqua adesso, nel giorno di oggi. */
    internal fun addFromNotification(context: Context, kindKey: String) {
        UserSettings.init(context)   // le quantità cambiate dall'utente
        val kind = DrinkKinds.byKey(kindKey)?.takeIf { it.group == DrinkKinds.Group.WATER } ?: return
        val now = System.currentTimeMillis()
        runBlocking { DrinkData.insert(context, Drink(0, DateUtils.today().toString(), now, kind.key, kind.ml, 0f)) }
        dismiss(context)
        UnicumWidget.refresh(context)
    }

    internal fun log(e: Exception) = Log.e(TAG, "Promemoria acqua non riuscito", e)
}

/** Controllo dell'ora (e programmazione del successivo) e pulsanti "+ ml" della notifica. */
class WaterReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val result = goAsync()
        thread {
            try {
                when (intent.action) {
                    WaterReminders.ACTION_CHECK -> WaterReminders.check(app)
                    WaterReminders.ACTION_ADD -> intent.getStringExtra(WaterReminders.EXTRA_KIND)?.let { WaterReminders.addFromNotification(app, it) }
                }
            } catch (e: Exception) {
                WaterReminders.log(e)
            } finally {
                // Anche se il controllo fallisce, il prossimo resta programmato
                if (intent.action == WaterReminders.ACTION_CHECK) WaterReminders.schedule(app)
                result.finish()
            }
        }
    }
}
