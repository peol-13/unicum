package io.github.peol13.unicum

import io.github.peol13.unicum.data.UnicaQuota.Counts
import io.github.peol13.unicum.data.UnicaQuota.Kind
import org.junit.Assert.assertEquals
import org.junit.Test

class UnicaQuotaTest {
    @Test fun countersAreSeparateAndShared() {
        // Foto dalla ricerca e dal + contano sullo stesso contatore; i messaggi su un altro
        var c = Counts().on("2026-12-08")
        c = c.plus(Kind.PHOTO).plus(Kind.MESSAGE)
        assertEquals(1, c.left(Kind.PHOTO))
        assertEquals(4, c.left(Kind.MESSAGE))
    }

    @Test fun neverBelowZero() {
        var c = Counts("2026-12-08")
        repeat(5) { c = c.plus(Kind.PHOTO) }
        assertEquals(0, c.left(Kind.PHOTO))
    }

    @Test fun freePlanLimits() {
        // Piano gratuito (9/12/2026): 2 foto e 5 messaggi; i limiti veri li manda il server
        assertEquals(2, Kind.PHOTO.limit)
        assertEquals(5, Kind.MESSAGE.limit)
    }

    @Test fun newDayStartsFromZero() {
        val c = Counts("2026-12-08", photos = 2, messages = 5)
        assertEquals(c, c.on("2026-12-08"))
        val next = c.on("2026-12-09")
        assertEquals(2, next.left(Kind.PHOTO))
        assertEquals(5, next.left(Kind.MESSAGE))
    }
}
