package io.github.peol13.unicum.data

import android.content.Context
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/**
 * Cosa può leggere Unica (strumenti di lettura di [UnicaTools]): profilo, giorni (bilancio, pasti, bevande, attività,
 * sonno, metriche), allenamenti con parziali e zone FC, programma e piano dei pasti. Tutto resta sul telefono: al modello
 * va solo quello che chiede, per l'intervallo che chiede. **Mai** token (Notion), statistiche dell'app o identificativi
 * del telefono. (Nata dalla copia dei dati del vecchio server MCP.)
 */
object UnicaData {
    /** I pezzi di un giorno che si possono chiedere. */
    val DAY_PARTS = listOf("energia", "pasti", "bevande", "attivita", "sonno", "metriche")

    private val hhmm = DateTimeFormatter.ofPattern("HH:mm")
    private fun time(millis: Long): String = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(hhmm)
    private fun r1(v: Double): Double = (v * 10).roundToInt() / 10.0
    private fun r1(v: Float): Double = r1(v.toDouble())

    private fun JsonObjectBuilder.opt(key: String, v: Number?) { if (v != null) put(key, v) }
    private fun JsonObjectBuilder.opt(key: String, v: String?) { if (!v.isNullOrBlank()) put(key, v) }

    private val json = kotlinx.serialization.json.Json { encodeDefaults = false; explicitNulls = false }

    private fun init(context: Context): Context {
        val app = context.applicationContext
        UserSettings.init(app); NotionPlan.init(app); LocalPlan.init(app); PlanEdits.init(app); MealPlan.init(app); Shoes.init(app)
        return app
    }

