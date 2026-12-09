package io.github.peol13.unicum.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Un cibo del piano: l'alimento com'era quando l'hai scelto (valori per 100 g, così il piano non dipende dal catalogo)
 * e i grammi, **facoltativi** (scelta dell'utente dell'1/12/2026): senza grammi le calorie si stimano con una porzione
 * tipica e si mostrano con "~".
 */
@Serializable
data class PlanFood(val food: Food, val grams: Int? = null) {
    val isEstimate: Boolean get() = grams == null
    /** I grammi per le calorie: quelli scritti, altrimenti la porzione tipica. */
    val usedGrams: Int get() = grams ?: MealPlan.typicalGrams(food)
    val meal: Meal get() = food.portion(usedGrams)
}

/**
 * Il piano dei pasti: per ogni giorno (yyyy-MM-dd) i pasti (tipo base: Colazione, Pranzo, Cena, "Altro" = spuntino) con
 * i loro cibi. [withQuantities] = come si aggiungono di base i cibi ("Con quantità" o "Solo cibi").
 */
@Serializable
data class MealPlanData(
    val days: Map<String, Map<String, List<PlanFood>>> = emptyMap(),
    val withQuantities: Boolean = true,
    /** La presentazione "Programma i pasti della settimana" è già stata vista. */
    val introDone: Boolean = false,
    /** Lista della spesa: per ogni settimana (lunedì yyyy-MM-dd) i cibi già presi o già in casa. */
    val shoppingDone: Map<String, List<String>> = emptyMap()
) {
    /**
     * Il piano è solo l'elenco dei cibi, senza grammi né calorie: dall'8/12/2026 sempre (scelta dell'utente: prima si
     * poteva scegliere "Con i pesi"). [withQuantities] e i grammi già salvati restano per i backup, ma non si usano.
     */
    val noWeights: Boolean get() = true
}

/** Totali di un pasto o di un giorno del piano; [estimates] = cibi senza grammi (calorie stimate). */
data class PlanTotals(val kcal: Int, val protein: Float, val carbs: Float, val fats: Float, val foods: Int, val estimates: Int) {
    val isEstimate: Boolean get() = estimates > 0
    operator fun plus(o: PlanTotals) = PlanTotals(kcal + o.kcal, protein + o.protein, carbs + o.carbs, fats + o.fats, foods + o.foods, estimates + o.estimates)

    companion object {
        val ZERO = PlanTotals(0, 0f, 0f, 0f, 0, 0)
        fun of(foods: List<PlanFood>): PlanTotals = foods.fold(ZERO) { t, f ->
            val m = f.meal
            t + PlanTotals(m.calories, m.protein, m.carbohydrates, m.fats, 1, if (f.isEstimate) 1 else 0)
        }
    }
}

/** Una riga della lista della spesa: grammi scritti in totale, volte senza quantità, volte in tutto. */
data class ShoppingItem(val name: String, val grams: Int, val withoutGrams: Int, val times: Int)

/**
 * Il piano alimentare della settimana (tab Pasti, 1.4.0): si scrive scegliendo i cibi dal catalogo, si vedono le calorie
 * di ogni giorno e, quando si registra un pasto, "Prendi dal piano" lo copia nel Diario. Preferenze `meal_plan`, nel backup.
 */
object MealPlan {
    private const val PREFS = "meal_plan"
    /** Quanti giorni passati si tengono (il piano è settimanale: il resto si pulisce da solo). */
    private const val KEEP_DAYS = 60L

    /** I pasti del piano nell'ordine della giornata. */
    val TYPES = listOf("Colazione", "Pranzo", MealTime.OTHER, "Cena")

    private lateinit var prefs: SharedPreferences
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    var data by mutableStateOf(MealPlanData())
        private set

