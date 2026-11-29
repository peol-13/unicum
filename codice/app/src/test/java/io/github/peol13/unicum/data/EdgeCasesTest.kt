package io.github.peol13.unicum.data

import io.github.peol13.unicum.data.HealthConnectWriter.toRecord
import io.github.peol13.unicum.data.db.MealEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Casi limite trovati nella revisione della 1.3.0: dati strani (backup modificati a mano, valori scritti per sbaglio,
 * serie fuori ordine) che prima facevano chiudere l'app o bloccavano una funzione intera.
 */
class EdgeCasesTest {

    private fun meal(kcal: Float = 350f, protein: Float = 12f, date: String = "2026-11-29") = MealEntity(
        id = 7, date = date, mealType = "pranzo ", foodId = null, foodName = "Pasta", grams = 100f, kcal = kcal,
        protein = protein, carbs = 70f, fats = 2f, createdAt = MealTime.toMillis(date, 13 * 60),
        fiber = -1f, sugars = Float.NaN, salt = 900f,
        micros = Micros(ironMg = 500_000f, calciumMg = -3f, vitaminAUg = Float.POSITIVE_INFINITY)
    )

    // ---- pasti verso Health Connect

    @Test fun boundedKeepsValuesInsideHealthConnectLimits() {
        assertEquals(0.0, HealthConnectWriter.bounded(-5.0, 100.0)!!, 0.0)
        assertEquals(100.0, HealthConnectWriter.bounded(1e9, 100.0)!!, 0.0)
        assertEquals(42.0, HealthConnectWriter.bounded(42.0, 100.0)!!, 0.0)
        assertNull(HealthConnectWriter.bounded(Double.NaN, 100.0))
        assertNull(HealthConnectWriter.bounded(Double.POSITIVE_INFINITY, 100.0))
    }

    @Test fun mealWithImpossibleValuesStillBecomesAValidRecord() {
        // Prima il costruttore di NutritionRecord lanciava un'eccezione e non si scriveva nessun pasto
        val r = meal(kcal = 2_000_000f, protein = -10f).toRecord(1L)
        assertEquals(100_000.0, r.energy!!.inKilocalories, 0.5)
        assertEquals(0.0, r.protein!!.inGrams, 0.0)
        assertEquals(0.0, r.dietaryFiber!!.inGrams, 0.0)
        assertNull(r.sugar)
        assertEquals(100.0, r.sodium!!.inGrams, 0.0)
        assertEquals(100.0, r.iron!!.inGrams, 0.0)
        assertEquals(0.0, r.calcium!!.inGrams, 0.0)
        assertNull(r.vitaminA)
        // "pranzo " scritto diversamente resta un pranzo
        assertEquals(androidx.health.connect.client.records.MealType.MEAL_TYPE_LUNCH, r.mealType)
    }

    @Test fun normalMealKeepsItsValues() {
        val r = meal().copy(fiber = 3f, sugars = 2f, salt = 1f, micros = Micros(ironMg = 2.5f, vitaminAUg = 120f)).toRecord(1L)
        assertEquals(350.0, r.energy!!.inKilocalories, 0.01)
        assertEquals(12.0, r.protein!!.inGrams, 0.001)
        assertEquals(0.4, r.sodium!!.inGrams, 0.001)
        assertEquals(2.5, r.iron!!.inMilligrams, 0.001)
        assertEquals(120.0, r.vitaminA!!.inMicrograms, 0.01)
    }

    // ---- backup modificati a mano

    @Test fun backupEntriesWithInvalidDatesAreDropped() {
        val good = BackupMeal("2026-11-29", 0L, "Pranzo", "Pasta", 100f, 350f, 12f, 70f, 2f)
        val file = BackupFile(
            meals = listOf(good, good.copy(date = "2026-13-40"), good.copy(date = "29/11/2026"), good.copy(date = "2026-1-5")),
            activities = listOf(BackupActivity("ieri", "Corsa", 30, 300), BackupActivity("2026-11-28", "Corsa", 30, 300)),
            drinks = listOf(BackupDrink("", 0L, "Espresso", 30, 65f), BackupDrink("2026-11-29", 0L, "Espresso", 30, 65f)),
            settings = BackupSettings(completeDays = listOf("2026-11-28", "domani")),
            runGoals = RunGoals(short = RunGoal(10.0, 330, "mai"), long = RunGoal(21.1, 360, "2027-04-01"))
        )
        val back = BackupCodec.decode(BackupCodec.encode(file))!!
        assertEquals(listOf("2026-11-29"), back.meals.map { it.date })
        assertEquals(listOf("2026-11-28"), back.activities.map { it.date })
        assertEquals(listOf("2026-11-29"), back.drinks.map { it.date })
        assertEquals(listOf("2026-11-28"), back.settings!!.completeDays)
        assertNull(back.runGoals!!.short)
        assertNotNull(back.runGoals!!.long)
    }

    // ---- ricerca degli alimenti

    @Test fun catalogNamesAreUnique() {
        // Il nome è la chiave delle righe nell'elenco della ricerca: due alimenti con lo stesso nome chiuderebbero l'app
        val dup = FoodCatalog.defaultFoods.groupBy { it.name }.filterValues { it.size > 1 }.keys
        assertTrue("Nomi doppi nel catalogo: $dup", dup.isEmpty())
    }

    @Test fun searchNeverReturnsTheSameNameTwice() {
        val extra = listOf(Food("Pane", 270), Food("Pane", 250, brand = "Forno"), Food("Yogurt greco", 97))
        for (q in listOf("pane", "yogurt", "pollo", "a", "")) {
            val names = FoodCatalog.search(q, extra = extra).map { it.name }
            assertEquals("ricerca '$q'", names.size, names.toSet().size)
        }
    }

    // ---- serie degli allenamenti

    @Test fun smoothingSamplesOutOfOrderDoesNotCrash() {
        val shuffled = listOf(500, 10, 300, 20, 400, 0, 30, 200).map { WorkoutSample(it, it / 10f) }
        val out = WorkoutAnalysis.smooth(shuffled, 30)
        assertEquals(shuffled.size, out.size)
        assertTrue(out.zipWithNext().all { (a, b) -> a.t <= b.t })
        assertTrue(out.all { it.v.isFinite() })
    }

    @Test fun smoothingSortedSamplesIsUnchangedInOrder() {
        val sorted = (0..20).map { WorkoutSample(it * 5, (it % 3).toFloat()) }
        assertEquals(sorted.map { it.t }, WorkoutAnalysis.smooth(sorted, 10).map { it.t })
    }
}
