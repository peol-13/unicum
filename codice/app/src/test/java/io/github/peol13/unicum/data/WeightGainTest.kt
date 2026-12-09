package io.github.peol13.unicum.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class WeightGainTest {
    /** Deficit obiettivo negativo = surplus: l'obiettivo calorico sale e i giorni in surplus sono quelli buoni. */
    @Test fun surplusGoalRaisesIntakeAndFlipsTheColors() {
        val keep = UserSettings.estimateIntakeGoal(1600, ActivityLevel.LEGGERO, 0, male = true)
        assertEquals(keep + 300, UserSettings.estimateIntakeGoal(1600, ActivityLevel.LEGGERO, -300, male = true))
        assertEquals(400, DayEnergy.toward(-400, -300))
        assertEquals(400, DayEnergy.toward(400, 500))

        val day = LocalDate.parse("2026-12-07")
        fun level(deficit: Int) = DiaryMonth.level(
            DiaryDay(day, isToday = false, isFuture = false, deficitKcal = deficit, sleepMinutes = null, readiness = null, trained = false), DiaryColorMode.CALORIE, -300
        )
        assertEquals(DiaryLevel.GOOD, level(-350))
        assertEquals(DiaryLevel.MID, level(-100))
        assertEquals(DiaryLevel.LOW, level(200))
    }
}
