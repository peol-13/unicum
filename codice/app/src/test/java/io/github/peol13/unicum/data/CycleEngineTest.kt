package io.github.peol13.unicum.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CycleEngineTest {
    private fun d(s: String) = LocalDate.parse(s)

    private fun data(vararg periods: Pair<String, String?>, settings: CycleSettings = CycleSettings()) =
        CycleData(settings, periods.map { CyclePeriod(it.first, it.second) })

    @Test
    fun durataMediaDaiCicliSegnatiAltrimentiQuellaDetta() {
        val today = d("2026-12-04")
        val none = CycleEngine.forecast(data(settings = CycleSettings(cycleDays = 30)), today)
        assertFalse(none.hasData)
        assertEquals(30, none.stats.cycleLength)

        // Cicli di 28, 30 e 29 giorni → 29; mestruazioni di 5, 4 e 6 giorni → 5
        val three = data(
            "2026-08-10" to "2026-08-14", "2026-09-07" to "2026-09-10", "2026-10-07" to "2026-10-12",
            "2026-11-05" to "2026-11-09"
        )
        val f = CycleEngine.forecast(three, today)
        assertEquals(listOf(28, 30, 29), f.stats.lengths)
        assertEquals(29, f.stats.cycleLength)
        assertEquals(5, f.stats.periodLength)
        assertEquals(2, f.stats.variation)
        assertEquals(true, f.stats.regular)
        assertTrue(f.stats.fromHistory)
        // Prossimo: 5/11 + 29 = 4/12, cioè oggi
        assertEquals(d("2026-12-04"), f.nextStart)
        assertEquals(0, f.daysToNext)
        assertEquals(0, f.lateDays)
    }

    @Test
    fun unSaltoTroppoLungoNonEUnCiclo() {
        // Tra luglio e novembre mancano cicli segnati: 120 giorni non entrano nella media
        val f = CycleEngine.forecast(data("2026-07-08" to "2026-07-12", "2026-11-05" to "2026-11-09"), d("2026-11-20"))
        assertTrue(f.stats.lengths.isEmpty())
        assertEquals(28, f.stats.cycleLength)
        // Un giorno di settembre, dentro il salto ma oltre la durata media: fase non stimata
        val sept = CycleEngine.day(d("2026-09-20"), CycleData(periods = listOf(CyclePeriod("2026-07-08", "2026-07-12"), CyclePeriod("2026-11-05", "2026-11-09"))), f.periods, f.stats, d("2026-11-20"))
        assertEquals(CyclePhase.UNKNOWN, sept.phase)
    }

    @Test
    fun fasiDiUnCicloDi28Giorni() {
        val today = d("2026-12-20")
        val c = data("2026-11-01" to "2026-11-05", "2026-11-29" to "2026-12-03")
        val f = CycleEngine.forecast(c, today)
        fun phase(s: String) = CycleEngine.day(d(s), c, f.periods, f.stats, today)
        assertEquals(CyclePhase.MENSTRUAL, phase("2026-11-03").phase)
        assertEquals(CyclePhase.FOLLICULAR, phase("2026-11-06").phase)
        // Ovulazione al giorno 14 (28 − 14), finestra fertile dal giorno 9 al 15
        assertEquals(CyclePhase.FERTILE, phase("2026-11-09").phase)
        assertTrue(phase("2026-11-14").isOvulation)
        assertEquals(CyclePhase.FERTILE, phase("2026-11-15").phase)
        assertEquals(CyclePhase.LUTEAL, phase("2026-11-16").phase)
        assertEquals(28, phase("2026-11-28").cycleDay)
        // Giorno passato non segnato come mestruazioni: non lo è anche se cade nei primi giorni
        assertFalse(phase("2026-12-04").isPeriod)
    }

    @Test
    fun cicloInCorsoEFinitoADurataTipica() {
        val c = data("2026-12-02" to null)
        val inCorso = CycleEngine.forecast(c, d("2026-12-04"))
        val p = inCorso.currentPeriod!!
        assertTrue(p.ongoing)
        assertEquals(d("2026-12-04"), p.end)
        assertEquals(d("2026-12-06"), p.expectedEnd)
        assertEquals(CyclePhase.MENSTRUAL, inCorso.today.phase)
        assertEquals(3, inCorso.today.cycleDay)
        // Domani è mestruazione prevista
        val tomorrow = CycleEngine.day(d("2026-12-05"), c, inCorso.periods, inCorso.stats, d("2026-12-04"))
        assertTrue(tomorrow.isPeriod)
        assertTrue(tomorrow.predicted)

        // Passata la durata tipica senza "è finito": chiuso a 5 giorni
        val dopo = CycleEngine.forecast(c, d("2026-12-10"))
        assertNull(dopo.currentPeriod)
        assertEquals(d("2026-12-06"), dopo.periods.single().end)
        assertTrue(dopo.periods.single().endEstimated)
    }

    @Test
    fun ritardoEPrevisioniDopo() {
        val c = data("2026-10-01" to "2026-10-05", "2026-10-29" to "2026-11-02")
        val f = CycleEngine.forecast(c, d("2026-11-30"))
        // Atteso il 26/11: 4 giorni di ritardo, nessuna data prevista
        assertEquals(4, f.lateDays)
        assertNull(f.nextStart)
        assertEquals(CyclePhase.LUTEAL, f.today.phase)
        assertEquals(33, f.today.cycleDay)
        // Domani potrebbe arrivare: è il primo giorno previsto
        val tomorrow = CycleEngine.day(d("2026-12-01"), c, f.periods, f.stats, d("2026-11-30"))
        assertEquals(1, tomorrow.cycleDay)
        assertTrue(tomorrow.isPeriod)
    }

    @Test
    fun ovulazioneEFinestraFertileDelCicloAttuale() {
        val c = data("2026-11-25" to "2026-11-29")
        val f = CycleEngine.forecast(c, d("2026-12-01"))
        assertEquals(d("2026-12-08"), f.ovulation)
        assertEquals(d("2026-12-03"), f.fertileStart)
        assertEquals(d("2026-12-09"), f.fertileEnd)
        // Passata l'ovulazione: si mostra quella del ciclo dopo
        val later = CycleEngine.forecast(c, d("2026-12-15"))
        assertEquals(d("2026-12-23").plusDays(13), later.ovulation)
    }

    @Test
    fun pillolaConPausa() {
        val s = CycleSettings(contraception = "PILL", pillStart = "2026-11-01", pillActive = 21, pillPause = 7)
        val c = CycleData(s)
        val f = CycleEngine.forecast(c, d("2026-11-10"))
        assertEquals(CyclePhase.PILL_ACTIVE, f.today.phase)
        assertEquals(10, f.today.cycleDay)
        assertEquals(28, f.today.cycleLength)
        // Pausa dal 22/11: sanguinamento previsto dal 24 per 4 giorni
        assertEquals(d("2026-11-24"), f.nextStart)
        assertEquals(d("2026-11-27"), f.nextEnd)
        assertNull(f.ovulation)
        val pause = CycleEngine.day(d("2026-11-23"), c, f.periods, f.stats, d("2026-11-10"))
        assertEquals(CyclePhase.PILL_BREAK, pause.phase)
        // Confezione dopo: di nuovo attiva
        assertEquals(CyclePhase.PILL_ACTIVE, CycleEngine.day(d("2026-11-29"), c, f.periods, f.stats, d("2026-11-10")).phase)
    }

    @Test
    fun pillolaLaDurataDelSanguinamentoVieneDaQuelliSegnati() {
        val s = CycleSettings(contraception = "PILL", pillStart = "2026-10-01", pillActive = 24, pillPause = 4)
        val c = CycleData(s, listOf(CyclePeriod("2026-10-26", "2026-10-28"), CyclePeriod("2026-11-23", "2026-11-25")))
        val f = CycleEngine.forecast(c, d("2026-12-01"))
        assertEquals(3, CycleEngine.pillBleedDays(c, f.periods))
        // Confezioni di 28 giorni dal 1/10: la terza va in pausa il 20/12, sanguinamento dal 22/12 al 24/12
        assertEquals(d("2026-12-22"), f.nextStart)
        assertEquals(d("2026-12-24"), f.nextEnd)
    }

    @Test
    fun pillolaSenzaPausaPrevedeSoloSeCeLaPausa() {
        val s = CycleSettings(contraception = "PILL_CONTINUOUS", pillStart = "2026-09-01")
        val f = CycleEngine.forecast(CycleData(s), d("2026-12-04"))
        assertNull(f.nextStart)
        assertEquals(CyclePhase.PILL_ACTIVE, f.today.phase)
        val withPause = CycleData(s.copy(pauseFrom = "2026-12-20"))
        val g = CycleEngine.forecast(withPause, d("2026-12-04"))
        assertEquals(d("2026-12-22"), g.nextStart)
        assertEquals(18, g.daysToNext)
        assertEquals(CyclePhase.PILL_BREAK, CycleEngine.day(d("2026-12-21"), withPause, g.periods, g.stats, d("2026-12-04")).phase)
    }

    @Test
    fun segnareETogliereGiorni() {
        val today = d("2026-12-10")
        var c = CycleData()
        // Primo giorno: ciclo nuovo senza fine
        c = CycleEngine.markDay(c, d("2026-12-01"), today)
        assertEquals(listOf(CyclePeriod("2026-12-01", null)), c.periods)
        // Un giorno poco dopo la fine tipica (5/12): allunga il ciclo
        c = CycleEngine.markDay(c, d("2026-12-07"), today)
        assertEquals(listOf(CyclePeriod("2026-12-01", "2026-12-07")), c.periods)
        // Togliendo l'ultimo giorno si accorcia
        c = CycleEngine.unmarkDay(c, d("2026-12-07"), today)
        assertEquals(listOf(CyclePeriod("2026-12-01", "2026-12-06")), c.periods)
        // Un giorno lontano: ciclo nuovo
        c = CycleEngine.markDay(c, d("2026-11-03"), today)
        assertEquals(2, c.periods.size)
        assertEquals("2026-11-03", c.periods.first().start)
        // Togliendo il primo giorno di un ciclo di un giorno solo il ciclo sparisce
        val single = CycleData(periods = listOf(CyclePeriod("2026-11-03", "2026-11-03")))
        assertTrue(CycleEngine.unmarkDay(single, d("2026-11-03"), today).periods.isEmpty())
        // Niente giorni futuri
        assertEquals(c, CycleEngine.markDay(c, d("2026-12-11"), today))
    }

    @Test
    fun unGiornoTraDueCicliLiUnisce() {
        val today = d("2026-12-10")
        val c = CycleData(periods = listOf(CyclePeriod("2026-12-01", "2026-12-02"), CyclePeriod("2026-12-05", "2026-12-06")))
        val merged = CycleEngine.markDay(c, d("2026-12-03"), today)
        assertEquals(listOf(CyclePeriod("2026-12-01", "2026-12-06")), merged.periods)
    }

    @Test
    fun eFinitoChiudeIlCicloInCorso() {
        val today = d("2026-12-04")
        val c = CycleEngine.endPeriod(CycleData(periods = listOf(CyclePeriod("2026-12-02", null))), d("2026-12-04"), today)
        assertEquals(listOf(CyclePeriod("2026-12-02", "2026-12-04")), c.periods)
        assertNull(CycleEngine.forecast(c, today).currentPeriod?.takeIf { it.ongoing })
    }

    @Test
    fun altroMetodoMostraSoloIGiorniSegnati() {
        val c = data("2026-11-20" to "2026-11-23", settings = CycleSettings(contraception = "OTHER"))
        val f = CycleEngine.forecast(c, d("2026-12-04"))
        assertNull(f.nextStart)
        assertNull(f.ovulation)
        assertEquals(CyclePhase.UNKNOWN, f.today.phase)
        assertEquals(15, f.today.cycleDay)
    }
}