    @Synchronized
    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        data = load(context)
    }

    fun load(context: Context): MealPlanData =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("data", null)
            ?.let { runCatching { json.decodeFromString(MealPlanData.serializer(), it) }.getOrNull() }
            ?: MealPlanData()

    private fun save(new: MealPlanData) {
        val oldest = DateUtils.today().minusDays(KEEP_DAYS).toString()
        val days = new.days
            .mapValues { (_, meals) -> meals.filterValues { it.isNotEmpty() } }
            .filter { (day, meals) -> meals.isNotEmpty() && day >= oldest }
        val oldestWeek = DateUtils.weekStart(DateUtils.today()).minusDays(KEEP_DAYS).toString()
        val done = new.shoppingDone.filter { (week, names) -> names.isNotEmpty() && week >= oldestWeek }
        data = new.copy(days = days, shoppingDone = done)
        if (::prefs.isInitialized) prefs.edit().putString("data", json.encodeToString(MealPlanData.serializer(), data)).apply()
    }

    /** Porzione tipica di un cibo senza grammi: la prima porzione nota, altrimenti 100 g. */
    fun typicalGrams(food: Food): Int = FoodPortions.of(food).firstOrNull()?.grams ?: 100

    /** Il tipo del piano per un pasto qualsiasi (uno spuntino con un nome proprio è "Altro"). */
    fun planType(mealType: String): String = MealTime.baseType(mealType)

    /** Nome da mostrare: "Altro" nel piano è lo spuntino. */
    fun label(type: String): String =
        if (type == MealTime.OTHER) io.github.peol13.unicum.i18n.tr("Spuntino") else MealTime.label(type)

    fun day(date: String): Map<String, List<PlanFood>> = data.days[date].orEmpty()

    fun meal(date: String, mealType: String): List<PlanFood> = day(date)[planType(mealType)].orEmpty()

    fun totals(date: String): PlanTotals = day(date).values.fold(PlanTotals.ZERO) { t, foods -> t + PlanTotals.of(foods) }

    fun hasDay(date: String): Boolean = day(date).values.any { it.isNotEmpty() }

    /** I pasti da mostrare in breve: colazione, pranzo e cena sempre, lo spuntino solo se ha qualcosa. */
    fun shownTypes(date: String): List<String> =
        TYPES.filter { it != MealTime.OTHER || meal(date, it).isNotEmpty() }

    /** Il pasto del piano come voci da registrare nel Diario (senza grammi = porzione tipica), tipo e orario dati. */
    fun mealsToLog(date: String, mealType: String, minute: Int?): List<Meal> =
        meal(date, mealType).map { it.food.portion(it.usedGrams, mealType, minute) }

    /**
     * La lista della spesa dei giorni [dates]: per ogni cibo i grammi scritti in totale e quante volte compare senza
     * quantità, dal più presente.
     */
    fun shoppingList(dates: List<String>): List<ShoppingItem> =
        dates.flatMap { d -> day(d).values.flatten() }
            .groupBy { it.food.name }
            .map { (name, foods) -> ShoppingItem(name, foods.sumOf { it.grams ?: 0 }, foods.count { it.grams == null }, foods.size) }
            .sortedWith(compareByDescending<ShoppingItem> { it.times }.thenBy { it.name })

    fun setMeal(date: String, mealType: String, foods: List<PlanFood>) {
        val type = planType(mealType)
        val day = day(date).toMutableMap().apply { if (foods.isEmpty()) remove(type) else put(type, foods) }
        save(data.copy(days = data.days.toMutableMap().apply { put(date, day) }))
    }

    /** Cibi della lista della spesa già presi (o già in casa) nella settimana dal lunedì [monday]. */
    fun shoppingDone(monday: LocalDate): Set<String> = data.shoppingDone[monday.toString()].orEmpty().toSet()

    /** Segna o toglie la spunta "preso / già in casa" da un cibo della lista della spesa. */
    fun toggleShopping(monday: LocalDate, name: String) {
        val week = monday.toString()
        val now = data.shoppingDone[week].orEmpty()
        val next = if (name in now) now - name else now + name
        save(data.copy(shoppingDone = data.shoppingDone.toMutableMap().apply { put(week, next) }))
    }

    /** Toglie tutte le spunte della lista della spesa della settimana. */
    fun clearShopping(monday: LocalDate) =
        save(data.copy(shoppingDone = data.shoppingDone - monday.toString()))

    fun setWithQuantities(on: Boolean) = save(data.copy(withQuantities = on, introDone = true))

    fun finishIntro() = save(data.copy(introDone = true))

    /** Copia i 7 giorni dal lunedì [from] sui 7 dal lunedì [to] (i giorni senza piano non cancellano niente). */
    fun copyWeek(from: LocalDate, to: LocalDate) {
        val days = data.days.toMutableMap()
        for (i in 0L until 7L) {
            val src = data.days[from.plusDays(i).toString()] ?: continue
            if (src.isNotEmpty()) days[to.plusDays(i).toString()] = src
        }
        save(data.copy(days = days))
    }

    /**
     * Il piano di una settimana da quello che hai mangiato davvero: [eaten] = giorno della settimana di partenza (0 =
     * lunedì) → pasti registrati. Ogni pasto diventa il pasto del piano dello stesso giorno della settimana dal lunedì [to].
     */
    fun copyEaten(eaten: Map<Int, List<Meal>>, foodsByName: Map<String, Food>, to: LocalDate) {
        val days = data.days.toMutableMap()
        eaten.forEach { (i, meals) ->
            val plan = fromMeals(meals, foodsByName)
            if (plan.isNotEmpty()) days[to.plusDays(i.toLong()).toString()] = plan
        }
        save(data.copy(days = days))
    }

    /**
     * Pasti registrati → pasti del piano: ogni voce col suo alimento (se si conosce) o ricostruita dalle kcal e dai macro
     * della voce, con i grammi mangiati.
     */
    fun fromMeals(meals: List<Meal>, foodsByName: Map<String, Food>): Map<String, List<PlanFood>> =
        meals.groupBy { planType(it.mealType) }.mapValues { (_, list) ->
            list.map { m ->
                val g = m.quantityGrams.takeIf { it > 0 }
                val food = foodsByName[m.name] ?: run {
                    val per = if (g != null) 100f / g else 1f
                    Food(m.name, (m.calories * per).roundToInt(), m.protein * per, m.carbohydrates * per, m.fats * per)
                }
                PlanFood(food, g)
            }
        }

    fun importBackup(incoming: MealPlanData) = save(incoming)
}
