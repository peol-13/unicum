package io.github.peol13.unicum.data

import android.content.Context
import java.time.LocalDate
import java.time.YearMonth

/** Che cosa colora i giorni del calendario del Diario. */
enum class DiaryColorMode { CALORIE, SONNO, PRONTEZZA, CICLO }

/** Colore di un giorno: buono, a metà, basso, oppure nessun dato. */
enum class DiaryLevel { GOOD, MID, LOW, NONE }

/** Un giorno del calendario del Diario. */
data class DiaryDay(
    val date: LocalDate,
    val isToday: Boolean,
    val isFuture: Boolean,
    /** null = nessun pasto registrato (come nelle Statistiche). */
    val deficitKcal: Int?,
    val sleepMinutes: Int?,
    /** Prontezza al risveglio di quel giorno (0–100); null se manca la notte o la sua HRV. */
    val readiness: Int?,
    /** C'è un allenamento vero (con i dettagli da Health Connect o scritto a mano), non una camminata automatica. */
    val trained: Boolean
)

/**
 * Il mese del calendario del Diario: griglia e colori dei giorni (logica pura, con test) e caricamento dal database.
 * Soglie: calorie come le barre delle Statistiche (obiettivo raggiunto / deficit / surplus); sonno 7 h e 6 h;
 * prontezza 70 ("Pronto") e 50 (sotto è "Leggero" o "Riposo").
 */
object DiaryMonth {
    const val SLEEP_GOOD_MIN = 7 * 60
    const val SLEEP_MID_MIN = 6 * 60
    const val READY_GOOD = 70
    const val READY_MID = 50

    fun days(month: YearMonth): List<LocalDate> = (1..month.lengthOfMonth()).map { month.atDay(it) }

    /** Celle della griglia da lunedì a domenica: null = casella vuota prima del primo o dopo l'ultimo giorno. */
    fun grid(month: YearMonth): List<LocalDate?> {
        val lead = month.atDay(1).dayOfWeek.value - 1
        val cells = List<LocalDate?>(lead) { null } + days(month)
        return cells + List((7 - cells.size % 7) % 7) { null }
    }

    fun level(day: DiaryDay, mode: DiaryColorMode, goalDeficit: Int): DiaryLevel {
        if (day.isFuture) return DiaryLevel.NONE
        return when (mode) {
            DiaryColorMode.CALORIE -> day.deficitKcal?.let { v ->
                val t = DayEnergy.toward(v, goalDeficit)
                when {
                    t >= kotlin.math.abs(goalDeficit) && t >= 0 -> DiaryLevel.GOOD
                    t >= 0 -> DiaryLevel.MID
                    else -> DiaryLevel.LOW
                }
            }
            DiaryColorMode.SONNO -> day.sleepMinutes?.let { m ->
                when {
                    m >= SLEEP_GOOD_MIN -> DiaryLevel.GOOD
                    m >= SLEEP_MID_MIN -> DiaryLevel.MID
                    else -> DiaryLevel.LOW
                }
            }
            DiaryColorMode.PRONTEZZA -> day.readiness?.let { r ->
                when {
                    r >= READY_GOOD -> DiaryLevel.GOOD
                    r >= READY_MID -> DiaryLevel.MID
                    else -> DiaryLevel.LOW
                }
            }
            // Il ciclo colora le caselle a parte (vedi DiaryCalendar): qui nessun livello
            DiaryColorMode.CICLO -> null
        } ?: DiaryLevel.NONE
    }

    /** I giorni del mese con deficit, sonno, prontezza e allenamenti. */
    suspend fun load(context: Context, month: YearMonth): List<DiaryDay> {
        val days = days(month)
        val stats = UnicumRepository.loadDays(context, days)
        // 15 giorni prima del mese: la prontezza confronta l'HRV con le notti dei 14 giorni precedenti
        val health = UnicumRepository.loadHealth(context, days.size + 15, days.last().toString())
        val hrv = health.metrics[MetricType.HRV_NIGHT].orEmpty().mapKeys { LocalDate.parse(it.key) }
        val nights = health.sleep.associateBy { LocalDate.parse(it.date) }
        val trained = UnicumRepository.trainedDays(context, days.first().toString(), days.last().toString())
        return stats.map { d ->
            DiaryDay(
                date = d.date,
                isToday = d.isToday,
                isFuture = d.isFuture,
                deficitKcal = d.deficitKcal,
                sleepMinutes = d.sleepMinutes,
                readiness = if (d.isFuture) null else Readiness.compute(d.date, hrv, nights)?.score,
                trained = d.date.toString() in trained
            )
        }
    }
}
