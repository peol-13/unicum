package io.github.peol13.unicum.data

import android.content.Context
import io.github.peol13.unicum.data.db.DrinkEntity
import io.github.peol13.unicum.data.db.MealEntity
import io.github.peol13.unicum.data.db.UnicumDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.math.roundToInt

/** Acqua e caffeina del giorno mostrato, con quanto serve per la curva della caffeina. */
data class DrinkDay(
    val date: String = "",
    /** Bevande registrate nel giorno, in ordine di orario. */
    val drinks: List<Drink> = emptyList(),
    /** Acqua registrata dentro i pasti del giorno ("Acqua" del catalogo). */
    val mealWaterMl: Int = 0,
    /** Caffeina dei pasti del giorno (caffè, tè, cola, cioccolato fondente...). */
    val mealCaffeine: List<CaffeineDose> = emptyList(),
    /** Dosi del giorno prima (bevande e pasti): un caffè della sera prima conta ancora la mattina. */
    val previousDoses: List<CaffeineDose> = emptyList(),
    /** Ora abituale di andare a letto (minuto della notte, oltre 1440 = dopo mezzanotte). */
    val bedMinute: Int = 23 * 60,
    /** I due tipi con caffeina proposti dal pulsante rapido. */
    val quickCaffeine: List<DrinkKinds.Kind> = DrinkKinds.quickCaffeine(emptyList())
) {
    val waterMl: Int get() = drinks.sumOf { it.waterMl } + mealWaterMl
    val caffeineMg: Int get() = (drinks.sumOf { it.caffeineMg.toDouble() } + mealCaffeine.sumOf { it.mg }).roundToInt()
    val todayDoses: List<CaffeineDose> get() = drinks.filter { it.caffeineMg > 0 }.map { CaffeineDose(it.takenAt, it.caffeineMg.toDouble()) } + mealCaffeine
    val allDoses: List<CaffeineDose> get() = previousDoses + todayDoses
    val bedtime: Long get() = Caffeine.bedtimeOf(LocalDate.parse(date.ifEmpty { LocalDate.now().toString() }), bedMinute)
}

/** Un giorno nello storico: acqua bevuta, caffeina e obiettivo. */
data class DrinkHistoryDay(val date: LocalDate, val waterMl: Int, val caffeineMg: Int, val goalMl: Int, val tracked: Boolean)

/** Lettura dal database di bevande, storico e incroci (su Dispatchers.IO). */
object DrinkData {
    private fun dao(context: Context) = UnicumDatabase.get(context).dao()

    private fun DrinkEntity.toDrink() = Drink(id, date, takenAt, kind, ml, caffeineMg)

    private fun mealDoses(meals: List<MealEntity>): List<CaffeineDose> = meals.mapNotNull { m ->
        val mg = MealDrinks.caffeineMg(m.foodName, m.grams.roundToInt())
        if (mg <= 0) null else CaffeineDose(m.createdAt, mg)
    }

    suspend fun loadDay(context: Context, date: String, nights: List<SleepNight>): DrinkDay = withContext(Dispatchers.IO) {
        val d = dao(context)
        val prev = LocalDate.parse(date).minusDays(1).toString()
        val drinks = d.drinksBetween(prev, date).map { it.toDrink() }
        val meals = d.mealsBetween(prev, date).first()
        val (today, yesterday) = drinks.partition { it.date == date }
        val (mealsToday, mealsYesterday) = meals.partition { it.date == date }
        DrinkDay(
            date = date,
            drinks = today.sortedBy { it.takenAt },
            mealWaterMl = mealsToday.sumOf { MealDrinks.waterMl(it.foodName, it.grams.roundToInt()) },
            mealCaffeine = mealDoses(mealsToday),
            previousDoses = yesterday.filter { it.caffeineMg > 0 }.map { CaffeineDose(it.takenAt, it.caffeineMg.toDouble()) } +
                mealDoses(mealsYesterday),
            bedMinute = Caffeine.usualBedMinute(nights.sortedBy { it.startMillis }),
            quickCaffeine = DrinkKinds.quickCaffeine(d.topCaffeineKinds(LocalDate.parse(date).minusDays(30).toString()))
        )
    }

