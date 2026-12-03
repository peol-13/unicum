package io.github.peol13.unicum.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanEditsTest {
    private fun run(id: String, date: String, km: Int, sec: Int = km * 330) = WorkoutDetail(
        externalId = id, source = "s", date = date, type = "Corsa", exerciseType = 56,
        startMillis = 0, endMillis = sec * 1000L, movingSeconds = sec, distanceM = km * 1000.0
    )

    @Test
    fun laModificaDellAppVinceSoloSuiCampiCambiati() {
        val notion = PlannedRun("n1", "Facile 6 km", "2026-12-03", "Facile", "Da fare", km = 6.0, structure = "6 km facili")
        val edited = PlanEdit("n1", date = "2026-12-04", km = 8.0).applyTo(notion)
        assertEquals("2026-12-04", edited.date)
        assertEquals(8.0, edited.km!!, 0.0)
        // Il resto segue ancora Notion
        assertEquals("Facile", edited.kind)
        assertEquals("6 km facili", edited.structure)
        assertTrue(PlanEdit("n1", km = 8.0).changesContent)
        assertFalse(PlanEdit("n1", status = LocalPlan.STATUS_DONE).changesContent)
        assertTrue(PlanEdit("n1").isEmpty)
    }

    @Test
    fun abbinamentoCollegamentoPoiGiornoFattoPoiData() {
        val plan = listOf(
            // Collegata a mano a un allenamento di un altro giorno
            PlannedRun("a", "Lungo", "2026-12-01", "Lungo facile", null, workoutId = "w-sab"),
            // Anticipata: fatta il 2 invece del 3
            PlannedRun("b", "Intervalli", "2026-12-03", "Intervalli", null, doneOn = "2026-12-02"),
            // Nel suo giorno
            PlannedRun("c", "Facile", "2026-12-04", "Facile", null),
            // Saltata: non prende l'allenamento del suo giorno
            PlannedRun("d", "Facile", "2026-12-05", "Facile", LocalPlan.STATUS_SKIPPED)
        )
        val workouts = listOf(
            run("w-sab", "2026-11-29", 16),
            run("w-2", "2026-12-02", 7),
            run("w-4-risc", "2026-12-04", 2), run("w-4", "2026-12-04", 6),
            run("w-5", "2026-12-05", 5)
        )
        val m = PlanMatch.match(plan, workouts)
        assertEquals("w-sab", m["a"]!!.externalId)
        assertEquals("w-2", m["b"]!!.externalId)
        // Nello stesso giorno vince il più lungo (non il riscaldamento)
        assertEquals("w-4", m["c"]!!.externalId)
        assertNull(m["d"])
        assertEquals("b", PlanMatch.byWorkout(plan, m)["w-2"]!!.id)
    }

    @Test
    fun fattaSenzaOrologioContaSoloSeDettoNellApp() {
        val noWatch = PlannedRun("n1", "Facile", "2026-12-03", "Facile", LocalPlan.STATUS_DONE, km = 5.0, workoutId = PlanMatch.NO_WATCH)
        // "Completata" in Notion senza allenamento: l'allenamento può essere in un altro giorno, non si conta due volte
        val notionDone = PlannedRun("n2", "Facile", "2026-12-04", "Facile", LocalPlan.STATUS_DONE, km = 5.0)
        val m = emptyMap<String, WorkoutDetail>()
        assertTrue(PlanMatch.isNoWatch(noWatch, m))
        assertFalse(PlanMatch.isNoWatch(notionDone, m))
        assertTrue(PlanMatch.isDone(notionDone, m))
    }
}
