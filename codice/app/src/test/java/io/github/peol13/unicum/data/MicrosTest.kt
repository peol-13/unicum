package io.github.peol13.unicum.data

import io.github.peol13.unicum.data.db.MealEntity
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MicrosTest {

    @Test
    fun `il totale somma solo i valori noti e dice per quante voci ci sono`() {
        val meals = listOf(
            Meal("A", 100, micros = Micros(ironMg = 2f, calciumMg = 100f)),
            Meal("B", 100, micros = Micros(ironMg = 1.5f)),
            Meal("C", 100)
        )
        val iron = MicroTotals.of(meals, Micronutrient.IRON)
        assertEquals(3.5f, iron.amount!!, 0.001f)
        assertEquals(2, iron.known)
        assertEquals(3, iron.items)
        val vitC = MicroTotals.of(meals, Micronutrient.VITAMIN_C)
        assertNull("nessun valore noto: non zero ma non noto", vitC.amount)
        assertEquals(0, vitC.known)
        assertEquals(2, MicroTotals.withAnyData(meals))
    }

    @Test
    fun `i riferimenti LARN dipendono da sesso ed eta`() {
        assertEquals(10f, Micronutrient.IRON.reference(isMale = true, age = 30))
        assertEquals(18f, Micronutrient.IRON.reference(isMale = false, age = 30))
        assertEquals(10f, Micronutrient.IRON.reference(isMale = false, age = 55))
        assertEquals(1000f, Micronutrient.CALCIUM.reference(true, 40))
        assertEquals(1200f, Micronutrient.CALCIUM.reference(true, 65))
        assertEquals(105f, Micronutrient.VITAMIN_C.reference(true, 30))
        assertEquals(85f, Micronutrient.VITAMIN_C.reference(false, 30))
    }

    @Test
    fun `un oggetto senza valori diventa null`() {
        assertNull(Micros.of(mapOf(Micronutrient.IRON to null)))
        assertNull(Micros().orNullIfEmpty())
        assertEquals(Micros(magnesiumMg = 30f), Micros.of(mapOf(Micronutrient.MAGNESIUM to 30f)))
    }

    @Test
    fun `i dati salvati prima dei micronutrienti si leggono ancora`() {
        val json = Json { ignoreUnknownKeys = true }
        val old = json.decodeFromString<Food>("""{"name":"Pane","caloriesPer100g":265}""")
        assertNull(old.micros)
        val withMicros = Food("Pane", 265, micros = Micros(ironMg = 1.1f))
        assertEquals(withMicros, json.decodeFromString<Food>(json.encodeToString(Food.serializer(), withMicros)))
    }

    private fun entity(name: String, grams: Float, kcal: Float, fiber: Float? = null, micros: Micros? = null) = MealEntity(
        date = "2026-11-20", mealType = "Pranzo", foodId = null, foodName = name, grams = grams, kcal = kcal,
        protein = 0f, carbs = 0f, fats = 0f, fiber = fiber, micros = micros
    )

    private val pane = Food("Pane", 265, fiberPer100g = 3f, saltPer100g = 1f, micros = Micros(ironMg = 1f, calciumMg = 20f))
    private fun catalog(name: String) = pane.takeIf { name == "Pane" }

    @Test
    fun `lo storico si completa solo per le voci che vengono di sicuro dal catalogo`() {
        val filled = NutrientBackfill.fill(entity("Pane", 50f, 133f), ::catalog)!!
        assertEquals(1.5f, filled.fiber!!, 0.001f)
        assertEquals(0.5f, filled.micros!!.ironMg!!, 0.001f)
        // kcal diverse: è un alimento personale con lo stesso nome (o i valori sono cambiati), non si tocca
        assertNull(NutrientBackfill.fill(entity("Pane", 50f, 150f), ::catalog))
        // Nome che non è nel catalogo, o voce senza grammi
        assertNull(NutrientBackfill.fill(entity("Pane di casa", 50f, 133f), ::catalog))
        assertNull(NutrientBackfill.fill(entity("Pane", 0f, 133f), ::catalog))
    }

    @Test
    fun `lo storico non sovrascrive i valori gia presenti`() {
        val filled = NutrientBackfill.fill(entity("Pane", 50f, 132f, fiber = 9f, micros = Micros(ironMg = 4f)), ::catalog)!!
        assertEquals(9f, filled.fiber!!, 0.001f)
        assertEquals(4f, filled.micros!!.ironMg!!, 0.001f)
        assertEquals(10f, filled.micros!!.calciumMg!!, 0.001f)
        // Già tutto completo: niente da fare
        assertNull(NutrientBackfill.fill(filled, ::catalog))
    }

    @Test
    fun `tutto il catalogo e completabile`() {
        val foods = FoodCatalog.defaultFoods.filter { it.micros != null }
        assertTrue(foods.isNotEmpty())
        foods.forEach { f ->
            val p = f.portion(120)
            val e = entity(f.name, 120f, p.calories.toFloat())
            val filled = NutrientBackfill.fill(e)
            assertEquals(f.name, p.micros, filled?.micros)
        }
    }
}