    suspend fun insert(context: Context, drink: Drink): Long = withContext(Dispatchers.IO) {
        dao(context).insertDrinks(listOf(DrinkEntity(0, drink.date, drink.takenAt, drink.kind, drink.ml, drink.caffeineMg))).first()
    }

    suspend fun delete(context: Context, id: Long) = withContext(Dispatchers.IO) { dao(context).deleteDrinkById(id) }

    /** Gli ultimi [days] giorni fino a [end]: acqua (bevande e pasti), caffeina e obiettivo di ognuno. */
    suspend fun history(context: Context, days: Int, end: LocalDate): List<DrinkHistoryDay> = withContext(Dispatchers.IO) {
        val d = dao(context)
        val from = end.minusDays(days - 1L)
        val drinks = d.drinksBetween(from.toString(), end.toString()).groupBy { it.date }
        val meals = d.mealsBetween(from.toString(), end.toString()).first().groupBy { it.date }
        val minutes = d.activitiesBetween(from.toString(), end.toString()).first().groupBy { it.date }
            .mapValues { (_, a) -> a.sumOf { it.durationMinutes } }
        (0 until days).map { i ->
            val day = from.plusDays(i.toLong())
            val key = day.toString()
            val dr = drinks[key].orEmpty()
            val ml = meals[key].orEmpty()
            DrinkHistoryDay(
                date = day,
                waterMl = dr.sumOf { if (DrinkKinds.isWater(it.kind)) it.ml else 0 } + ml.sumOf { MealDrinks.waterMl(it.foodName, it.grams.roundToInt()) },
                caffeineMg = (dr.sumOf { it.caffeineMg.toDouble() } + mealDoses(ml).sumOf { it.mg }).roundToInt(),
                goalMl = UserSettings.waterGoalMl(minutes[key] ?: 0),
                tracked = dr.isNotEmpty()
            )
        }
    }

    /** Gli incroci di caffeina e acqua con sonno, HRV e corse degli ultimi [days] giorni. */
    suspend fun insights(context: Context, end: LocalDate, days: Int = 90): List<DrinkInsight> = withContext(Dispatchers.IO) {
        val d = dao(context)
        val from = end.minusDays(days - 1L)
        val drinks = d.drinksBetween(from.minusDays(1).toString(), end.toString())
        val meals = d.mealsBetween(from.minusDays(1).toString(), end.toString()).first()
        val doses = drinks.filter { it.caffeineMg > 0 }.map { CaffeineDose(it.takenAt, it.caffeineMg.toDouble()) } + mealDoses(meals)
        val hist = history(context, days, end)
        // Le notti arrivano fino al mattino dopo l'ultimo giorno
        val health = UnicumRepository.loadHealth(context, days + 1, end.plusDays(1).toString())
        val hrv = health.metrics[MetricType.HRV_NIGHT].orEmpty().mapKeys { LocalDate.parse(it.key) }
        val runs = loadRuns(context, from, end)
        DrinkInsights.compute(
            DrinkInsights.Input(
                trackedDays = hist.filter { it.tracked }.map { it.date }.toSet(),
                doses = doses,
                waterMl = hist.filter { it.tracked }.associate { it.date to it.waterMl },
                waterGoalMl = hist.associate { it.date to it.goalMl },
                nights = health.sleep,
                hrv = hrv,
                runs = runs
            )
        )
    }

    /** Le corse del periodo con distanza e battito, con la correzione a mano e lo sforzo percepito. */
    private suspend fun loadRuns(context: Context, from: LocalDate, end: LocalDate): List<RunSample> {
        val all = UnicumRepository.loadWorkoutSummaries(context).filter {
            Sport.ofWorkout(it.type)?.family == Sport.Family.RUN && it.date >= from.toString() && it.date <= end.toString()
        }
        if (all.isEmpty()) return emptyList()
        val feedback = runCatching { RunFeedback.load(context, all) }.getOrDefault(emptyMap())
        return all.mapNotNull { raw ->
            val f = feedback[raw.externalId]?.feedback
            val w = raw.corrected(f)
            val meters = w.distanceM ?: return@mapNotNull null
            val hr = w.avgHr ?: return@mapNotNull null
            if (w.movingSeconds < 10 * 60 || meters < 1000 || hr < 60) return@mapNotNull null
            RunSample(w.startMillis, meters / (hr * w.movingSeconds / 60.0), f?.rpe)
        }
    }
}
