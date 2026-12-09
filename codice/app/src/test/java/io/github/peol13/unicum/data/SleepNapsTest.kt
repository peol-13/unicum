package io.github.peol13.unicum.data

import io.github.peol13.unicum.data.db.SleepEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepNapsTest {

    private val h = 3_600_000L
    private val ring = "com.ultrahuman.android"
    private val samsung = "com.sec.android.app.shealth"

    /** Una sessione dalle [from] alle [to] (ore del giorno, anche negative = giorno prima). */
    private fun session(id: String, from: Double, to: Double, source: String = ring) = SleepEntity(
        date = "2026-12-08", startMillis = (from * h).toLong(), endMillis = (to * h).toLong(),
        durationMinutes = ((to - from) * 60).toInt(), deepMinutes = 0, remMinutes = 0, lightMinutes = 0,
        awakeMinutes = 0, source = source, externalId = id
    )

    @Test
    fun napIsSeparateFromTheNight() {
        val night = session("n", -0.5, 7.5)
        val nap = session("p", 14.0, 14.5)
        val all = listOf(nap, night)
        assertEquals("n", UnicumRepository.pickNight(all).externalId)
        val naps = UnicumRepository.pickNaps(night, all)
        assertEquals(1, naps.size)
        assertEquals(30, naps.single().minutes)
    }

    @Test
    fun napOfThePreferredSourceDoesNotReplaceTheNight() {
        // Anello tolto di notte: la notte c'è solo da Samsung, il pisolino dall'anello (fonte preferita)
        val night = session("n", -1.0, 6.5, samsung)
        val nap = session("p", 15.0, 16.0, ring)
        val all = listOf(nap, night)
        val picked = UnicumRepository.pickNight(all)
        assertEquals("n", picked.externalId)
        assertEquals(listOf(15 * h), UnicumRepository.pickNaps(picked, all).map { it.startMillis })
    }

    @Test
    fun sameNightFromTwoAppsKeepsThePreferredAndNoFakeNap() {
        val ringNight = session("r", 0.0, 7.0, ring)
        val watchNight = session("w", -0.2, 7.3, samsung)
        val all = listOf(watchNight, ringNight)
        val picked = UnicumRepository.pickNight(all)
        assertEquals("r", picked.externalId)
        assertTrue(UnicumRepository.pickNaps(picked, all).isEmpty())
    }

    @Test
    fun sameNapFromTwoAppsCountsOnceAndLongSessionsAreNotNaps() {
        val night = session("n", 0.0, 7.0)
        val all = listOf(
            night,
            session("p1", 14.0, 14.5, samsung), session("p2", 14.05, 14.45, ring),  // stesso pisolino
            session("long", 10.0, 15.0 + 0.5, samsung)                               // 5,5 h: non è un pisolino
        )
        val naps = UnicumRepository.pickNaps(night, all)
        assertEquals(listOf(ring), naps.map { it.source })
    }
}
