package io.github.peol13.unicum

import io.github.peol13.unicum.data.FoodCatalog
import io.github.peol13.unicum.data.FoodNutrients
import io.github.peol13.unicum.data.UnicumRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class FoodCatalogTest {

    private val foods = FoodCatalog.defaultFoods

    @Test
    fun il_catalogo_non_e_vuoto() {
        assertTrue(foods.isNotEmpty())
    }

    @Test
    fun i_nomi_degli_alimenti_sono_unici_e_non_vuoti() {
        assertTrue(foods.all { it.name.isNotBlank() })
        assertEquals(foods.size, foods.map { it.name }.toSet().size)
    }

    @Test
    fun i_valori_nutrizionali_non_sono_negativi() {
        foods.forEach {
            assertTrue("${it.name}: kcal negative", it.caloriesPer100g >= 0)
            assertTrue("${it.name}: proteine negative", it.proteinPer100g >= 0f)
            assertTrue("${it.name}: carboidrati negativi", it.carbsPer100g >= 0f)
            assertTrue("${it.name}: grassi negativi", it.fatsPer100g >= 0f)
        }
    }

    @Test
    fun le_calorie_sono_coerenti_con_i_macronutrienti() {
        // 4 kcal/g per proteine e carboidrati, 9 kcal/g per i grassi.
        // Tolleranza del 15% (o 12 kcal per gli alimenti poverissimi di calorie, dove contano
        // le fibre). Gli alcolici sono esclusi: l'alcol apporta 7 kcal/g e non è un macro.
        foods.filter { it.category != "Alcolici" }.forEach {
            val stimate = 4 * it.proteinPer100g + 4 * it.carbsPer100g + 9 * it.fatsPer100g
            val scarto = abs(stimate - it.caloriesPer100g)
            assertTrue(
                "${it.name}: ${it.caloriesPer100g} kcal dichiarate contro ${stimate} stimate",
                scarto <= maxOf(it.caloriesPer100g * 0.15f, 12f)
            )
        }
    }

    @Test
    fun ogni_riga_dei_valori_crea_corrisponde_a_un_alimento_del_catalogo() {
        val nomi = foods.map { it.name }.toSet()
        val orfane = FoodNutrients.byName.keys.filter { it !in nomi }
        assertTrue("Righe di FoodNutrients senza alimento nel catalogo: " + orfane, orfane.isEmpty())
    }

    @Test
    fun la_maggior_parte_del_catalogo_ha_vitamine_e_minerali() {
        val conValori = foods.count { it.micros != null }
        assertTrue("solo $conValori alimenti su ${foods.size} con micronutrienti", conValori >= foods.size * 0.7)
        val pasta = foods.first { it.name == "Pasta secca" }
        assertEquals(1.4f, pasta.micros!!.ironMg!!, 0.001f)
        assertEquals(1.7f, pasta.fiberPer100g!!, 0.001f)
    }

    @Test
    fun fibre_sale_vitamine_e_minerali_sono_plausibili() {
        foods.forEach { f ->
            f.fiberPer100g?.let { assertTrue("${f.name}: fibre $it", it in 0f..80f) }
            f.sugarsPer100g?.let { assertTrue("${f.name}: zuccheri $it", it in 0f..100f) }
            f.saltPer100g?.let { assertTrue("${f.name}: sale $it", it in 0f..60f) }
            val m = f.micros ?: return@forEach
            assertTrue("${f.name}: micros vuoti invece di null", !m.isEmpty)
            m.ironMg?.let { assertTrue("${f.name}: ferro $it", it in 0f..40f) }
            m.calciumMg?.let { assertTrue("${f.name}: calcio $it", it in 0f..2000f) }
            m.potassiumMg?.let { assertTrue("${f.name}: potassio $it", it in 0f..5000f) }
            m.magnesiumMg?.let { assertTrue("${f.name}: magnesio $it", it in 0f..1000f) }
            m.vitaminCMg?.let { assertTrue("${f.name}: vitamina C $it", it in 0f..500f) }
            m.vitaminAUg?.let { assertTrue("${f.name}: vitamina A $it", it in 0f..10000f) }
        }
    }

    @Test
    fun la_porzione_porta_vitamine_e_minerali_in_proporzione() {
        val spinaci = foods.first { it.name == "Spinaci" }
        val pasto = spinaci.portion(200)
        assertEquals(spinaci.micros!!.ironMg!! * 2, pasto.micros!!.ironMg!!, 0.001f)
        assertEquals(spinaci.saltPer100g!! * 2, pasto.salt!!, 0.001f)
        // E cambiando i grammi resta proporzionale
        assertEquals(spinaci.micros!!.ironMg!!, pasto.withGrams(100).micros!!.ironMg!!, 0.001f)
    }

    @Test
    fun la_data_di_oggi_ha_il_formato_anno_mese_giorno() {
        assertTrue(UnicumRepository.today().matches(Regex("""\d{4}-\d{2}-\d{2}""")))
    }
}
