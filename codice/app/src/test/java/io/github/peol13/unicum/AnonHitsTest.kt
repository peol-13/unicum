package io.github.peol13.unicum

import io.github.peol13.unicum.data.AnonHits
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class AnonHitsTest {
    private val today = LocalDate.of(2026, 11, 26)
    private val now = Instant.parse("2026-11-26T08:15:30.123Z")
    private val info = AnonHits.Info(
        version = "1.2.0", androidSdk = 35, language = "it",
        features = listOf("health_connect", "programma_notion", "home_nutrizione", "tema_scuro"),
        installDay = LocalDate.of(2026, 11, 20),
    )

    @Test
    fun ageBandsAreBroad() {
        val inst = LocalDate.of(2026, 11, 1)
        assertEquals("nuova", AnonHits.ageBand(inst, inst))
        assertEquals("nuova", AnonHits.ageBand(inst, inst.plusDays(1)))
        assertEquals("2-7-giorni", AnonHits.ageBand(inst, inst.plusDays(7)))
        assertEquals("8-30-giorni", AnonHits.ageBand(inst, inst.plusDays(30)))
        assertEquals("oltre-30-giorni", AnonHits.ageBand(inst, inst.plusDays(31)))
        assertEquals("sconosciuta", AnonHits.ageBand(null, inst))
    }

    @Test
    fun screensCountOncePerDay() {
        var s = AnonHits.addScreen(null, today, "Home")
        s = AnonHits.addScreen(s, today, "Home")
        s = AnonHits.addScreen(s, today, "Profilo/aspetto")
        assertEquals("2026-11-26|Home;2026-11-26|Profilo/aspetto", s)
    }

    @Test
    fun todayIsSentWithItsDetailsButNotItsScreens() {
        val screens = AnonHits.addScreen(AnonHits.addScreen(null, today.minusDays(1), "Diario"), today, "Home")
        val b = AnonHits.build("2026-11-26", screens, today, info, now)
        val paths = b.hits.map { it.path }
        assertEquals(
            listOf(
                "/aperta", "/versione/1.2.0", "/anzianita/2-7-giorni", "/lingua/it", "/android/35",
                "/funzione/health_connect", "/funzione/programma_notion", "/schermata-principale/nutrizione", "/tema/scuro",
                "/schermata/diario",
            ),
            paths
        )
        assertEquals(listOf("2026-11-26"), b.sentDays)
        assertEquals(listOf("2026-11-25"), b.sentScreenDays)
        // Oggi senza ora (la mette GoatCounter), i giorni passati a mezzogiorno UTC
        assertEquals(null, b.hits.first().createdAt)
        assertEquals(Instant.parse("2026-11-25T12:00:00Z"), b.hits.last().createdAt)
    }

    @Test
    fun missedDaysAreSentLateButAtMostSeven() {
        val days = (0L..9L).map { today.minusDays(it).toString() }.sorted().joinToString(",")
        val b = AnonHits.build(days, null, today, info, now)
        assertEquals(7, b.sentDays.size)
        assertEquals("2026-11-20", b.sentDays.first())
        assertEquals(7, b.hits.count { it.path == "/aperta" })
        // L'anzianità segue il giorno: il 20/11 l'installazione era nuova
        assertTrue(b.hits.any { it.path == "/anzianita/nuova" && it.createdAt == Instant.parse("2026-11-20T12:00:00Z") })
    }

    @Test
    fun sentItemsAreRemovedTheRestStays() {
        assertEquals("2026-11-27", AnonHits.without("2026-11-26,2026-11-27", listOf("2026-11-26")))
        assertEquals(
            "2026-11-26|Home",
            AnonHits.screensWithout("2026-11-25|Diario;2026-11-26|Home", listOf("2026-11-25"))
        )
    }

    @Test
    fun everyHitHasItsOwnThrowawaySession() {
        val b = AnonHits.build("2026-11-26", null, today, info, now)
        val json = Json.parseToJsonElement(AnonHits.body(b.hits)).jsonObject
        assertFalse("no_sessions" in json.keys)
        val hits = json["hits"]!!.jsonArray.map { it.jsonObject }
        // Oggi senza created_at: un telefono con l'orologio avanti non fa rifiutare il conteggio
        assertEquals(setOf("path", "title", "session"), hits.first().keys)
        // Una sessione diversa per ogni conteggio: nessuna lega due voci tra loro
        assertEquals(hits.size, hits.map { it["session"]!!.jsonPrimitive.content }.toSet().size)
        // E cambia a ogni invio
        val again = Json.parseToJsonElement(AnonHits.body(b.hits)).jsonObject["hits"]!!.jsonArray.first().jsonObject
        assertTrue(again["session"] != hits.first()["session"])
    }

    @Test
    fun oddValuesBecomeSafePaths() {
        val b = AnonHits.build("2026-11-26", null, today, info.copy(version = "1.2.0 beta/2", language = "", features = emptyList()), now)
        assertTrue(b.hits.any { it.path == "/versione/1.2.0-beta-2" })
        assertTrue(b.hits.any { it.path == "/lingua/sistema" })
    }

    @Test
    fun pastDaysKeepTheirDateInTheBody() {
        val b = AnonHits.build("2026-11-25,2026-11-26", null, today, info, now)
        val hits = Json.parseToJsonElement(AnonHits.body(b.hits)).jsonObject["hits"]!!.jsonArray.map { it.jsonObject }
        assertEquals("2026-11-25T12:00:00Z", hits.first()["created_at"]!!.jsonPrimitive.content)
        assertFalse("created_at" in hits.last().keys)
    }

    @Test
    fun aRequestNeverGoesOverTheLimitAndTheRestWaits() {
        val days = (0L..6L).map { today.minusDays(it).toString() }.sorted().joinToString(",")
        var screens: String? = null
        for (d in 1L..6L) for (n in 1..12) screens = AnonHits.addScreen(screens, today.minusDays(d), "S$n")
        // 7 giorni x 9 voci = 63, più 6 giorni x 12 schermate = 72: non stanno in 100
        val first = AnonHits.build(days, screens, today, info, now, maxHits = 100)
        assertTrue(first.hits.size <= 100)
        assertEquals(7, first.sentDays.size)
        assertEquals(3, first.sentScreenDays.size)
        // Tolto quello inviato, la richiesta dopo porta il resto
        val second = AnonHits.build(
            AnonHits.without(days, first.sentDays), AnonHits.screensWithout(screens, first.sentScreenDays),
            today, info, now, maxHits = 100,
        )
        assertEquals(emptyList<String>(), second.sentDays)
        assertEquals(3, second.sentScreenDays.size)
        assertEquals(36, second.hits.size)
    }

    @Test
    fun aBlockBiggerThanTheLimitStillGoesAlone() {
        val b = AnonHits.build("2026-11-26", null, today, info, now, maxHits = 3)
        assertEquals(listOf("2026-11-26"), b.sentDays)
        assertEquals(9, b.hits.size)
    }

    // ---------- Eventi ----------

    @Test
    fun eventsCountOncePerDayAndOldOnesAreDropped() {
        var e = AnonHits.addEvent(null, today, "/azione/pasto")
        e = AnonHits.addEvent(e, today, "/azione/pasto")
        e = AnonHits.addEvent(e, today, "/Aperta-da/Widget Calorie")
        assertEquals("2026-11-26|/azione/pasto;2026-11-26|/aperta-da/widget-calorie", e)
        val old = AnonHits.addEvent(null, today.minusDays(20), "/azione/pasto")
        assertEquals("2026-11-26|/azione/bevanda", AnonHits.addEvent(old, today, "/azione/bevanda"))
    }

    @Test
    fun eventBatchSendsTodayWithoutTimeAndPastAtNoon() {
        var e = AnonHits.addEvent(null, today.minusDays(1), "/crash/1.3.0/IllegalStateException/Home.kt-12")
        e = AnonHits.addEvent(e, today, "/prima-apertura")
        e = AnonHits.addEvent(e, today.plusDays(1), "/azione/pasto") // orologio indietro dopo: nel futuro, aspetta
        val b = AnonHits.eventBatch(e, today)
        assertEquals(listOf("/crash/1.3.0/IllegalStateException/Home.kt-12", "/prima-apertura"), b.hits.map { it.path })
        assertEquals(Instant.parse("2026-11-25T12:00:00Z"), b.hits[0].createdAt)
        assertEquals(null, b.hits[1].createdAt)
        assertEquals("Prima apertura", b.hits[1].title)
        val left = AnonHits.eventsWithout(e, b.sent)
        assertEquals("2026-11-27|/azione/pasto", left)
    }

    @Test
    fun sentEventsAreNotCountedAgainTheSameDay() {
        val done = AnonHits.markDone(null, listOf("2026-11-26" to "/azione/pasto", "2026-11-20" to "/azione/backup"), today)
        assertEquals("2026-11-26|/azione/pasto", done)
        assertTrue(AnonHits.isDone(done, today, "/azione/pasto"))
        assertFalse(AnonHits.isDone(done, today.plusDays(1), "/azione/pasto"))
    }

    @Test
    fun milestonesAreReachedOnceAndCanArriveTogether() {
        val first = LocalDate.of(2026, 11, 1)
        assertEquals(emptyList<Int>(), AnonHits.dueMilestones(first, first, null))
        assertEquals(listOf(1), AnonHits.dueMilestones(first, first.plusDays(1), null))
        // Torna dopo 20 giorni: ancora usata dopo 1, 3, 7 e 14 giorni
        assertEquals(listOf(3, 7, 14), AnonHits.dueMilestones(first, first.plusDays(20), "1"))
        assertEquals("1,3,7,14", AnonHits.addMilestones("1", listOf(3, 7, 14)))
        assertEquals(emptyList<Int>(), AnonHits.dueMilestones(first, first.plusDays(20), "1,3,7,14"))
    }

    @Test
    fun weeklyFrequencyCountsTheSevenDaysBefore() {
        var d: String? = null
        for (i in listOf(9, 5, 2, 1)) d = AnonHits.recentDays(d, today.minusDays(i.toLong()))
        d = AnonHits.recentDays(d, today)
        assertEquals(3, AnonHits.daysUsedBefore(d, today, 7)) // 1, 2, 5 giorni fa; oggi e 9 giorni fa no
        // si tengono 35 giorni
        val long = AnonHits.recentDays("2026-01-01,2026-11-25", today)
        assertEquals("2026-11-25,2026-11-26", long)
    }

    @Test
    fun updatePathHasOnlyVersions() {
        assertEquals("/aggiornamento/da/1.2/a/1.3.0", AnonHits.updatePath("1.2", "1.3.0"))
    }

    @Test
    fun crashPathUsesRootCauseAndFirstAppFrameNeverTheMessage() {
        val root = IllegalStateException("dato privato 72 kg")
        root.stackTrace = arrayOf(
            StackTraceElement("kotlin.collections.CollectionsKt", "first", "_Collections.kt", 200),
            StackTraceElement("io.github.peol13.unicum.ui.screens.BodyCompositionCardKt", "Chart", "BodyCompositionCard.kt", 281),
        )
        val wrapped = RuntimeException("Unable to start activity", root)
        val path = AnonHits.crashPath("1.3.0-debug", wrapped)
        assertEquals("/crash/1.3.0/IllegalStateException/BodyCompositionCard.kt-281", path)
        assertFalse(path.contains("72"))
        // Senza frame dell'app: il primo; senza file: classe.metodo
        val lib = NoSuchElementException()
        lib.stackTrace = arrayOf(StackTraceElement("a.b", "c", null, -1))
        assertEquals("/crash/1.3.0/NoSuchElementException/b.c", AnonHits.crashPath("1.3.0", lib))
        // Il percorso del crash resta com'è (maiuscole) anche salvato come evento
        assertTrue(AnonHits.addEvent(null, today, path).endsWith("|$path"))
    }

    @Test
    fun permissionsBecomeTheirOwnCounts() {
        val i = info.copy(features = listOf("perm_health-connect/tutti", "perm_notifiche/no"))
        val paths = AnonHits.build("2026-11-26", null, today, i, now).hits.map { it.path }
        assertTrue("/permesso/health-connect/tutti" in paths)
        assertTrue("/permesso/notifiche/no" in paths)
    }
}
