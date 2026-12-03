package io.github.peol13.unicum.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class DiaryMonthTest {

    private fun day(
        deficit: Int? = null, sleep: Int? = null, ready: Int? = null, future: Boolean = false
    ) = DiaryDay(LocalDate.of(2026, 12, 3), isToday = false, isFuture = future, deficitKcal = deficit, sleepMinutes = sleep, readiness = ready, trained = false)

    @Test
    fun gridStartsOnMondayAndFillsWeeks() {
        // Dicembre 2026 inizia di martedì: una casella vuota prima, 31 giorni, poi vuote fino a domenica
        val cells = DiaryMonth.grid(YearMonth.of(2026, 12))
        assertEquals(35, cells.size)
        assertNull(cells[0])
        assertEquals(LocalDate.of(2026, 12, 1), cells[1])
        assertEquals(LocalDate.of(2026, 12, 31), cells[31])
        assertNull(cells[34])
        // Febbraio 2027 inizia di lunedì e ha 28 giorni: quattro settimane esatte
        assertEquals(28, DiaryMonth.grid(YearMonth.of(2027, 2)).size)
    }

    @Test
    fun caloriesFollowTheStatsColours() {
        assertEquals(DiaryLevel.GOOD, DiaryMonth.level(day(deficit = 500), DiaryColorMode.CALORIE, 400))
        assertEquals(DiaryLevel.MID, DiaryMonth.level(day(deficit = 100), DiaryColorMode.CALORIE, 400))
        assertEquals(DiaryLevel.LOW, DiaryMonth.level(day(deficit = -50), DiaryColorMode.CALORIE, 400))
        assertEquals(DiaryLevel.NONE, DiaryMonth.level(day(), DiaryColorMode.CALORIE, 400))
    }

    @Test
    fun sleepAndReadinessThresholds() {
        assertEquals(DiaryLevel.GOOD, DiaryMonth.level(day(sleep = 7 * 60), DiaryColorMode.SONNO, 0))
        assertEquals(DiaryLevel.MID, DiaryMonth.level(day(sleep = 6 * 60 + 30), DiaryColorMode.SONNO, 0))
        assertEquals(DiaryLevel.LOW, DiaryMonth.level(day(sleep = 5 * 60), DiaryColorMode.SONNO, 0))
        assertEquals(DiaryLevel.GOOD, DiaryMonth.level(day(ready = 70), DiaryColorMode.PRONTEZZA, 0))
        assertEquals(DiaryLevel.MID, DiaryMonth.level(day(ready = 55), DiaryColorMode.PRONTEZZA, 0))
        assertEquals(DiaryLevel.LOW, DiaryMonth.level(day(ready = 30), DiaryColorMode.PRONTEZZA, 0))
        assertEquals(DiaryLevel.NONE, DiaryMonth.level(day(sleep = 480, future = true), DiaryColorMode.SONNO, 0))
    }
}
