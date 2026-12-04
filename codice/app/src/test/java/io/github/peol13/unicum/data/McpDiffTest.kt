package io.github.peol13.unicum.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpDiffTest {
    private fun snap(text: String): JsonObject = Json.parseToJsonElement(text) as JsonObject

    private val base = snap(
        """{"schema":1,"profile":{"eta":21},"plan":{"runs":[]},
           "days":[{"date":"2026-12-01","k":1},{"date":"2026-12-02","k":2}],
           "workouts":[{"id":"a","date":"2026-12-01","km":5},{"id":"b","date":"2026-12-02","km":8}]}"""
    )

    private fun ids(o: JsonObject, key: String, field: String) =
        (o[key] as JsonArray).map { (it as JsonObject)[field]!!.jsonPrimitive.content }

    private fun strings(o: JsonObject, key: String) = (o[key] as JsonArray).map { it.jsonPrimitive.content }

    @Test
    fun primo_invio_manda_tutto() {
        val r = McpDiff.diff(base, "2026-11-01", emptyMap())
        assertEquals(listOf("2026-12-01", "2026-12-02"), ids(r.snapshot, "days", "date"))
        assertEquals(listOf("a", "b"), ids(r.snapshot, "workouts", "id"))
        assertTrue(r.snapshot.containsKey("profile"))
        assertEquals(6, r.sent.size)
    }

    @Test
    fun niente_cambiato_niente_da_mandare() {
        val first = McpDiff.diff(base, "2026-11-01", emptyMap())
        val r = McpDiff.diff(base, "2026-11-01", first.sent)
        assertEquals(0, r.days)
        assertEquals(0, r.workouts)
        assertFalse(r.snapshot.containsKey("profile"))
        assertFalse(r.snapshot.containsKey("plan"))
        assertEquals(first.sent, r.sent)
    }

    @Test
    fun manda_solo_il_giorno_cambiato_e_le_cancellazioni() {
        val first = McpDiff.diff(base, "2026-11-01", emptyMap())
        val changed = snap(
            """{"schema":1,"profile":{"eta":22},"plan":{"runs":[]},
               "days":[{"date":"2026-12-02","k":3}],
               "workouts":[{"id":"b","date":"2026-12-02","km":8}]}"""
        )
        val r = McpDiff.diff(changed, "2026-11-01", first.sent)
        assertEquals(listOf("2026-12-02"), ids(r.snapshot, "days", "date"))
        assertEquals(listOf("2026-12-01"), strings(r.snapshot, "deletedDays"))
        assertEquals(listOf("a"), strings(r.snapshot, "deletedWorkouts"))
        assertTrue(r.snapshot.containsKey("profile"))
        assertFalse(r.snapshot.containsKey("plan"))
        assertFalse(r.sent.containsKey("d:2026-12-01"))
    }

    @Test
    fun i_giorni_fuori_dalla_copia_non_sono_cancellati() {
        val first = McpDiff.diff(base, "2026-11-01", emptyMap())
        // Copia breve (dal 2/12): l'1/12 non è stato guardato, non va cancellato
        val recent = snap("""{"schema":1,"days":[{"date":"2026-12-02","k":2}],"workouts":[{"id":"b","date":"2026-12-02","km":8}]}""")
        val r = McpDiff.diff(recent, "2026-12-02", first.sent)
        assertTrue(strings(r.snapshot, "deletedDays").isEmpty())
        assertTrue(strings(r.snapshot, "deletedWorkouts").isEmpty())
        assertTrue(r.sent.containsKey("d:2026-12-01"))
    }

    @Test
    fun allenamento_spostato_di_giorno_non_si_cancella() {
        val first = McpDiff.diff(base, "2026-11-01", emptyMap())
        val moved = snap(
            """{"schema":1,"days":[],"workouts":[{"id":"a","date":"2026-12-03","km":5},{"id":"b","date":"2026-12-02","km":8}]}"""
        )
        val r = McpDiff.diff(moved, "2026-11-01", first.sent)
        assertEquals(listOf("a"), ids(r.snapshot, "workouts", "id"))
        assertTrue(strings(r.snapshot, "deletedWorkouts").isEmpty())
    }
}
