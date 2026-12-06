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
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/**
 * La copia dei dati che l'app manda al server MCP ([McpSync]) perché la legga l'AI: profilo, giorni (bilancio,
 * pasti, bevande, attività, sonno, metriche), alimenti conosciuti, allenamenti con parziali e zone FC, programma, piano dei pasti,
 * obiettivi e scarpe. **Mai** token (Notion), statistiche dell'app o identificativi del telefono.
 * Le chiavi dei giorni sono le "parti" dello strumento `giorni` del server (mcp/src/tools.ts).
 */
object McpSnapshot {
    const val SCHEMA = 1

    private val hhmm = DateTimeFormatter.ofPattern("HH:mm")
    private fun time(millis: Long): String = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(hhmm)
    private fun r1(v: Double): Double = (v * 10).roundToInt() / 10.0
    private fun r1(v: Float): Double = r1(v.toDouble())

    private fun JsonObjectBuilder.opt(key: String, v: Number?) { if (v != null) put(key, v) }
    private fun JsonObjectBuilder.opt(key: String, v: String?) { if (!v.isNullOrBlank()) put(key, v) }

    /**
     * [days] = quanti giorni indietro da oggi; [full] = la copia sostituisce tutto quella sul server (giorni e
     * allenamenti), altrimenti aggiorna solo i giorni mandati.
     */
    suspend fun build(context: Context, days: Int, full: Boolean, appVersion: String): JsonObject {
        val app = context.applicationContext
        UserSettings.init(app); NotionPlan.init(app); LocalPlan.init(app); PlanEdits.init(app); MealPlan.init(app); Shoes.init(app)
        val range = UnicumRepository.lastDays(days)
        val from = range.first()
        val to = range.last()
        val dates = range.map(DateUtils::parse)

        val meals = UnicumRepository.mealEntitiesBetween(app, from, to).groupBy { it.date }
        val activities = UnicumRepository.activityEntitiesBetween(app, from, to).groupBy { it.date }
        val drinks = UnicumRepository.drinkEntitiesBetween(app, from, to).groupBy { it.date }
        val health = UnicumRepository.loadHealth(app, days, to)
        val nights = health.sleep.associateBy { it.date }
        val summary = UnicumRepository.loadDays(app, dates).associateBy { it.date.toString() }

        val dayList = buildJsonArray {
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
                    if (s != null && (dm.isNotEmpty() || s.deficitKcal != null)) put("energia", buildJsonObject {
                        put("mangiateKcal", s.eatenKcal)
                        opt("deficitKcal", s.deficitKcal)
                        put("proteine", r1(dm.sumOf { it.protein.toDouble() }))
                        put("carboidrati", r1(dm.sumOf { it.carbs.toDouble() }))
                        put("grassi", r1(dm.sumOf { it.fats.toDouble() }))
                        dm.mapNotNull { it.fiber?.toDouble() }.takeIf { it.isNotEmpty() }?.let { put("fibre", r1(it.sum())) }
                        put("minutiAttivita", s.activityMinutes)
                    })
                    if (dm.isNotEmpty()) put("pasti", buildJsonArray {
                        dm.sortedBy { it.createdAt }.forEach { m ->
                            add(buildJsonObject {
                                put("pasto", m.mealType)
                                put("ora", time(m.createdAt))
                                put("nome", m.foodName)
                                put("grammi", r1(m.grams))
                                put("kcal", m.kcal.roundToInt())
                                put("proteine", r1(m.protein)); put("carboidrati", r1(m.carbs)); put("grassi", r1(m.fats))
                                m.fiber?.let { put("fibre", r1(it)) }
                                m.sugars?.let { put("zuccheri", r1(it)) }
                                m.salt?.let { put("sale", r1(it)) }
                            })
                        }
                    })
                    if (dd.isNotEmpty()) put("bevande", buildJsonArray {
                        dd.sortedBy { it.takenAt }.forEach { b ->
                            add(buildJsonObject {
                                put("ora", time(b.takenAt)); put("tipo", b.kind); put("ml", b.ml)
                                if (b.caffeineMg > 0f) put("caffeinaMg", b.caffeineMg.roundToInt())
                            })
                        }
                    })
                    if (da.isNotEmpty()) put("attivita", buildJsonArray {
                        da.forEach { a ->
                            add(buildJsonObject {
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
                    if (night != null) put("sonno", buildJsonObject {
                        put("inizio", time(night.startMillis)); put("fine", time(night.endMillis))
                        put("minuti", night.durationMinutes)
                        put("profondoMin", night.deepMinutes); put("remMin", night.remMinutes)
                        put("leggeroMin", night.lightMinutes); put("svegliMin", night.awakeMinutes)
                        put("fonte", SourceInfo.label(night.source))
                    })
                    if (metrics.isNotEmpty()) put("metriche", buildJsonObject {
                        metrics.sortedBy { it.first }.forEach { (type, v) -> put(type, r1(v)) }
                    })
                })
            }
        }

        return buildJsonObject {
            put("schema", SCHEMA)
            put("generatedAt", System.currentTimeMillis())
            put("appVersion", appVersion)
            put("timeZone", ZoneId.systemDefault().id)
            put("full", full)
            put("profile", profile())
            put("plan", plan())
            put("mealPlan", mealPlan())
            put("foods", McpFoods.snapshot(app))
            put("goals", runCatching { mcpJson.encodeToJsonElement(RunGoals.serializer(), RunGoalStore.load(app)) }.getOrDefault(JsonNull))
            put("shoes", JsonArray(Shoes.data.shoes.map { mcpJson.encodeToJsonElement(Shoe.serializer(), it) }))
            put("days", dayList)
            put("workouts", workouts(app, from))
        }
    }

    private val mcpJson = kotlinx.serialization.json.Json { encodeDefaults = false; explicitNulls = false }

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
        put("unita", UserSettings.unitSystem.name)
        put("metriche", "hrv_night = HRV notturna (ms, confrontabile tra notti); steps = passi; active_kcal = calorie attive; weight_kg = peso; body_fat_pct = grasso %; night_temp = temperatura notturna")
    }

    private fun plan(): JsonObject = buildJsonObject {
        put("source", when (TrainingPlan.source) {
            TrainingPlan.Source.NOTION -> "notion"
            TrainingPlan.Source.LOCAL -> "app"
            TrainingPlan.Source.NONE -> "nessuno"
        })
        put("tipiSeduta", JsonArray(TrainingPlan.kindNames.map { JsonPrimitive(it) }))
        put("runs", JsonArray(TrainingPlan.runs.map { r ->
            buildJsonObject {
                put("id", r.id)
                put("nome", r.name)
                opt("data", r.date)
                put("sport", r.sportKind.key)
                opt("tipo", r.kind)
                opt("stato", r.status)
                opt("km", r.km); opt("minuti", r.minutes); opt("ritmo", r.pace); opt("rpe", r.rpe)
                opt("struttura", r.structure); opt("focus", r.focus); opt("settimana", r.week)
                opt("fattaIl", r.doneOn)
                r.workoutId?.let { put(if (it == PlanMatch.NO_WATCH) "senzaOrologio" else "allenamentoId", if (it == PlanMatch.NO_WATCH) JsonPrimitive(true) else JsonPrimitive(it)) }
            }
        }))
    }

    private fun mealPlan(): JsonObject {
        val data = MealPlan.data
        return buildJsonObject {
            put("conQuantita", data.withQuantities)
            put("days", buildJsonObject {
                data.days.toSortedMap().forEach { (day, meals) ->
                    put(day, buildJsonObject {
                        MealPlan.TYPES.forEach { type ->
                            val foods = meals[type].orEmpty()
                            if (foods.isNotEmpty()) put(type, buildJsonArray {
                                foods.forEach { f ->
                                    val m = f.meal
                                    add(buildJsonObject {
                                        put("nome", f.food.name)
                                        opt("grammi", f.grams)
                                        put("kcal", m.calories)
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

    private suspend fun workouts(context: Context, from: String): JsonArray {
        val all = UnicumRepository.loadWorkoutSummaries(context)
        val list = WorkoutAnalysis.dedupe(all).filter { it.date >= from }
        val feedback = UnicumRepository.loadWorkoutFeedback(context)
        val plan = TrainingPlan.runs
        val matched = PlanMatch.match(plan, all)
        val planned = PlanMatch.byWorkout(plan, matched)
        val maxHr = TrainingLoad.personalMaxHr(UserSettings.age, all)
        return JsonArray(list.mapNotNull { s ->
            runCatching { workout(context, s, all, feedback, planned[s.externalId], maxHr) }.getOrNull()
        })
    }

    private suspend fun workout(
        context: Context,
        summary: WorkoutDetail,
        all: List<WorkoutDetail>,
        feedback: Map<String, WorkoutFeedback>,
        planned: PlannedRun?,
        maxHr: Int
    ): JsonElement {
        val raw = UnicumRepository.loadWorkoutDetail(context, summary.externalId, all) ?: summary
        val f = RunFeedback.merge(feedback[summary.externalId], planned)
        val d = raw.corrected(f)
        val sport = Sport.ofWorkout(d.type)
        val effort = TrainingLoad.withSessionRpe(TrainingLoad.effort(d, maxHr), f.rpe, d.movingSeconds / 60.0)
        return buildJsonObject {
            put("id", d.externalId)
            put("date", d.date)
            put("sport", sport?.key ?: d.type)
            put("ora", time(d.startMillis))
            opt("titolo", d.title)
            put("fonte", SourceInfo.label(d.source))
            put("minuti", r1(d.movingSeconds / 60.0))
            put("durataTotaleMin", r1(d.durationSeconds / 60.0))
            d.distanceM?.takeIf { it > 0 }?.let { put("km", (it / 10).roundToInt() / 100.0) }
            WorkoutAnalysis.averagePace(d)?.takeIf { sport == Sport.RUN }?.let { put("ritmo", WorkoutAnalysis.formatPace(it)) }
            opt("fcMedia", d.avgHr); opt("fcMax", d.maxHr)
            d.kcal?.let { put("kcal", it.roundToInt()) }
            d.elevationGainM?.takeIf { it > 0 }?.let { put("dislivelloM", it.roundToInt()) }
            opt("cadenza", d.avgCadence)
            d.vo2max?.let { put("vo2max", r1(it)) }
            if (f.isCorrected) put("correttoAMano", true)
            if (effort != null) {
                put("faticaMisurata", effort.score)
                put("carico", effort.load.roundToInt())
                put("minutiIntensi", effort.hardMinutes)
            }
            opt("tipo", f.kind); opt("rpe", f.rpe); opt("nota", f.note)
            if (planned != null) { put("sedutaId", planned.id); put("seduta", planned.name) }
            Shoes.data.shoeOf(d.externalId)?.let { put("scarpa", it.name) }
            // Dettagli pesanti: il server li toglie dagli elenchi e li dà con lo strumento `allenamento`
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
                val plan = f.intervals ?: planned?.let { p -> PlanStructure.parse(p.structure)?.let { RunFeedback.autoPlan(raw, it, p) } }
                plan?.let { ip ->
                    val segs = WorkoutAnalysis.intervals(d, ip)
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
                exercises.forEach { e -> add(mcpJson.encodeToJsonElement(Exercise.serializer(), e)) }
            })
        }
    }
}