    /** "sabato", "domenica"…: i modelli sbagliano a dedurre il giorno della settimana da una data, quindi lo diamo noi. */
    private fun weekday(date: String): String? =
        runCatching { LocalDate.parse(date).dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ITALIAN) }.getOrNull()

    fun dates(from: LocalDate, to: LocalDate): List<String> =
        generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.map { it.toString() }.toList()

    /** Profilo, obiettivi, scarpe e stato del programma: il punto di partenza per capire chi è l'utente. */
    fun overview(context: Context): JsonObject {
        val app = init(context)
        return buildJsonObject {
            put("oggi", UnicumRepository.today())
            put("profilo", profile())
            put("obiettiviCorsa", runCatching { json.encodeToJsonElement(RunGoals.serializer(), RunGoalStore.load(app)) }.getOrDefault(JsonNull))
            put("scarpe", JsonArray(Shoes.data.shoes.map { json.encodeToJsonElement(Shoe.serializer(), it) }))
            put("programma", buildJsonObject {
                put("fonte", planSource())
                put("tipiSeduta", JsonArray(TrainingPlan.kindNames.map { JsonPrimitive(it) }))
                put("sedute", TrainingPlan.runs.size)
            })
        }
    }

    private fun profile(): JsonObject = buildJsonObject {
        put("sesso", if (UserSettings.isMale) "M" else "F")
        put("eta", UserSettings.age)
        put("pesoKg", UserSettings.weightKg)
        put("altezzaCm", UserSettings.heightCm)
        put("basaleKcal", UserSettings.dailyBurnKcal)
        put("livelloAttivita", UserSettings.activityLevel.name)
        put("deficitObiettivoKcal", UserSettings.targetDeficitKcal)
        put("obiettivoKcal", UserSettings.intakeGoalKcal)
        put("obiettivoProteineG", UserSettings.proteinGoal)
        put("obiettivoCarboidratiG", UserSettings.carbsGoal)
        put("obiettivoGrassiG", UserSettings.fatsGoal)
        put("metriche", "hrv_night = HRV notturna (ms, confrontabile tra notti); steps = passi; active_kcal = calorie attive; weight_kg = peso; body_fat_pct = grasso %; night_temp = temperatura notturna")
    }

    private fun planSource(): String = when (TrainingPlan.source) {
        TrainingPlan.Source.NOTION -> "notion"
        TrainingPlan.Source.LOCAL -> "app"
        TrainingPlan.Source.NONE -> "nessuno"
    }

    /** I giorni da [from] a [to] (al massimo quelli che hanno qualcosa), con i soli [parts] chiesti. */
    suspend fun days(context: Context, from: LocalDate, to: LocalDate, parts: Set<String>): JsonArray {
        val app = init(context)
        val range = dates(from, to)
        val f = range.first()
        val t = range.last()
        val back = ChronoUnit.DAYS.between(from, to).toInt() + 1
        val meals = UnicumRepository.mealEntitiesBetween(app, f, t).groupBy { it.date }
        val activities = UnicumRepository.activityEntitiesBetween(app, f, t).groupBy { it.date }
        val drinks = UnicumRepository.drinkEntitiesBetween(app, f, t).groupBy { it.date }
        val health = UnicumRepository.loadHealth(app, back, to.toString())
        val nights = health.sleep.associateBy { it.date }
        val summary = UnicumRepository.loadDays(app, range.map(DateUtils::parse)).associateBy { it.date.toString() }
        return buildJsonArray {
            for (d in range) {
                val dm = meals[d].orEmpty()
                val da = activities[d].orEmpty()
                val dd = drinks[d].orEmpty()
                val night = nights[d]
                val metrics = health.metrics.mapNotNull { (type, byDay) -> byDay[d]?.let { type to it } }
                if (dm.isEmpty() && da.isEmpty() && dd.isEmpty() && night == null && metrics.isEmpty()) continue
                val s = summary[d]
                add(buildJsonObject {
                    put("date", d)
                    opt("giorno", weekday(d))
                    if ("energia" in parts && s != null && (dm.isNotEmpty() || s.deficitKcal != null)) put("energia", buildJsonObject {
                        put("mangiateKcal", s.eatenKcal)
                        opt("deficitKcal", s.deficitKcal)
                        put("proteine", r1(dm.sumOf { it.protein.toDouble() }))
                        put("carboidrati", r1(dm.sumOf { it.carbs.toDouble() }))
                        put("grassi", r1(dm.sumOf { it.fats.toDouble() }))
                        dm.mapNotNull { it.fiber?.toDouble() }.takeIf { it.isNotEmpty() }?.let { put("fibre", r1(it.sum())) }
                        put("minutiAttivita", s.activityMinutes)
                    })
                    if ("pasti" in parts && dm.isNotEmpty()) put("pasti", buildJsonArray {
                        dm.sortedBy { it.createdAt }.forEach { m ->
                            add(buildJsonObject {
                                put("id", m.id)
                                put("pasto", m.mealType)
                                put("ora", time(m.createdAt))
                                put("nome", m.foodName)
                                put("grammi", r1(m.grams))
                                put("kcal", m.kcal.roundToInt())
                                put("proteine", r1(m.protein)); put("carboidrati", r1(m.carbs)); put("grassi", r1(m.fats))
                            })
                        }
                    })
                    if ("bevande" in parts && dd.isNotEmpty()) put("bevande", buildJsonArray {
                        dd.sortedBy { it.takenAt }.forEach { b ->
                            add(buildJsonObject {
                                put("ora", time(b.takenAt)); put("tipo", b.kind); put("ml", b.ml)
                                if (b.caffeineMg > 0f) put("caffeinaMg", b.caffeineMg.roundToInt())
                            })
                        }
                    })
                    if ("attivita" in parts && da.isNotEmpty()) put("attivita", buildJsonArray {
                        da.forEach { a ->
                            add(buildJsonObject {
                                put("id", a.id)
                                put("tipo", a.type)
                                a.startMinute?.let { put("ora", "%02d:%02d".format(it / 60, it % 60)) }
                                put("minuti", a.durationMinutes); put("kcal", a.kcal)
                                a.distanceMeters?.let { put("km", r1(it / 1000.0)) }
                                opt("fcMedia", a.avgHeartRate)
                                put("aMano", a.source == "manual")
                                opt("allenamentoId", a.externalId)
                            })
                        }
                    })
                    if ("sonno" in parts && night != null) put("sonno", buildJsonObject {
                        put("inizio", time(night.startMillis)); put("fine", time(night.endMillis))
                        put("minuti", night.durationMinutes)
                        put("profondoMin", night.deepMinutes); put("remMin", night.remMinutes)
                        put("leggeroMin", night.lightMinutes); put("svegliMin", night.awakeMinutes)
                    })
                    if ("metriche" in parts && metrics.isNotEmpty()) put("metriche", buildJsonObject {
                        metrics.sortedBy { it.first }.forEach { (type, v) -> put(type, r1(v)) }
                    })
                })
            }
        }
    }

    /** Le sedute del programma (nell'app o su Notion), filtrate per data se [from] e [to] ci sono. */
    fun plan(context: Context, from: String?, to: String?): JsonObject {
        init(context)
        val runs = TrainingPlan.runs.filter { r ->
            val d = r.date
            (from == null || (d != null && d >= from)) && (to == null || (d != null && d <= to))
        }
        return buildJsonObject {
            put("fonte", planSource())
            put("tipiSeduta", JsonArray(TrainingPlan.kindNames.map { JsonPrimitive(it) }))
            put("sedute", JsonArray(runs.map { r ->
                buildJsonObject {
                    put("id", r.id)
                    put("nome", r.name)
                    opt("data", r.date)
                    r.date?.let { opt("giorno", weekday(it)) }
                    put("sport", r.sportKind.key)
                    opt("tipo", r.kind)
                    opt("stato", r.status)
                    opt("km", r.km); opt("minuti", r.minutes); opt("ritmo", r.pace); opt("rpe", r.rpe)
                    opt("struttura", r.structure); opt("focus", r.focus); opt("settimana", r.week)
                    opt("fattaIl", r.doneOn)
                }
            }))
        }
    }

    /** Il piano dei pasti, per i giorni da [from] a [to] (stringhe aaaa-mm-gg, confronto alfabetico). */
    fun mealPlan(context: Context, from: String?, to: String?): JsonObject {
        init(context)
        val data = MealPlan.data
        return buildJsonObject {
            put("conQuantita", data.withQuantities)
            put("giorni", buildJsonObject {
                data.days.toSortedMap().filterKeys { (from == null || it >= from) && (to == null || it <= to) }.forEach { (day, meals) ->
                    put(day, buildJsonObject {
                        MealPlan.TYPES.forEach { type ->
                            val foods = meals[type].orEmpty()
                            if (foods.isNotEmpty()) put(type, buildJsonArray {
                                foods.forEach { f ->
                                    add(buildJsonObject {
                                        put("nome", f.food.name)
                                        opt("grammi", f.grams)
                                        put("kcal", f.meal.calories)
                                        if (f.isEstimate) put("stima", true)
                                    })
                                }
                            })
                        }
                    })
                }
            })
        }
    }

    /** Allenamenti dal [from] al [to]: riassunto di ciascuno (i dettagli pesanti con [workout]). */
    suspend fun workouts(context: Context, from: String, to: String): JsonArray {
        val app = init(context)
        val all = UnicumRepository.loadWorkoutSummaries(app)
        val list = WorkoutAnalysis.dedupe(all).filter { it.date in from..to }
        val feedback = UnicumRepository.loadWorkoutFeedback(app)
        val plan = TrainingPlan.runs
        val planned = PlanMatch.byWorkout(plan, PlanMatch.match(plan, all))
        val maxHr = TrainingLoad.personalMaxHr(UserSettings.age, all)
        return JsonArray(list.mapNotNull { s ->
            runCatching { workout(app, s, all, feedback, planned[s.externalId], maxHr, detail = false) }.getOrNull()
        })
    }

    /** Un allenamento con tutto: parziali, ripetute, zone del battito, esercizi. Null = non esiste. */
    suspend fun workout(context: Context, id: String): JsonElement? {
        val app = init(context)
        val all = UnicumRepository.loadWorkoutSummaries(app)
        val s = all.firstOrNull { it.externalId == id } ?: return null
        val feedback = UnicumRepository.loadWorkoutFeedback(app)
        val plan = TrainingPlan.runs
        val planned = PlanMatch.byWorkout(plan, PlanMatch.match(plan, all))
        return workout(app, s, all, feedback, planned[s.externalId], TrainingLoad.personalMaxHr(UserSettings.age, all), detail = true)
    }

    private suspend fun workout(
        context: Context,
        summary: WorkoutDetail,
        all: List<WorkoutDetail>,
        feedback: Map<String, WorkoutFeedback>,
        planned: PlannedRun?,
        maxHr: Int,
        detail: Boolean
    ): JsonElement {
        val raw = UnicumRepository.loadWorkoutDetail(context, summary.externalId, all) ?: summary
        val f = RunFeedback.merge(feedback[summary.externalId], planned)
        val d = raw.corrected(f)
        val sport = Sport.ofWorkout(d.type)
        val effort = TrainingLoad.withSessionRpe(TrainingLoad.effort(d, maxHr), f.rpe, d.movingSeconds / 60.0)
        return buildJsonObject {
            put("id", d.externalId)
            put("date", d.date)
            opt("giorno", weekday(d.date))
            put("sport", sport?.key ?: d.type)
            put("ora", time(d.startMillis))
            opt("titolo", d.title)
            put("minuti", r1(d.movingSeconds / 60.0))
            d.distanceM?.takeIf { it > 0 }?.let { put("km", (it / 10).roundToInt() / 100.0) }
            WorkoutAnalysis.averagePace(d)?.takeIf { sport == Sport.RUN }?.let { put("ritmo", WorkoutAnalysis.formatPace(it)) }
            opt("fcMedia", d.avgHr); opt("fcMax", d.maxHr)
            d.kcal?.let { put("kcal", it.roundToInt()) }
            d.elevationGainM?.takeIf { it > 0 }?.let { put("dislivelloM", it.roundToInt()) }
            opt("cadenza", d.avgCadence)
            d.vo2max?.let { put("vo2max", r1(it)) }
            if (effort != null) {
                put("faticaMisurata", effort.score)
                put("carico", effort.load.roundToInt())
                put("minutiIntensi", effort.hardMinutes)
            }
            opt("tipo", f.kind); opt("rpe", f.rpe); opt("nota", f.note)
            if (planned != null) { put("sedutaId", planned.id); put("seduta", planned.name) }
            Shoes.data.shoeOf(d.externalId)?.let { put("scarpa", it.name) }
            if (!detail) return@buildJsonObject
            if (sport == Sport.RUN && (d.distanceM ?: 0.0) > 0) {
                val splits = WorkoutAnalysis.splits(d)
                if (splits.isNotEmpty()) put("splits", buildJsonArray {
                    splits.forEach { p ->
                        add(buildJsonObject {
                            put("km", p.index); put("metri", p.meters.roundToInt()); put("secondi", p.seconds)
                            put("ritmo", WorkoutAnalysis.formatPace(p.paceSec)); opt("fc", p.avgHr)
                            p.elevationDelta?.let { put("dislivello", it.roundToInt()) }
                        })
                    }
                })
                val ip = f.intervals ?: planned?.let { p -> PlanStructure.parse(p.structure)?.let { RunFeedback.autoPlan(raw, it, p) } }
                ip?.let { plan ->
                    val segs = WorkoutAnalysis.intervals(d, plan)
                    if (segs.isNotEmpty()) put("intervals", buildJsonArray {
                        segs.forEach { g ->
                            add(buildJsonObject {
                                put("pezzo", g.kind.name); opt("n", g.rep); put("secondi", g.seconds); put("metri", g.meters.roundToInt())
                                g.paceSec?.let { put("ritmo", WorkoutAnalysis.formatPace(it)) }
                                opt("fcMedia", g.avgHr); opt("fcMax", g.maxHr)
                            })
                        }
                    })
                }
            }
            if (raw.hr.isNotEmpty()) {
                val zones = WorkoutAnalysis.hrZones(raw.hr, maxHr)
                if (zones.isNotEmpty()) put("hrZones", buildJsonArray {
                    zones.forEach { z -> add(buildJsonObject { put("zona", z.number); put("bpm", "${z.fromBpm}-${z.toBpm}"); put("minuti", r1(z.seconds / 60.0)) }) }
                })
            }
            val exercises = f.exercises ?: planned?.exercises?.takeIf { sport?.isStrength == true }
            if (!exercises.isNullOrEmpty()) put("exercises", buildJsonArray {
                exercises.forEach { e -> add(json.encodeToJsonElement(Exercise.serializer(), e)) }
            })
        }
    }
}
