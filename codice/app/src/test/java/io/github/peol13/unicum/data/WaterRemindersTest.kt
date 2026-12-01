package io.github.peol13.unicum.data

import io.github.peol13.unicum.data.WaterReminders.Reminder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class WaterRemindersTest {
    private fun at(h: Int, m: Int = 0) = h * 60 + m

    @Test
    fun ritmoAtteso_dalle8alle21() {
        assertEquals(0, WaterReminders.expectedMl(2600, at(8)))
        assertEquals(1300, WaterReminders.expectedMl(2600, at(14, 30)))
        assertEquals(2600, WaterReminders.expectedMl(2600, at(21)))
        assertEquals(2600, WaterReminders.expectedMl(2600, at(23)))
    }

    @Test
    fun indietro_suggerisceQuantoBere_alMassimoMezzoLitro() {
        // Alle 14:30 con 2,6 L di obiettivo si "dovrebbe" essere a 1,3 L: con 1 L mancano 300 ml
        val r = WaterReminders.decide(at(14, 30), 2600, 1000, lastDrinkMin = at(13), lastReminderMin = null)
        assertEquals(Reminder.Behind(1000, 2600, 300, 300), r)
        // Molto indietro: si propone mezzo litro, non tutto il ritardo
        val far = WaterReminders.decide(at(18), 2600, 200, at(9), null) as Reminder.Behind
        assertEquals(500, far.suggestMl)
    }

    @Test
    fun indietro_nonRipeteEntroDueOre() {
        assertNull(WaterReminders.decide(at(15), 2600, 500, at(9), lastReminderMin = at(14)))
        assertTrue(WaterReminders.decide(at(16), 2600, 500, at(9), lastReminderMin = at(14)) is Reminder.Behind)
    }

    @Test
    fun alPasso_soloSeNonBeviDaTreOre() {
        // 14:00, a ritmo (1,2 L su 2,6 L): bevuto alle 13 → niente
        assertNull(WaterReminders.decide(at(14), 2600, 1200, at(13), null))
        // Ultima acqua alle 11 → promemoria leggero
        assertEquals(Reminder.Idle(1200, 2600, 180), WaterReminders.decide(at(14), 2600, 1200, at(11), null))
        // Ma non se il promemoria è arrivato da poco
        assertNull(WaterReminders.decide(at(14), 2600, 1200, at(11), lastReminderMin = at(12)))
    }

    @Test
    fun niente_fuoriOrario_oObiettivoRaggiunto() {
        assertNull(WaterReminders.decide(at(9), 2600, 0, null, null))
        assertNull(WaterReminders.decide(at(22), 2600, 0, null, null))
        assertNull(WaterReminders.decide(at(18), 2600, 2600, at(17), null))
        assertNull(WaterReminders.decide(at(18), 0, 0, null, null))
    }

    @Test
    fun prossimoControllo_ogniOraDalle10alle21() {
        val d = LocalDateTime.of(2026, 11, 30, 0, 0)
        assertEquals(d.withHour(10), WaterReminders.nextCheck(d.withHour(7).withMinute(15)))
        assertEquals(d.withHour(14), WaterReminders.nextCheck(d.withHour(13).withMinute(5)))
        assertEquals(d.withHour(21), WaterReminders.nextCheck(d.withHour(20).withMinute(59)))
        assertEquals(d.plusDays(1).withHour(10), WaterReminders.nextCheck(d.withHour(21).withMinute(1)))
        assertEquals(d.plusDays(1).withHour(10), WaterReminders.nextCheck(d.withHour(23).withMinute(30)))
    }
}
