package io.github.peol13.unicum.data

import io.github.peol13.unicum.data.db.FoodEntity
import io.github.peol13.unicum.data.db.customFoodKey
import io.github.peol13.unicum.data.db.toCustomEntity
import io.github.peol13.unicum.data.db.toFood
import android.content.Context
import android.content.SharedPreferences
import io.github.peol13.unicum.data.db.ActivityEntity
import io.github.peol13.unicum.data.db.DailyMetricEntity
import io.github.peol13.unicum.data.db.DrinkEntity
import io.github.peol13.unicum.data.db.SleepEntity
import io.github.peol13.unicum.data.db.MealEntity
import io.github.peol13.unicum.data.db.UnicumDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

data class DaySummary(
    val date: String,
    val kcalIn: Int,
    val activityMinutes: Int,
    val activityKcal: Int
)

object UnicumRepository {
    private const val PREFS_NAME = "unicum_persistence_prefs"
    private const val KEY_MEALS = "key_persisted_meals"
    private const val KEY_ACTIVITIES = "key_persisted_activities"
    private const val KEY_MIGRATED = "key_migrated_to_room"
    private const val KEY_NUTRIENT_BACKFILL = "key_catalog_nutrients_backfill"

    fun today(): String = DateUtils.today().toString()

    private fun dao(context: Context) = UnicumDatabase.get(context).dao()

    // ==============================
    // PASTI
    // ==============================

    suspend fun loadMeals(context: Context, date: String): List<Meal> =
        dao(context).mealsForDate(date).first().map { it.toMeal() }.sortedBy { it.minuteOfDay ?: 0 }

    /** Salva i pasti del giorno [date] e restituisce gli id assegnati. */
    suspend fun insertMeals(context: Context, date: String, meals: List<Meal>): List<Long> = withContext(Dispatchers.IO) {
        dao(context).insertMeals(meals.map { it.toEntity(date) })
    }

    /** Aggiorna quantità (con kcal e macro), tipo e orario di un alimento già registrato. */
    suspend fun updateMeal(context: Context, date: String, meal: Meal) = withContext(Dispatchers.IO) {
        dao(context).updateMeal(
            id = meal.id,
            mealType = meal.mealType,
            grams = meal.quantityGrams.toFloat(),
            kcal = meal.calories.toFloat(),
            protein = meal.protein,
            carbs = meal.carbohydrates,
            fats = meal.fats,
            fiber = meal.fiber,
            sugars = meal.sugars,
            salt = meal.salt,
            time = MealTime.toMillis(date, meal.minuteOfDay ?: MealTime.now()),
            ironMg = meal.micros?.ironMg,
            calciumMg = meal.micros?.calciumMg,
            potassiumMg = meal.micros?.potassiumMg,
            magnesiumMg = meal.micros?.magnesiumMg,
            vitaminCMg = meal.micros?.vitaminCMg,
            vitaminAUg = meal.micros?.vitaminAUg
        )
    }

