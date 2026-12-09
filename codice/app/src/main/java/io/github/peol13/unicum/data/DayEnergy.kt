package io.github.peol13.unicum.data

import io.github.peol13.unicum.i18n.I18n

import java.time.LocalDate

/**
 * Calcoli dell'energia di una giornata, in un punto solo per Home, Diario e Statistiche.
 * Deficit = calorie bruciate − calorie assunte (negativo = surplus).
 * Il deficit obiettivo è negativo per chi vuole prendere peso (surplus voluto).
 */
object DayEnergy {

    /**
     * Calorie bruciate oltre il metabolismo basale: movimento e allenamenti.
     * Le calorie attive di Health Connect comprendono già gli allenamenti importati,
     * quindi si prende il maggiore dei due e si aggiungono solo gli allenamenti manuali.
     */
    fun extraBurn(activeKcalHealthConnect: Double?, importedWorkoutKcal: Int, manualWorkoutKcal: Int): Int =
        maxOf(activeKcalHealthConnect?.toInt() ?: 0, importedWorkoutKcal) + manualWorkoutKcal

    fun deficit(eatenKcal: Int, restingBurnKcal: Int, extraBurnKcal: Int): Int =
        restingBurnKcal + extraBurnKcal - eatenKcal

    /** Calorie ancora assumibili oggi: l'obiettivo è fisso, l'attività fisica non lo cambia. */
    fun remaining(goalKcal: Int, eatenKcal: Int): Int = goalKcal - eatenKcal

    /** Circa 7.700 kcal di deficit equivalgono a 1 kg di grasso corporeo (stima indicativa). */
    const val KCAL_PER_KG = 7700.0

    /** true se l'obiettivo è un surplus (prendere peso). */
    fun gaining(goalDeficit: Int): Boolean = goalDeficit < 0

    /**
     * Quanto il bilancio va nella direzione dell'obiettivo: il deficit per chi dimagrisce o mantiene, il surplus
     * per chi vuole prendere peso. Obiettivo raggiunto quando è almeno |[goalDeficit]| (e non negativo).
     */
    fun toward(deficit: Int, goalDeficit: Int): Int = if (gaining(goalDeficit)) -deficit else deficit

    /** Variazione di peso stimata da un deficit totale: negativa = peso perso. */
    fun weightChangeKg(totalDeficitKcal: Int): Double = -totalDeficitKcal / KCAL_PER_KG

    /** "−0,4 kg", "+0,2 kg"; sotto i 100 g due decimali, così piccole variazioni non sembrano zero. */
    fun weightChangeText(kg: Double): String {
        val v = Units.weightValue(kg)
        val sign = if (v < 0) "−" else "+"
        val abs = kotlin.math.abs(v)
        return sign + String.format(I18n.locale, if (abs < 0.1) "%.2f" else "%.1f", abs) + " " + Units.weightUnit()
    }
}

/** Un giorno della settimana mostrata nelle Statistiche. I valori null significano "nessun dato". */
data class WeekDay(
    val date: LocalDate,
    val isToday: Boolean,
    val isFuture: Boolean,
    val eatenKcal: Int,
    val activityMinutes: Int,
    val workouts: Int,
    /** Deficit del giorno; null se non ci sono pasti registrati o il giorno non è ancora arrivato. */
    val deficitKcal: Int?,
    /** Minuti dormiti nella notte che finisce in questo giorno. */
    val sleepMinutes: Int?,
    /** Inizio e fine di quella notte (millisecondi), per gli orari del sonno. */
    val sleepStartMillis: Long? = null,
    val sleepEndMillis: Long? = null,
    /** HRV notturna (ms) del giorno. */
    val hrv: Double? = null,
    /** Temperatura notturna (°C) del giorno; se la fonte dà solo lo scarto dalla base, vedi [tempIsDelta]. */
    val nightTemp: Double? = null,
    val tempIsDelta: Boolean = false,
    val steps: Int? = null
)
