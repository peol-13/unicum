package io.github.peol13.unicum.data

import kotlin.math.roundToLong

/**
 * Percorso GPS in un testo compatto, per il backup: Health Connect può non ridare più il percorso di una corsa
 * vecchia (consenso per sessione, app reinstallata o telefono nuovo), quindi la copia buona è quella dell'app.
 *
 * Formato: per ogni punto, differenze dal punto prima di secondi, latitudine e longitudine (milionesimi di grado,
 * ~11 cm) e altitudine (decimetri; 0 = non nota, altrimenti differenza + 1 dall'ultima nota), scritte come
 * nell'algoritmo delle polilinee di Google (5 bit per carattere, caratteri ASCII da 63 a 126). Circa 6 caratteri
 * per punto invece dei ~60 del JSON.
 */
object RouteCodec {
    private const val SCALE = 1_000_000.0

    fun encode(points: List<RoutePoint>): String {
        val out = StringBuilder(points.size * 7)
        var t = 0L; var lat = 0L; var lon = 0L; var alt: Long? = null
        for (p in points) {
            val pt = p.t.toLong()
            val plat = (p.lat * SCALE).roundToLong()
            val plon = (p.lon * SCALE).roundToLong()
            write(out, zigzag(pt - t)); write(out, zigzag(plat - lat)); write(out, zigzag(plon - lon))
            val palt = p.alt?.takeIf { it.isFinite() }?.let { (it * 10.0).roundToLong() }
            if (palt == null) write(out, 0) else { write(out, zigzag(palt - (alt ?: 0L)) + 1); alt = palt }
            t = pt; lat = plat; lon = plon
        }
        return out.toString()
    }

    /** Lista vuota se il testo è rovinato (un backup modificato a mano non deve far chiudere l'app). */
    fun decode(text: String): List<RoutePoint> = runCatching {
        val points = mutableListOf<RoutePoint>()
        var i = 0
        fun next(): Long {
            var result = 0L; var shift = 0
            while (true) {
                val b = text[i++].code - 63
                require(b in 0..63)
                result = result or ((b and 0x1f).toLong() shl shift)
                shift += 5
                if (b < 0x20) return result
                require(shift < 64)
            }
        }
        var t = 0L; var lat = 0L; var lon = 0L; var alt = 0L
        while (i < text.length) {
            t += unzigzag(next()); lat += unzigzag(next()); lon += unzigzag(next())
            val a = next()
            val pointAlt = if (a == 0L) null else { alt += unzigzag(a - 1); alt / 10f }
            points += RoutePoint(t.toInt(), lat / SCALE, lon / SCALE, pointAlt)
        }
        points
    }.getOrDefault(emptyList())

    private fun zigzag(v: Long): Long = (v shl 1) xor (v shr 63)
    private fun unzigzag(v: Long): Long = (v ushr 1) xor -(v and 1)

    private fun write(out: StringBuilder, value: Long) {
        var v = value
        while (v >= 0x20) {
            out.append(((0x20 or (v and 0x1f).toInt()) + 63).toChar())
            v = v ushr 5
        }
        out.append((v.toInt() + 63).toChar())
    }
}