    suspend fun mealEntities(context: Context, ids: List<Long>): List<MealEntity> = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) emptyList() else dao(context).mealsByIds(ids)
    }

    suspend fun mealEntitiesBetween(context: Context, from: String, to: String): List<MealEntity> =
        withContext(Dispatchers.IO) { dao(context).mealsBetween(from, to).first() }

    /** Allenamenti e attività (a mano e importati) dei giorni da [from] a [to]. */
    suspend fun activityEntitiesBetween(context: Context, from: String, to: String): List<ActivityEntity> =
        withContext(Dispatchers.IO) { dao(context).activitiesBetween(from, to).first() }

    /** Acqua e caffeina bevute fuori dai pasti dei giorni da [from] a [to]. */
    suspend fun drinkEntitiesBetween(context: Context, from: String, to: String): List<DrinkEntity> =
        withContext(Dispatchers.IO) { dao(context).drinksBetween(from, to) }

    suspend fun deleteMeal(context: Context, id: Long) = withContext(Dispatchers.IO) {
        dao(context).deleteMealById(id)
    }

    // ==============================
    // ATTIVITÀ
    // ==============================

    suspend fun loadActivities(context: Context, date: String): List<Activity> =
        dao(context).activitiesForDate(date).first().map { it.toActivity() }

    suspend fun insertActivity(context: Context, date: String, activity: Activity) =
        insertActivities(context, date, listOf(activity))

    suspend fun insertActivities(context: Context, date: String, activities: List<Activity>) = withContext(Dispatchers.IO) {
        dao(context).insertActivities(activities.map { it.toEntity(date) })
    }

    suspend fun deleteActivity(context: Context, id: Long) = withContext(Dispatchers.IO) {
        dao(context).deleteActivityById(id)
    }

    /**
     * Giorni (yyyy-MM-dd) tra [from] e [to] con un allenamento vero: scritto a mano o con i dettagli di Health Connect.
     * Le camminate automatiche restano fuori (non hanno dettagli).
     */
    suspend fun trainedDays(context: Context, from: String, to: String): Set<String> = withContext(Dispatchers.IO) {
        val dao = dao(context)
        val details = dao.workoutDetailIds().toSet()
        dao.activitiesBetween(from, to).first()
            .filter { it.source == "manual" || it.externalId in details }
            .map { it.date }
            .toSet()
    }

    /** Minuti di allenamento vero (come [trainedDays]) per giorno tra [from] e [to]. */
    suspend fun trainingMinutesByDay(context: Context, from: String, to: String): Map<String, Int> = withContext(Dispatchers.IO) {
        val dao = dao(context)
        val details = dao.workoutDetailIds().toSet()
        dao.activitiesBetween(from, to).first()
            .filter { it.source == "manual" || it.externalId in details }
            .groupBy { it.date }
            .mapValues { (_, l) -> l.sumOf { it.durationMinutes } }
    }

    // ==============================
    // ULTIMI 7 GIORNI (per grafici e trend)
    // ==============================

    /** Le ultime [n] date (formato yyyy-MM-dd) che finiscono con [end], dalla più vecchia a [end]. */
    fun lastDays(n: Int, end: String = today()): List<String> =
        DateUtils.lastDays(n, DateUtils.parse(end))

    /** Riepilogo giornaliero dei 7 giorni che finiscono con [end], dal più vecchio a [end]. */
    suspend fun loadWeek(context: Context, end: String = today()): List<DaySummary> = withContext(Dispatchers.IO) {
        val days = lastDays(7, end)
        val from = days.first()
        val to = days.last()
        val meals = dao(context).mealsBetween(from, to).first().groupBy { it.date }
        val activities = dao(context).activitiesBetween(from, to).first().groupBy { it.date }
        days.map { d ->
            DaySummary(
                date = d,
                kcalIn = meals[d].orEmpty().sumOf { it.kcal.toDouble() }.roundToInt(),
                activityMinutes = activities[d].orEmpty().sumOf { it.durationMinutes },
                activityKcal = activities[d].orEmpty().sumOf { it.kcal }
            )
        }
    }

    // ==============================
    // PRODOTTI ONLINE SALVATI (Open Food Facts)
    // ==============================

    /** Salva in locale i prodotti con codice a barre che l'utente ha usato: così si ritrovano anche senza internet. */
    suspend fun cacheOnlineFoods(context: Context, foods: List<Food>) = withContext(Dispatchers.IO) {
        val rows = foods.filter { it.barcode != null }.map { it.toEntity() }
        if (rows.isNotEmpty()) dao(context).upsertFoods(rows)
    }

    /**
     * Prodotti salvati che corrispondono alla ricerca, con le stesse regole del catalogo (plurali, sinonimi…):
     * SQL prefiltra con la forma base della parola più lunga, poi [FoodCatalog.filter] decide e ordina.
     */
    suspend fun searchCachedFoods(context: Context, query: String): List<Food> = withContext(Dispatchers.IO) {
        val key = FoodCatalog.sqlKeyword(query)
        val rows = if (key == null) dao(context).recentCachedFoods()
        else dao(context).cachedFoodsLike(key.replace("%", "").replace("_", ""))
        FoodCatalog.filter(query, rows.map { it.toFood() }) { f -> listOfNotNull(f.name, f.brand).joinToString(" ") }.take(50)
    }

    /** Un prodotto già salvato in locale, cercato per codice a barre. */
    suspend fun cachedFoodByBarcode(context: Context, barcode: String): Food? = withContext(Dispatchers.IO) {
        dao(context).foodById(OpenFoodFacts.ID_PREFIX + barcode)?.toFood()
    }

    /** Nome, pasto e giorno di ogni voce registrata: per ordinare gli alimenti per uso ([FoodUsage]). */
    suspend fun foodUsage(context: Context): List<UsageRow> = withContext(Dispatchers.IO) { dao(context).usageRows() }

    /**
     * Gli alimenti con questi nomi, nello stesso ordine: catalogo e personali, poi prodotti salvati, altrimenti
     * ricostruiti dall'ultima voce registrata (per 100 g).
     */
    suspend fun foodsNamed(context: Context, names: List<String>): List<Food> = withContext(Dispatchers.IO) {
        if (names.isEmpty()) return@withContext emptyList()
        val d = dao(context)
        val cached = d.foodsByNames(names).map { it.toFood() }.associateBy { it.name }
        val missing = names.filter { UserSettings.findFood(it) == null && it !in cached }.toSet()
        val guesses = if (missing.isEmpty()) emptyMap()
        else d.latestEntryPerFood().filter { it.foodName in missing }.associateBy { it.foodName }
        names.mapNotNull { n -> UserSettings.findFood(n) ?: cached[n] ?: guesses[n]?.toFoodGuess() }
    }

    /** Tutti gli alimenti già registrati almeno una volta, dal più recente: nella ricerca vengono per primi. */
    suspend fun usedFoods(context: Context): List<Food> = withContext(Dispatchers.IO) {
        val d = dao(context)
        val rows = d.latestEntryPerFood()
        val cached = rows.map { it.foodName }.chunked(500).flatMap { d.foodsByNames(it) }.map { it.toFood() }.associateBy { it.name }
        rows.mapNotNull { r -> UserSettings.findFood(r.foodName) ?: cached[r.foodName] ?: r.toFoodGuess() }
    }

    /** L'ultima quantità in grammi registrata per ogni alimento (nome → grammi). */
    suspend fun lastGrams(context: Context): Map<String, Int> = withContext(Dispatchers.IO) {
        dao(context).latestEntryPerFood().filter { it.grams > 0f }.associate { it.foodName to Math.round(it.grams) }
    }

    /** I nomi propri già dati ai pasti "Altro", dal più recente. */
    suspend fun otherMealNames(context: Context): List<String> = withContext(Dispatchers.IO) {
        dao(context).recentMealTypes().mapNotNull { MealTime.customName(it) }.distinctBy { it.lowercase() }.take(8)
    }

    private fun MealEntity.toFoodGuess(): Food? {
        if (grams <= 0f) return null
        val k = 100f / grams
        return Food(
            name = foodName,
            caloriesPer100g = (kcal * k).roundToInt(),
            proteinPer100g = protein * k,
            carbsPer100g = carbs * k,
            fatsPer100g = fats * k,
            fiberPer100g = fiber?.times(k),
            sugarsPer100g = sugars?.times(k),
            saltPer100g = salt?.times(k),
            micros = micros?.scaled(k)
        )
    }

    // ==============================
    // ALIMENTI PERSONALI
    // ==============================

    /** Gli alimenti creati dall'utente, dal più recente. */
    suspend fun loadCustomFoods(context: Context): List<Food> = withContext(Dispatchers.IO) {
        dao(context).allCustomFoods().map { it.toFood() }
    }

    /**
     * Salva (o aggiorna, a parità di nome) degli alimenti personali. Con [keepExisting] quelli già presenti non
     * si toccano (importazioni, migrazione dalle preferenze); l'ordine di [foods] è dal più recente.
     */
    suspend fun saveCustomFoods(context: Context, foods: List<Food>, keepExisting: Boolean = false) = withContext(Dispatchers.IO) {
        val d = dao(context)
        val known = if (keepExisting) d.customFoodKeys().toHashSet() else emptySet()
        val now = System.currentTimeMillis()
        val rows = foods.filter { it.name.isNotBlank() && customFoodKey(it.name) !in known }
            .distinctBy { customFoodKey(it.name) }
            .mapIndexed { i, f -> f.toCustomEntity(now - i) }   // il primo resta il più recente
        if (rows.isNotEmpty()) d.upsertCustomFoods(rows)
    }

    /**
     * Una tantum: gli alimenti personali che stavano nelle preferenze ([prefs], chiave `custom_foods`) passano nel
     * database. La chiave si toglie solo dopo che i dati sono entrati; se il JSON è illeggibile resta dov'è.
     */
    suspend fun migrateCustomFoodsFromPrefs(
        context: Context,
        prefs: SharedPreferences = context.getSharedPreferences("unicum_settings", Context.MODE_PRIVATE)
    ) = withContext(Dispatchers.IO) {
        val json = prefs.getString("custom_foods", null) ?: return@withContext
        val foods = runCatching { Json.decodeFromString<List<Food>>(json) }.getOrNull() ?: return@withContext
        saveCustomFoods(context, foods, keepExisting = true)
        prefs.edit().remove("custom_foods").commit()
    }

    // ==============================
    // BACKUP
    // ==============================

    /** [includeNotion]: aggiunge token e database di Notion (esportazione a mano se scelto, backup automatico se acceso). */
    suspend fun exportBackup(context: Context, includeNotion: Boolean = false): String = withContext(Dispatchers.IO) {
        val d = dao(context)
        val notion = if (includeNotion) { NotionPlan.init(context); NotionPlan.exportConnection() } else null
        BackupCodec.encode(
            BackupCodec.build(
                // Gli alimenti personali dal database (non dalla memoria: ad app chiusa non sono ancora caricati)
                d.allMeals(), d.allActivities(), d.allFoods(),
                UserSettings.exportSettings().copy(customFoods = d.allCustomFoods().map { it.toFood() }),
                System.currentTimeMillis(),
                Shoes.data, loadWorkoutFeedback(context), localSessions(context), exportReminders(context),
                RunGoalStore.load(context), LocalPlan.load(context), notion, d.allDrinks(),
                PlanEdits.load(context), MealPlan.load(context), savedRoutes(context), CycleStore.load(context)
            )
        )
    }

    /** Solo il percorso del JSON di un dettaglio (le serie si saltano senza costruirle). */
    @kotlinx.serialization.Serializable
    private class RouteOnly(val route: List<RoutePoint> = emptyList())

    /** I percorsi GPS salvati nell'app (id della sessione → punti), per il backup. */
    private fun savedRoutes(context: Context): Map<String, List<RoutePoint>> {
        val d = dao(context)
        return d.workoutDetailIds().mapNotNull { id ->
            val json = d.workoutDetailJson(id) ?: return@mapNotNull null
            val route = runCatching { workoutJson.decodeFromString(RouteOnly.serializer(), json).route }.getOrNull()
            route?.takeIf { it.size >= 2 }?.let { id to it }
        }.toMap()
    }

    /** Cosa entrerebbe dal file [file] senza duplicare quanto c'è già. */
    suspend fun planImport(context: Context, file: BackupFile): BackupCodec.Plan = withContext(Dispatchers.IO) {
        val d = dao(context)
        val local = localSessions(context)
        val feedback = BackupCodec.feedbackChanges(file.pending, local, loadWorkoutFeedback(context))
        val routes = if (file.routes.isEmpty()) 0 else BackupCodec.routeChanges(file.pending, local, savedRoutes(context).keys)
        NotionPlan.init(context)
        BackupCodec.plan(
            file, d.allMeals(), d.allActivities(), d.allFoods().map { it.id }.toSet(), feedback, NotionPlan.connected, d.allDrinks(), routes
        )
    }

    /** Le sessioni di Health Connect salvate, per abbinare sensazioni e scarpe di un backup. */
    private fun localSessions(context: Context): List<BackupSession> =
        dao(context).allWorkoutSummaries().mapNotNull { decodeDetail(it) }
            .map { BackupSession(it.externalId, it.type, it.source, it.startMillis) }

    private fun exportReminders(context: Context) = BackupReminders(
        minutes = MealReminders.types.associateWith { MealReminders.minuteOf(context, it) ?: -1 },
        recoveryAlerts = RecoveryAlertNotifier.isEnabled(context),
        weeklySummary = WeeklySummary.isEnabled(context)
    )

    private fun pendingPrefs(context: Context) = context.applicationContext.getSharedPreferences("backup_pending", Context.MODE_PRIVATE)

    /** I percorsi in attesa possono essere qualche MB: stanno in un file, non nelle preferenze. */
    private fun pendingRoutesFile(context: Context) = java.io.File(context.applicationContext.filesDir, "backup_pending_routes.json")

    private fun loadPending(context: Context): BackupPending {
        val main = runCatching {
            workoutJson.decodeFromString(BackupPending.serializer(), pendingPrefs(context).getString("data", null) ?: "{}")
        }.getOrDefault(BackupPending())
        val routes = runCatching {
            pendingRoutesFile(context).takeIf { it.exists() }?.let { workoutJson.decodeFromString(BackupPending.serializer(), it.readText()) }
        }.getOrNull() ?: return main
        return main + routes
    }

    private fun savePending(context: Context, p: BackupPending) {
        val mainIds = p.runFeedback.map { it.id }.toSet() + p.shoeRuns.keys
        val main = p.copy(sessions = p.sessions.filter { it.id in mainIds }, routes = emptyList())
        pendingPrefs(context).edit().apply {
            if (main.isEmpty) remove("data") else putString("data", workoutJson.encodeToString(BackupPending.serializer(), main))
        }.commit()
        val file = pendingRoutesFile(context)
        if (p.routes.isEmpty()) file.delete()
        else {
            val routeIds = p.routes.map { it.id }.toSet()
            val tmp = java.io.File(file.path + ".tmp")
            tmp.writeText(workoutJson.encodeToString(BackupPending.serializer(), BackupPending(p.sessions.filter { it.id in routeIds }, routes = p.routes)))
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }
    }

    /**
     * Assegna sensazioni e scarpe di un backup alle corse arrivate da Health Connect: subito dopo l'importazione
     * e dopo ogni sincronizzazione, finché non restano più corse in attesa.
     */
    suspend fun resolvePendingBackup(context: Context) = withContext(Dispatchers.IO) {
        val pending = loadPending(context)
        if (pending.isEmpty) return@withContext
        val r = BackupCodec.resolve(pending, localSessions(context))
        val existing = loadWorkoutFeedback(context)
        r.feedback.forEach { (id, f) ->
            val merged = BackupCodec.mergeFeedback(existing[id], f)
            if (merged != existing[id]) saveWorkoutFeedback(context, id, merged)
        }
        if (r.shoeRuns.isNotEmpty()) withContext(Dispatchers.Main) { Shoes.init(context); Shoes.importRuns(r.shoeRuns) }
        // Percorsi: solo dove l'app non ne ha già uno; orari spostati se la sessione di qui inizia un po' prima o dopo
        if (r.routes.isNotEmpty()) {
            val starts = pending.sessions.associate { it.id to it.startMillis }
            val restored = r.routes.mapNotNull { (id, e) ->
                val detail = decodeDetail(dao(context).workoutDetailJson(id))?.takeIf { it.route.size < 2 } ?: return@mapNotNull null
                val shift = ((starts[e.id] ?: detail.startMillis) - detail.startMillis) / 1000
                val points = RouteCodec.decode(e.points).map { it.copy(t = (it.t + shift).toInt()) }
                if (points.size < 2) null else detail.copy(route = points, routeStatus = RouteStatus.DATA)
            }
            saveWorkoutDetails(context, restored)
        }
        savePending(context, r.left)
    }

    suspend fun applyImport(context: Context, file: BackupFile, plan: BackupCodec.Plan) = withContext(Dispatchers.IO) {
        with(BackupCodec) {
            val d = dao(context)
            if (plan.newMeals.isNotEmpty()) d.insertMeals(plan.newMeals.map { it.toEntity() })
            if (plan.newActivities.isNotEmpty()) d.insertActivities(plan.newActivities.map { it.toEntity() })
            if (plan.newFoods.isNotEmpty()) d.upsertFoods(plan.newFoods.map { it.toEntity() })
            if (plan.newDrinks.isNotEmpty()) d.insertDrinks(plan.newDrinks.map { it.toEntity() })
        }
        file.settings?.let { withContext(Dispatchers.Main) { UserSettings.importSettings(it) } }
        // Le scarpe; le corse in cui sono state usate passano dall'abbinamento delle sessioni (qui sotto)
        file.shoes?.let { withContext(Dispatchers.Main) { Shoes.init(context); Shoes.importData(it.copy(runs = emptyMap())) } }
        file.runGoals?.let { withContext(Dispatchers.Main) { RunGoalStore.init(context); RunGoalStore.importGoals(it) } }
        file.localPlan?.let { withContext(Dispatchers.Main) { LocalPlan.init(context); LocalPlan.importBackup(it) } }
        file.planEdits?.let { withContext(Dispatchers.Main) { PlanEdits.init(context); PlanEdits.importBackup(it) } }
        file.mealPlan?.let { withContext(Dispatchers.Main) { MealPlan.init(context); MealPlan.importBackup(it) } }
        file.cycle?.let { withContext(Dispatchers.Main) { CycleStore.init(context); CycleStore.importBackup(it) } }
        if (plan.hasNotion) file.notion?.let { n ->
            val error = withContext(Dispatchers.Main) { NotionPlan.init(context); NotionPlan.importConnection(n) }
            if (error == null) NotionPlan.sync(context)
        }
        file.reminders?.let { r ->
            r.minutes.forEach { (type, minute) -> if (type in MealReminders.types) MealReminders.set(context, type, minute.takeIf { it in 0 until 24 * 60 }) }
            RecoveryAlertNotifier.setEnabled(context, r.recoveryAlerts)
            WeeklySummary.setEnabled(context, r.weeklySummary)
        }
        // Sensazioni e scarpe delle corse: subito quelle già sincronizzate, le altre dopo la sincronizzazione
        if (!file.pending.isEmpty) {
            savePending(context, loadPending(context) + file.pending)
            resolvePendingBackup(context)
        }
    }

    /**
     * Unione dei soli dati dal backup di un altro dispositivo (sincronizzazione sul cloud): pasti, allenamenti, alimenti,
     * bevande e sensazioni/percorsi delle corse. Impostazioni, scarpe, obiettivi, programmi, Notion e promemoria non si toccano.
     */
    suspend fun applySync(context: Context, file: BackupFile, plan: BackupCodec.Plan) = withContext(Dispatchers.IO) {
        with(BackupCodec) {
            val d = dao(context)
            if (plan.newMeals.isNotEmpty()) d.insertMeals(plan.newMeals.map { it.toEntity() })
            if (plan.newActivities.isNotEmpty()) d.insertActivities(plan.newActivities.map { it.toEntity() })
            if (plan.newFoods.isNotEmpty()) d.upsertFoods(plan.newFoods.map { it.toEntity() })
            if (plan.newDrinks.isNotEmpty()) d.insertDrinks(plan.newDrinks.map { it.toEntity() })
        }
        val pending = file.pending.copy(shoeRuns = emptyMap())
        if (!pending.isEmpty) {
            savePending(context, loadPending(context) + pending)
            resolvePendingBackup(context)
        }
    }

    /** Corse del backup ancora in attesa della sincronizzazione. */
    suspend fun pendingBackupRuns(context: Context): Int = withContext(Dispatchers.IO) {
        loadPending(context).let { p -> (p.runFeedback.map { it.id } + p.shoeRuns.keys + p.routes.map { it.id }).distinct().size }
    }

    // ==============================
    // SETTIMANA (Statistiche)
    // ==============================

    /**
     * Una notte per giorno: la sessione più lunga dice qual è la notte (non un pisolino); tra le copie della stessa
     * notte scritte da più app (sessioni che si sovrappongono) vince la fonte preferita, poi la più lunga.
     */
    internal fun pickNight(sessions: List<SleepEntity>): SleepEntity {
        val longest = sessions.maxBy { it.endMillis - it.startMillis }
        return sessions.filter { it.startMillis < longest.endMillis && longest.startMillis < it.endMillis }
            .sortedWith(compareBy<SleepEntity> { SourceInfo.rank(it.source) }.thenByDescending { it.durationMinutes })
            .first()
    }

    /** Un pisolino dura al massimo così (tempo a letto); sessioni più lunghe fuori dalla notte sono un'altra notte. */
    internal const val NAP_MAX_MINUTES = 4 * 60

    /**
     * I pisolini del giorno di [night]: le altre sessioni dello stesso giorno che non si sovrappongono alla notte e durano
     * al massimo [NAP_MAX_MINUTES]. Lo stesso pisolino scritto da più app vale una volta (prima la fonte preferita).
     */
    internal fun pickNaps(night: SleepEntity, sessions: List<SleepEntity>): List<Nap> {
        fun overlaps(a: Long, b: Long, c: Long, d: Long) = a < d && c < b
        val kept = mutableListOf<SleepEntity>()
        sessions.asSequence()
            .filter { it !== night && it.externalId != night.externalId }
            .filter { (it.endMillis - it.startMillis) / 60_000 in 1..NAP_MAX_MINUTES.toLong() }
            .filter { !overlaps(it.startMillis, it.endMillis, night.startMillis, night.endMillis) }
            .sortedWith(compareBy<SleepEntity> { SourceInfo.rank(it.source) }.thenByDescending { it.durationMinutes })
            .forEach { s -> if (kept.none { overlaps(s.startMillis, s.endMillis, it.startMillis, it.endMillis) }) kept += s }
        return kept.sortedBy { it.startMillis }.map { Nap(it.startMillis, it.endMillis, it.durationMinutes, it.source) }
    }

    /** I sette giorni da lunedì a domenica della settimana che inizia a [monday]. */
    suspend fun loadWeekStats(context: Context, monday: java.time.LocalDate): List<WeekDay> =
        loadDays(context, DateUtils.weekDays(monday))

    /** Numeri giorno per giorno (pasti, deficit, attività, sonno, recupero) per le date [days], in ordine. */
    suspend fun loadDays(context: Context, days: List<java.time.LocalDate>): List<WeekDay> =
        withContext(Dispatchers.IO) {
            val from = days.first().toString()
            val to = days.last().toString()
            val dao = dao(context)
            val meals = dao.mealsBetween(from, to).first().groupBy { it.date }
            val activities = dao.activitiesBetween(from, to).first().groupBy { it.date }
            val sleeps = dao.sleepBetween(from, to).first().groupBy { it.date }
            val metrics = preferredMetrics(dao.metricsBetween(from, to).first())
            val today = DateUtils.today()

            days.map { day ->
                val iso = day.toString()
                fun metric(type: String) = metrics[type]?.get(iso)
                val dayMeals = meals[iso].orEmpty()
                val dayActivities = activities[iso].orEmpty()
                val future = day.isAfter(today)
                val eaten = dayMeals.sumOf { it.kcal.toDouble() }.roundToInt()
                val extra = DayEnergy.extraBurn(
                    activeKcalHealthConnect = metric(MetricType.ACTIVE_KCAL),
                    importedWorkoutKcal = dayActivities.filter { it.source != "manual" }.sumOf { it.kcal },
                    manualWorkoutKcal = dayActivities.filter { it.source == "manual" }.sumOf { it.kcal }
                )
                // Per oggi conta solo il basale maturato fino a ora, per i giorni passati quello intero
                val resting = if (day == today) UserSettings.restingBurnSoFar() else UserSettings.dailyBurnKcal
                val temp = metric(MetricType.NIGHT_TEMP)
                val tempDelta = metric(MetricType.NIGHT_TEMP_DELTA)
                val night = sleeps[iso]?.let { pickNight(it) }
                WeekDay(
                    date = day,
                    isToday = day == today,
                    isFuture = future,
                    eatenKcal = eaten,
                    activityMinutes = dayActivities.sumOf { it.durationMinutes },
                    workouts = dayActivities.size,
                    deficitKcal = if (future || dayMeals.isEmpty()) null else DayEnergy.deficit(eaten, resting, extra),
                    sleepMinutes = night?.durationMinutes,
                    sleepStartMillis = night?.startMillis,
                    sleepEndMillis = night?.endMillis,
                    hrv = metric(MetricType.HRV_NIGHT),
                    nightTemp = temp ?: tempDelta,
                    tempIsDelta = temp == null && tempDelta != null,
                    steps = metric(MetricType.STEPS)?.toInt()
                )
            }
        }

    /** I giorni degli ultimi [days] giorni come campioni per le correlazioni (il deficit di oggi è parziale e non conta). */
    suspend fun loadInsightSamples(context: Context, days: Int = 60): List<DaySample> =
        loadDays(context, DateUtils.lastDays(days).map(DateUtils::parse)).map {
            DaySample(it.date, it.sleepMinutes, it.hrv, it.workouts, it.steps, if (it.isToday) null else it.deficitKcal)
        }

    // ==============================
    // DATI DI SALUTE (Health Connect)
    // ==============================

    suspend fun saveHealthData(
        context: Context,
        activities: List<ActivityEntity>,
        sleep: List<SleepEntity>,
        metrics: List<DailyMetricEntity>
    ) = withContext(Dispatchers.IO) {
        val dao = dao(context)
        if (activities.isNotEmpty()) dao.upsertActivities(activities)
        if (sleep.isNotEmpty()) dao.upsertSleep(sleep)
        if (metrics.isNotEmpty()) dao.upsertMetrics(metrics)
    }

    private val bodyTypes = listOf(MetricType.WEIGHT_KG, MetricType.BODY_FAT_PCT)

    /**
     * Salva una misura del corpo inserita a mano (peso sempre, % di grasso se c'è) come valore del giorno con fonte
     * l'app stessa: è la stessa chiave che avranno i record scritti in Health Connect quando la sincronizzazione li
     * rilegge, quindi non si creano doppioni. Restituisce i valori di quel giorno che c'erano prima (per "Annulla").
     */
    suspend fun saveBodyMeasurement(context: Context, date: String, weightKg: Double, fatPct: Double?): List<DailyMetricEntity> =
        withContext(Dispatchers.IO) {
            val dao = dao(context)
            val source = context.packageName
            val before = dao.metricsOf(date, source, bodyTypes)
            dao.upsertMetrics(
                listOfNotNull(
                    DailyMetricEntity(date = date, type = MetricType.WEIGHT_KG, value = weightKg, source = source),
                    fatPct?.let { DailyMetricEntity(date = date, type = MetricType.BODY_FAT_PCT, value = it, source = source) }
                )
            )
            before
        }

    /** Una misura scritta a mano (un valore al giorno, come nel grafico). */
    data class ManualBody(val date: String, val weightKg: Double?, val fatPct: Double?)

    /** Le misure scritte a mano nell'app, dalla più recente. */
    suspend fun loadManualBody(context: Context): List<ManualBody> = withContext(Dispatchers.IO) {
        dao(context).metricsFrom(context.packageName, bodyTypes).groupBy { it.date }.map { (date, rows) ->
            ManualBody(
                date,
                rows.firstOrNull { it.type == MetricType.WEIGHT_KG }?.value,
                rows.firstOrNull { it.type == MetricType.BODY_FAT_PCT }?.value
            )
        }.sortedByDescending { it.date }
    }

    /** Cancella la misura scritta a mano del giorno [date]; restituisce le righe tolte (per "Annulla"). */
    suspend fun deleteBodyMeasurement(context: Context, date: String): List<DailyMetricEntity> = withContext(Dispatchers.IO) {
        val dao = dao(context)
        val before = dao.metricsOf(date, context.packageName, bodyTypes)
        dao.deleteMetricsOf(date, context.packageName, bodyTypes)
        before
    }

    /** Annulla [saveBodyMeasurement]: rimette i valori del giorno che c'erano prima. */
    suspend fun restoreBodyMeasurement(context: Context, date: String, before: List<DailyMetricEntity>) = withContext(Dispatchers.IO) {
        val dao = dao(context)
        dao.deleteMetricsOf(date, context.packageName, bodyTypes)
        if (before.isNotEmpty()) dao.upsertMetrics(before.map { it.copy(id = 0) })
    }

    // ==============================
    // ALLENAMENTI (dettaglio)
    // ==============================

    private val workoutJson = Json { ignoreUnknownKeys = true }

    suspend fun workoutDetailIds(context: Context): Set<String> = withContext(Dispatchers.IO) {
        dao(context).workoutDetailIds().toSet()
    }

    /** Allenamenti importati da Health Connect (non quelli a mano) tra due date ISO. */
    suspend fun importedActivitiesBetween(context: Context, from: String, to: String): List<ActivityEntity> =
        withContext(Dispatchers.IO) {
            dao(context).activitiesBetween(from, to).first().filter { it.externalId != null }
        }

    suspend fun deleteImportedActivities(context: Context, externalIds: List<String>) = withContext(Dispatchers.IO) {
        if (externalIds.isNotEmpty()) externalIds.chunked(500).forEach { dao(context).deleteActivitiesByExternalIds(it) }
    }

    /** Sessioni di Health Connect già importate (anche le camminate automatiche, che non hanno dettaglio). */
    suspend fun importedActivityIds(context: Context): Set<String> = withContext(Dispatchers.IO) {
        dao(context).activityExternalIds().toSet()
    }

    private fun decodeDetail(json: String?): WorkoutDetail? =
        json?.let { runCatching { workoutJson.decodeFromString(WorkoutDetail.serializer(), it) }.getOrNull() }

    /**
     * Quello che una nuova lettura non ha (lettura interrotta, percorso autorizzato una volta sola) resta
     * quello già salvato: un dettaglio buono non viene mai sostituito da uno più povero.
     */
    internal fun keepKnown(new: WorkoutDetail, old: WorkoutDetail?): WorkoutDetail {
        if (old == null) return new
        val keepRoute = new.route.isEmpty() && old.route.isNotEmpty()
        return new.copy(
            distanceM = new.distanceM ?: old.distanceM,
            kcal = new.kcal ?: old.kcal,
            steps = new.steps ?: old.steps,
            avgHr = new.avgHr ?: old.avgHr,
            maxHr = new.maxHr ?: old.maxHr,
            minHr = new.minHr ?: old.minHr,
            elevationGainM = new.elevationGainM ?: old.elevationGainM,
            vo2max = new.vo2max ?: old.vo2max,
            vo2maxFromSession = if (new.vo2max != null) new.vo2maxFromSession else old.vo2maxFromSession,
            maxSpeedMs = new.maxSpeedMs ?: old.maxSpeedMs,
            hr = new.hr.ifEmpty { old.hr },
            speed = new.speed.ifEmpty { old.speed },
            cadence = new.cadence.ifEmpty { old.cadence },
            route = if (keepRoute) old.route else new.route,
            routeStatus = if (keepRoute) old.routeStatus else new.routeStatus,
            laps = new.laps.ifEmpty { old.laps }
        )
    }

    /** Ultima modifica in Health Connect delle sessioni già lette per intero (id → millisecondi). */
    suspend fun workoutModifiedTimes(context: Context): Map<String, Long> = withContext(Dispatchers.IO) {
        dao(context).allWorkoutSummaries().mapNotNull { decodeDetail(it) }
            .mapNotNull { d -> d.modifiedMillis?.let { d.externalId to it } }.toMap()
    }

    /** Toglie i dettagli dal giorno [from] in poi che non sono più tra le sessioni [present] di Health Connect. */
    suspend fun deleteWorkoutDetailsNotIn(context: Context, from: String, present: Set<String>): Int = withContext(Dispatchers.IO) {
        val gone = dao(context).workoutDetailIdsFrom(from).filter { it !in present }
        if (gone.isEmpty()) return@withContext 0
        // Se sparisce la copia con il percorso (es. quella di Health Sync) e resta la stessa sessione scritta da
        // un'altra app, il percorso passa a quella: finché la corsa c'è, la mappa non si perde
        val summaries = loadWorkoutSummaries(context)
        val moved = gone.mapNotNull { id ->
            val old = decodeDetail(dao(context).workoutDetailJson(id))?.takeIf { it.route.size >= 2 } ?: return@mapNotNull null
            val twin = summaries.firstOrNull { it.externalId in present && it.externalId != id && WorkoutAnalysis.sameSession(it, old) }
                ?: return@mapNotNull null
            val full = decodeDetail(dao(context).workoutDetailJson(twin.externalId))?.takeIf { it.route.size < 2 } ?: return@mapNotNull null
            val shift = (old.startMillis - full.startMillis) / 1000
            full.copy(route = old.route.map { it.copy(t = (it.t + shift).toInt()) }, routeStatus = RouteStatus.DATA)
        }
        saveWorkoutDetails(context, moved.distinctBy { it.externalId })
        gone.chunked(500).forEach { dao(context).deleteWorkoutDetails(it) }
        gone.size
    }

    /** Toglie le notti tra [from] e [to] (giorno del risveglio) che la fonte non ha più: [keep] = (fonte, id). */
    suspend fun deleteSleepNotIn(context: Context, from: String, to: String, keep: Set<Pair<String, String>>) =
        withContext(Dispatchers.IO) {
            val gone = dao(context).sleepBetween(from, to).first().filter { (it.source to it.externalId) !in keep }.map { it.id }
            gone.chunked(500).forEach { dao(context).deleteSleepByIds(it) }
        }

    /** Il riepilogo (senza le serie) di un solo allenamento. */
    suspend fun loadWorkoutSummary(context: Context, externalId: String): WorkoutDetail? = withContext(Dispatchers.IO) {
        decodeDetail(dao(context).workoutSummary(externalId))
    }

    suspend fun saveWorkoutDetails(context: Context, details: List<WorkoutDetail>) = withContext(Dispatchers.IO) {
        if (details.isEmpty()) return@withContext
        dao(context).upsertWorkoutDetails(details.map { new ->
            val d = keepKnown(new, decodeDetail(dao(context).workoutDetailJson(new.externalId)))
            io.github.peol13.unicum.data.db.WorkoutDetailEntity(
                externalId = d.externalId, source = d.source, date = d.date, type = d.type,
                startMillis = d.startMillis, automatic = d.automatic,
                summary = workoutJson.encodeToString(WorkoutDetail.serializer(),
                    d.copy(avgCadence = WorkoutAnalysis.averageCadence(d),
                        elevationGainM = d.elevationGainM?.takeIf { it > 0 } ?: WorkoutAnalysis.elevationGain(d),
                        hr = emptyList(), speed = emptyList(), cadence = emptyList(), route = emptyList())),
                json = workoutJson.encodeToString(WorkoutDetail.serializer(), d)
            )
        })
    }

    /** Tutti gli allenamenti (senza le camminate automatiche), dal più recente, senza le serie. */
    suspend fun loadWorkoutSummaries(context: Context): List<WorkoutDetail> = withContext(Dispatchers.IO) {
        dao(context).workoutSummaries().mapNotNull { runCatching { workoutJson.decodeFromString(WorkoutDetail.serializer(), it) }.getOrNull() }
    }

    /** Il dettaglio completo, unito agli eventuali doppioni scritti da altre app (vedi [WorkoutAnalysis.merge]). */
    suspend fun loadWorkoutDetail(
        context: Context,
        externalId: String,
        /** Riepiloghi già letti (chi carica molti dettagli di fila li passa, così non si rileggono ogni volta). */
        summaries: List<WorkoutDetail>? = null
    ): WorkoutDetail? = withContext(Dispatchers.IO) {
        val main = decodeDetail(dao(context).workoutDetailJson(externalId)) ?: return@withContext null
        val twins = (summaries ?: loadWorkoutSummaries(context))
            .filter { it.externalId != externalId && WorkoutAnalysis.sameSession(it, main) }
            .mapNotNull { decodeDetail(dao(context).workoutDetailJson(it.externalId)) }
        WorkoutAnalysis.merge(main, twins).let { it.copy(elevationGainM = it.elevationGainM?.takeIf { g -> g > 0 } ?: WorkoutAnalysis.elevationGain(it)) }
    }

    suspend fun loadWorkoutFeedback(context: Context): Map<String, WorkoutFeedback> = withContext(Dispatchers.IO) {
        dao(context).allWorkoutFeedback().associate {
            it.key to WorkoutFeedback(
                it.rpe, WorkoutFeedback.normalizeKind(it.kind), it.note, it.distanceM, it.movingSeconds, it.avgHr, it.maxHr,
                intervals = it.intervals?.let { j -> runCatching { workoutJson.decodeFromString(IntervalPlan.serializer(), j) }.getOrNull() },
                exercises = it.exercises?.let { j -> runCatching { workoutJson.decodeFromString(exerciseList, j) }.getOrNull() }
            )
        }
    }

    suspend fun saveWorkoutFeedback(context: Context, key: String, feedback: WorkoutFeedback) = withContext(Dispatchers.IO) {
        dao(context).upsertWorkoutFeedback(
            io.github.peol13.unicum.data.db.WorkoutFeedbackEntity(
                key, feedback.rpe, feedback.kind, feedback.note?.takeIf { it.isNotBlank() }, feedback.distanceM, feedback.movingSeconds,
                feedback.avgHr, feedback.maxHr,
                feedback.intervals?.let { workoutJson.encodeToString(IntervalPlan.serializer(), it) },
                feedback.exercises?.let { workoutJson.encodeToString(exerciseList, it) }
            )
        )
    }

    private val exerciseList = kotlinx.serialization.builtins.ListSerializer(Exercise.serializer())

    /**
     * Metriche raggruppate per tipo e giorno (tipo -> data -> valore); con più fonti vince la preferita.
     * L'HRV prima del salto di scala ([HrvData.reliableFrom]) non è confrontabile e qui viene scartata: vale per tutta l'app.
     */
    private fun preferredMetrics(rows: List<DailyMetricEntity>): Map<String, Map<String, Double>> =
        rows.filter { !HrvData.isHrv(it.type) || HrvData.reliable(it.date) }.groupBy { it.type }.mapValues { (_, ofType) ->
            ofType.groupBy { it.date }.mapValues { (_, sameDay) -> SourceInfo.preferred(sameDay) { it.source }!!.value }
        }

    /**
     * Cerca il salto di scala dell'HRV nell'ultimo anno (tutte le letture, anche quelle che poi verrebbero scartate)
     * e lo salva come data automatica in [UserSettings]. Da chiamare dopo ogni sincronizzazione.
     */
    suspend fun refreshHrvShift(context: Context) = withContext(Dispatchers.IO) {
        val range = lastDays(365)
        val day = dao(context).metricsBetween(range.first(), range.last()).first()
            .filter { it.type == MetricType.HRV }
            .groupBy { it.date }
            .mapValues { (_, sameDay) -> SourceInfo.preferred(sameDay) { it.source }!!.value }
        UserSettings.updateHrvAutoShift(HrvData.detectShift(day))
    }

    /** Serie giornaliera di una metrica (data ISO -> valore) negli ultimi [days] giorni, con la fonte preferita. */
    suspend fun loadMetricSeries(context: Context, type: String, days: Int): Map<String, Double> =
        withContext(Dispatchers.IO) {
            val range = lastDays(days)
            preferredMetrics(dao(context).metricsBetween(range.first(), range.last()).first().filter { it.type == type })[type]
                .orEmpty()
        }

    /** Sonno e metriche degli ultimi [days] giorni; con più fonti per lo stesso dato vince la preferita. */
    suspend fun loadHealth(context: Context, days: Int = 14, end: String = today()): HealthData = withContext(Dispatchers.IO) {
        val range = lastDays(days, end)
        val from = range.first()
        val to = range.last()

        val nights = dao(context).sleepBetween(from, to).first()
            .groupBy { it.date }
            .map { (_, sessions) -> pickNight(sessions).let { it to pickNaps(it, sessions) } }
            .sortedBy { it.first.date }
            .map { (it, naps) ->
                SleepNight(
                    it.date, it.startMillis, it.endMillis, it.durationMinutes,
                    it.deepMinutes, it.remMinutes, it.lightMinutes, it.awakeMinutes, it.source,
                    SleepStages.decode(it.stages), naps
                )
            }

        HealthData(nights, preferredMetrics(dao(context).metricsBetween(from, to).first()))
    }

    // ==============================
    // MIGRAZIONE DA SHAREDPREFERENCES (una tantum)
    // I dati salvati nella vecchia versione non avevano data: vengono
    // assegnati alla data di oggi.
    // ==============================

    // Pasti e attività vengono migrati separatamente. Una chiave viene rimossa solo
    // dopo che i suoi dati sono entrati nel database; se il JSON è illeggibile la chiave
    // resta dov'è (nessun dato perso) e al prossimo avvio si riprova. Il flag di
    // migrazione completata si imposta solo quando non resta più nulla da importare.
    /**
     * Una volta sola (per versione di [NutrientBackfill]): i pasti già registrati da alimenti del catalogo ricevono
     * fibre, zuccheri, sale, vitamine e minerali arrivati dopo (solo nei campi vuoti, regole in NutrientBackfill).
     */
    suspend fun backfillCatalogNutrients(context: Context) = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getInt(KEY_NUTRIENT_BACKFILL, 0) >= NutrientBackfill.VERSION) return@withContext
        val dao = dao(context)
        val changed = dao.allMeals().mapNotNull { NutrientBackfill.fill(it) }
        if (changed.isNotEmpty()) dao.updateMeals(changed)
        prefs.edit().putInt(KEY_NUTRIENT_BACKFILL, NutrientBackfill.VERSION).apply()
    }

    suspend fun migrateLegacyPrefs(context: Context) = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_MIGRATED, false)) return@withContext

        val date = today()

        migrateKey(prefs, KEY_MEALS) { json ->
            val legacyMeals = Json.decodeFromString<List<Meal>>(json)
            if (legacyMeals.isNotEmpty()) insertMeals(context, date, legacyMeals)
        }
        migrateKey(prefs, KEY_ACTIVITIES) { json ->
            val legacyActivities = Json.decodeFromString<List<Activity>>(json)
            if (legacyActivities.isNotEmpty()) insertActivities(context, date, legacyActivities)
        }

        if (!prefs.contains(KEY_MEALS) && !prefs.contains(KEY_ACTIVITIES)) {
            prefs.edit().putBoolean(KEY_MIGRATED, true).commit()
        }
    }

    private suspend fun migrateKey(
        prefs: SharedPreferences,
        key: String,
        import: suspend (String) -> Unit
    ) {
        val json = prefs.getString(key, null) ?: return
        try {
            import(json)
            prefs.edit().remove(key).commit()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Non blocchiamo l'app: la chiave viene conservata per un nuovo tentativo
            e.printStackTrace()
        }
    }

    // ==============================
    // MAPPER
    // ==============================

    private fun MealEntity.toMeal() = Meal(
        name = foodName,
        calories = kcal.roundToInt(),
        mealType = mealType,
        quantityGrams = grams.roundToInt(),
        protein = protein,
        carbohydrates = carbs,
        fats = fats,
        id = id,
        minuteOfDay = MealTime.fromMillis(createdAt),
        fiber = fiber,
        sugars = sugars,
        salt = salt,
        micros = micros.orNullIfEmpty()
    )

    private fun Meal.toEntity(date: String) = MealEntity(
        date = date,
        mealType = mealType,
        foodId = null,
        foodName = name,
        grams = quantityGrams.toFloat(),
        kcal = calories.toFloat(),
        protein = protein,
        carbs = carbohydrates,
        fats = fats,
        createdAt = minuteOfDay?.let { MealTime.toMillis(date, it) } ?: System.currentTimeMillis(),
        fiber = fiber,
        sugars = sugars,
        salt = salt,
        micros = micros.orNullIfEmpty()
    )

    private fun Food.toEntity() = FoodEntity(
        id = OpenFoodFacts.ID_PREFIX + barcode,
        name = name,
        brand = brand,
        kcalPer100g = caloriesPer100g.toFloat(),
        proteinPer100g = proteinPer100g,
        carbsPer100g = carbsPer100g,
        fatsPer100g = fatsPer100g,
        source = OpenFoodFacts.SOURCE,
        fiberPer100g = fiberPer100g,
        sugarsPer100g = sugarsPer100g,
        saltPer100g = saltPer100g,
        micros = micros.orNullIfEmpty()
    )

    private fun FoodEntity.toFood() = Food(
        name = name,
        caloriesPer100g = (kcalPer100g ?: 0f).roundToInt(),
        proteinPer100g = proteinPer100g ?: 0f,
        carbsPer100g = carbsPer100g ?: 0f,
        fatsPer100g = fatsPer100g ?: 0f,
        category = OpenFoodFacts.CATEGORY,
        brand = brand,
        barcode = id.removePrefix(OpenFoodFacts.ID_PREFIX),
        fiberPer100g = fiberPer100g,
        sugarsPer100g = sugarsPer100g,
        saltPer100g = saltPer100g,
        micros = micros.orNullIfEmpty()
    )

    private fun ActivityEntity.toActivity() = Activity(
        type = type,
        durationMinutes = durationMinutes,
        calories = kcal,
        id = id,
        source = source,
        distanceMeters = distanceMeters,
        avgHeartRate = avgHeartRate,
        startMinute = startMinute,
        externalId = externalId
    )

    private fun Activity.toEntity(date: String) = ActivityEntity(
        date = date,
        type = type,
        durationMinutes = durationMinutes,
        kcal = calories,
        source = source,
        distanceMeters = distanceMeters,
        avgHeartRate = avgHeartRate,
        startMinute = startMinute,
        externalId = externalId
    )
}
