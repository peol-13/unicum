package io.github.peol13.unicum.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class StrengthStatsTest {

    private val today = LocalDate.of(2026, 11, 19)   // giovedì

    private fun gym(date: String, minutes: Int, kcal: Double?, hr: Int?) = WorkoutDetail(
        externalId = date, source = "s", date = date, type = Sport.GYM_WORKOUT, exerciseType = 70,
        startMillis = 0, endMillis = minutes * 60_000L, movingSeconds = minutes * 60, kcal = kcal, avgHr = hr
    )

    @Test
    fun periodsAndTotals() {
        val list = listOf(gym("2026-11-18", 60, 300.0, 120), gym("2026-11-16", 30, 150.0, 90), gym("2026-11-10", 45, null, null), gym("2026-10-30", 40, 200.0, 100))
        val week = StrengthStats.totals(StrengthStats.inPeriod(list, RunStats.Period.WEEK, today))
        assertEquals(2, week.count)
        assertEquals(90 * 60, week.seconds)
        assertEquals(450, week.kcal)
        assertEquals("pesata sulla durata", 110, week.avgHr)
        assertEquals(3, StrengthStats.inPeriod(list, RunStats.Period.MONTH, today).size)
        assertEquals(4, StrengthStats.totals(StrengthStats.inPeriod(list, RunStats.Period.ALL, today)).count)
        val empty = StrengthStats.totals(emptyList())
        assertNull(empty.kcal)
        assertNull(empty.avgHr)
    }

    @Test
    fun adherenceCountsOnlyStrengthSessions() {
        fun planned(id: String, date: String, sport: Sport, status: String = "Da fare") =
            PlannedRun(id, id, date, null, status, sport = sport.key.takeIf { sport != Sport.RUN })
        val plan = listOf(
            planned("a", "2026-11-17", Sport.WEIGHTS),
            planned("b", "2026-11-12", Sport.BODYWEIGHT, status = "Completata"),
            planned("c", "2026-11-10", Sport.WEIGHTS),
            planned("corsa", "2026-11-17", Sport.RUN),
            planned("futura", "2026-11-21", Sport.WEIGHTS)
        )
        val done = PlanMatch.match(plan, listOf(gym("2026-11-17", 50, null, null)))
        assertEquals(2 to 3, StrengthStats.adherence(plan, done, today))
        assertNull(StrengthStats.adherence(plan.filter { it.sportKind == Sport.RUN }, done, today))
    }

    @Test
    fun loadProgressPerExercise() {
        val w = listOf(gym("2026-11-18", 60, null, null), gym("2026-11-10", 60, null, null), gym("2026-11-03", 60, null, null))
        val ex = mapOf(
            "2026-11-03" to listOf(Exercise("Panca piana", 4, "8", kg = 55.0), Exercise("Squat", 3, "10", kg = 70.0), Exercise("Trazioni", 3, "max")),
            "2026-11-10" to listOf(Exercise("panca  piana", 4, "8", kg = 57.5), Exercise("Panca piana", 1, "5", kg = 60.0)),
            "2026-11-18" to listOf(Exercise("Panca Piana", 4, "8", kg = 60.0), Exercise("Squat", 3, "10", kg = 75.0))
        )
        val loads = StrengthStats.loadProgress(w, ex)
        assertEquals(listOf("Panca Piana", "Squat"), loads.map { it.name })
        val panca = loads.first()
        assertEquals("il più alto di ogni seduta, in ordine di data", listOf(55.0, 60.0, 60.0), panca.points.map { it.kg })
        assertEquals(5.0, panca.last - panca.first, 1e-9)
        assertEquals("corpo libero senza kg escluso; una seduta sola non basta", 2, loads.size)
        assertEquals(1, StrengthStats.loadProgress(w, ex, minSessions = 3).size)
    }
}
