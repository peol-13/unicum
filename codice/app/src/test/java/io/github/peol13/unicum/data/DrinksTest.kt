package io.github.peol13.unicum.data

import io.github.peol13.unicum.data.db.DrinkEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class DrinksTest {
    private val h = 3_600_000L
    private val t0 = 1_000_000_000_000L

    @Test
    fun `prima del caffe non c'e caffeina, dopo sale e il picco arriva in circa un'ora`() {
        val doses = listOf(CaffeineDose(t0, 100.0))
        assertEquals(0.0, Caffeine.level(doses, t0 - 60_000), 0.0)
        assertEquals(0.0, Caffeine.level(doses, t0), 0.0)
        val curve = Caffeine.curve(doses, t0, t0 + 3 * h, stepMin = 1)
        val peak = curve.maxBy { it.second }
        val peakMinutes = (peak.first - t0) / 60_000
        assertTrue("picco a $peakMinutes min", peakMinutes in 40..75)
        assertTrue("picco ${peak.second}", peak.second in 80.0..100.0)
    }

    @Test
    fun `dopo il picco si dimezza in circa 5 ore`() {
        val doses = listOf(CaffeineDose(t0, 100.0))
        val at2 = Caffeine.level(doses, t0 + 2 * h)
        val at7 = Caffeine.level(doses, t0 + 7 * h)
        assertEquals(0.5, at7 / at2, 0.01)
    }

    @Test
    fun `le dosi si sommano`() {
        val one = Caffeine.level(listOf(CaffeineDose(t0, 65.0)), t0 + 3 * h)
        val two = Caffeine.level(listOf(CaffeineDose(t0, 65.0), CaffeineDose(t0, 65.0)), t0 + 3 * h)
        assertEquals(2 * one, two, 1e-9)
    }

    @Test
    fun `un caffe preso poco prima di dormire conta con il suo picco a letto`() {
        val bed = t0 + 10 * h
        val late = listOf(CaffeineDose(bed - 10 * 60_000, 65.0))
        // All'ora esatta di dormire non è ancora assorbito, ma nelle due ore dopo sì
        assertTrue(Caffeine.level(late, bed) < 30)
        assertTrue(Caffeine.atSleep(late, bed) > Caffeine.SLEEP_THRESHOLD_MG)
    }

    @Test
    fun `fino a che ora va bene un altro espresso`() {
        val bed = t0 + 16 * h
        val now = t0
        val last = Caffeine.lastOkTime(emptyList(), bed, 65.0, now)
        assertNotNull(last)
        // Con 65 mg e la soglia a 50 bastano un paio d'ore prima di dormire
        val hoursBefore = (bed - last!!) / h.toDouble()
        assertTrue("$hoursBefore ore prima", hoursBefore in 1.0..4.0)
        // Il confine è giusto: alle ore indicate si resta sotto, mezz'ora dopo no
        assertTrue(Caffeine.atSleep(listOf(CaffeineDose(last, 65.0)), bed) <= Caffeine.SLEEP_THRESHOLD_MG)
        assertTrue(Caffeine.atSleep(listOf(CaffeineDose(last + 30 * 60_000, 65.0)), bed) > Caffeine.SLEEP_THRESHOLD_MG)
    }

    @Test
    fun `con tanta caffeina gia presa non si consiglia altro`() {
        val bed = t0 + 6 * h
        val doses = listOf(CaffeineDose(t0 - h, 300.0))
        assertNull(Caffeine.lastOkTime(doses, bed, 65.0, t0))
        assertNull(Caffeine.lastOkTime(emptyList(), bed, 65.0, bed + 1))
    }

    @Test
    fun `ora di andare a letto dalle notti o alle 23`() {
        val zone = ZoneOffset.UTC
        assertEquals(23 * 60, Caffeine.usualBedMinute(emptyList(), zone))
        val day = LocalDate.of(2026, 11, 20)
        fun night(i: Long, bedH: Int, bedM: Int): SleepNight {
            val start = day.plusDays(i).atStartOfDay(zone).toInstant().toEpochMilli() + (bedH * 60 + bedM) * 60_000L
            return SleepNight(day.plusDays(i + 1).toString(), start, start + 8 * h, 480, 0, 0, 0, 0, "x")
        }
        // 23:30 e 00:30 (del giorno dopo): la media è mezzanotte, non mezzogiorno
        val nights = listOf(night(0, 23, 30), night(1, 24, 30))
        assertEquals(24 * 60, Caffeine.usualBedMinute(nights, zone))
        val bedtime = Caffeine.bedtimeOf(day, 24 * 60, zone)
        assertEquals(day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), bedtime)
    }

    @Test
    fun `obiettivo dell'acqua`() {
        // Minimo di 2 litri, che sale con lo sforzo: circa 1 ml di sudore per kcal, reintegrato al 125%
        assertEquals(2000, Hydration.goalMl(null, workoutKcal = 0))
        assertEquals(2750, Hydration.goalMl(null, workoutKcal = 600))   // corsa di un'ora
        assertEquals(2200, Hydration.goalMl(null, workoutKcal = 150))   // camminata
        assertEquals(2000, Hydration.goalMl(null, workoutKcal = -5))
        // Un minimo scelto a mano sale anche lui con l'allenamento
        assertEquals(2500, Hydration.goalMl(2500, workoutKcal = 0))
        assertEquals(3250, Hydration.goalMl(2500, workoutKcal = 600))
        // Dopo l'allenamento: stesso conto, al massimo 3 litri per seduta e 4 al giorno
        assertEquals(750, Hydration.afterWorkoutMl(600.0))
        assertEquals(3000, Hydration.afterWorkoutMl(5000.0))
        assertEquals(4000, Hydration.extraMl(5000))
        // Senza calorie dalla fonte: stima da durata e peso (8 MET)
        assertEquals(560.0, Hydration.workoutKcal(null, 60.0, 70), 0.01)
        assertEquals(420.0, Hydration.workoutKcal(420.0, 60.0, 70), 0.01)
    }

    @Test
    fun `tipi di bevanda e pulsanti rapidi`() {
        assertEquals(DrinkKinds.ALL.size, DrinkKinds.ALL.map { it.key }.distinct().size)
        // Senza storico: espresso e tè nero
        assertEquals(listOf("Espresso", "Tè nero"), DrinkKinds.quickCaffeine(emptyList()).map { it.key })
        // Prima i più bevuti; l'acqua e i nomi sconosciuti non contano
        assertEquals(
            listOf("Cappuccino", "Espresso"),
            DrinkKinds.quickCaffeine(listOf("Bicchiere d'acqua", "boh", "Cappuccino")).map { it.key }
        )
        val espresso = DrinkKinds.ESPRESSO
        assertEquals(130f, espresso.caffeineFor(60), 0.01f)
        val tablet = DrinkKinds.byKey("Compressa di caffeina")!!
        assertEquals(100f, tablet.caffeineFor(0), 0.01f)
    }

    @Test
    fun `quantita cambiate dall'utente`() {
        val sizes = mapOf("Borraccia" to DrinkKinds.Size(600, 0), "Bicchiere d'acqua" to DrinkKinds.Size(250, 0))
        assertEquals(sizes, DrinkKinds.decodeSizes(DrinkKinds.encodeSizes(sizes)))
        // Righe rovinate o di tipi sconosciuti si saltano
        assertTrue(DrinkKinds.decodeSizes("boh|1|2\nBorraccia|x|0\n").isEmpty())
        try {
            DrinkKinds.customSizes = sizes
            assertEquals(600, DrinkKinds.WATER_FLASK.ml)
            assertEquals(600, DrinkKinds.byKey("Borraccia")!!.ml)
        } finally {
            DrinkKinds.customSizes = emptyMap()
        }
        assertEquals(850, DrinkKinds.WATER_FLASK.ml)
        // L'acqua in quantità libera conta come acqua
        assertTrue(DrinkKinds.isWater(DrinkKinds.WATER_FREE.key))
    }

    @Test
    fun `acqua e caffeina dai pasti`() {
        val meals = listOf(
            Meal("Caffè espresso", 1, "Colazione", 30, minuteOfDay = 8 * 60),
            Meal("Acqua", 0, "Pranzo", 500, minuteOfDay = 13 * 60),
            Meal("Pasta secca", 350, "Pranzo", 100, minuteOfDay = 13 * 60)
        )
        assertEquals(500, MealDrinks.waterMl(meals))
        val doses = MealDrinks.doses("2026-11-29", meals)
        assertEquals(1, doses.size)
        assertEquals(65.1, doses.single().mg, 0.1)
    }

    @Test
    fun `bevande nel backup senza doppioni`() {
        val drink = DrinkEntity(1, "2026-11-29", 1_000_000L, "Espresso", 30, 65f)
        val file = BackupCodec.decode(BackupCodec.encode(BackupCodec.build(emptyList(), emptyList(), emptyList(), null, 0L, drinks = listOf(drink))))!!
        assertEquals(1, file.drinks.size)
        assertEquals(1, BackupCodec.plan(file, emptyList(), emptyList(), emptySet()).newDrinks.size)
        val again = BackupCodec.plan(file, emptyList(), emptyList(), emptySet(), existingDrinks = listOf(drink.copy(takenAt = 1_000_000L + 5_000)))
        assertTrue(again.newDrinks.isEmpty())
        assertTrue(again.isEmpty)
        // Un backup vecchio, senza bevande, si legge lo stesso
        val old = BackupCodec.decode("""{"app":"unicum","version":1}""")!!
        assertTrue(old.drinks.isEmpty())
    }
}
