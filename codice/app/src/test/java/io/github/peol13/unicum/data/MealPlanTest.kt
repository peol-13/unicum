package io.github.peol13.unicum.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MealPlanTest {
    private val pasta = Food("Pasta di prova", 350, 12f, 70f, 2f)
    private val mela = Food("Mela di prova", 50, 0.3f, 12f, 0.2f)

    @Test
    fun totaliConCibiSenzaQuantitaSonoUnaStima() {
        val foods = listOf(PlanFood(pasta, 80), PlanFood(mela, null))
        val t = PlanTotals.of(foods)
        assertEquals(280 + mela.portion(MealPlan.typicalGrams(mela)).calories, t.kcal)
        assertEquals(2, t.foods)
        assertEquals(1, t.estimates)
        assertTrue(t.isEstimate)
        assertFalse(PlanTotals.of(listOf(PlanFood(pasta, 80))).isEstimate)
    }

    @Test
    fun pianoDaiPastiMangiati() {
        val meals = listOf(
            pasta.portion(90, "Pranzo"),
            Meal("Piatto sconosciuto", 400, "Cena", quantityGrams = 200, protein = 20f, carbohydrates = 40f, fats = 10f),
            mela.portion(150, "Spuntino pomeriggio")
        )
        val plan = MealPlan.fromMeals(meals, mapOf(pasta.name to pasta))
        assertEquals(setOf("Pranzo", "Cena", MealTime.OTHER), plan.keys)
        assertEquals(PlanFood(pasta, 90), plan["Pranzo"]!!.single())
        // Senza l'alimento si ricostruisce dai valori della voce: 400 kcal in 200 g = 200 per 100 g
        val ricostruito = plan["Cena"]!!.single()
        assertEquals(200, ricostruito.food.caloriesPer100g)
        assertEquals(400, ricostruito.meal.calories)
    }

    @Test
    fun copiaSettimanaEListaSpesa() {
        val monday = DateUtils.weekStart(LocalDate.now())
        val prev = monday.minusDays(7)
        MealPlan.importBackup(
            MealPlanData(
                days = mapOf(
                    prev.toString() to mapOf("Pranzo" to listOf(PlanFood(pasta, 80))),
                    prev.plusDays(1).toString() to mapOf("Pranzo" to listOf(PlanFood(pasta, 100)), "Altro" to listOf(PlanFood(mela, null)))
                )
            )
        )
        MealPlan.copyWeek(prev, monday)
        assertEquals(listOf(PlanFood(pasta, 80)), MealPlan.meal(monday.toString(), "Pranzo"))
        // "Spuntino mattina" è uno spuntino: nel piano è "Altro"
        assertEquals(listOf(PlanFood(mela, null)), MealPlan.meal(monday.plusDays(1).toString(), "Spuntino mattina"))

        val list = MealPlan.shoppingList(DateUtils.weekDays(monday).map { it.toString() })
        assertEquals(ShoppingItem(pasta.name, 180, 0, 2), list.first())
        assertEquals(ShoppingItem(mela.name, 0, 1, 1), list[1])

        MealPlan.importBackup(MealPlanData())
    }

    @Test
    fun spunteDellaSpesa() {
        val monday = DateUtils.weekStart(LocalDate.now())
        val day = monday.toString()
        MealPlan.importBackup(
            MealPlanData(
                days = mapOf(day to mapOf(
                    "Colazione" to listOf(PlanFood(mela, null)),
                    "Pranzo" to listOf(PlanFood(pasta, 80)),
                    "Cena" to listOf(PlanFood(pasta, 100))
                ))
            )
        )
        assertTrue(MealPlan.shoppingDone(monday).isEmpty())
        MealPlan.toggleShopping(monday, pasta.name)
        assertEquals(setOf(pasta.name), MealPlan.shoppingDone(monday))
        // Le spunte sono per settimana
        assertTrue(MealPlan.shoppingDone(monday.plusDays(7)).isEmpty())
        MealPlan.toggleShopping(monday, pasta.name)
        assertTrue(MealPlan.shoppingDone(monday).isEmpty())
        MealPlan.toggleShopping(monday, mela.name)
        MealPlan.clearShopping(monday)
        assertTrue(MealPlan.shoppingDone(monday).isEmpty())
        MealPlan.importBackup(MealPlanData())
    }
}
