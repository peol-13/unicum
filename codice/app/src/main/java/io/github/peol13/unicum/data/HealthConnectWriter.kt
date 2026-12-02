package io.github.peol13.unicum.data

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.MealType
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Percentage
import io.github.peol13.unicum.data.db.MealEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Scrive su Health Connect i pasti registrati in UNICUM (così compaiono anche in Samsung Health).
 * Ogni alimento diventa un NutritionRecord con un id stabile ("unicum-meal-<id>"): riscriverlo
 * lo aggiorna, non lo duplica. Senza il permesso di scrittura non fa nulla. Non solleva eccezioni.
 * Scrive anche le misure di peso e grasso corporeo inserite a mano ([writeBody]), perché le leggano le altre app.
 */
object HealthConnectWriter {
    val writePermission: String = HealthPermission.getWritePermission(NutritionRecord::class)

    /** Peso e grasso corporeo inseriti a mano nell'app. */
    val bodyWritePermissions: Set<String> = setOf(
        HealthPermission.getWritePermission(WeightRecord::class),
        HealthPermission.getWritePermission(BodyFatRecord::class)
    )

    private fun clientId(mealId: Long) = "unicum-meal-$mealId"

    private fun bodyId(at: Instant, kind: String) = "unicum-$kind-${at.toEpochMilli()}"

    /** Permessi di scrittura del peso e del grasso che mancano; null se Health Connect non c'è. */
    suspend fun missingBodyPermissions(context: Context): Set<String>? = withContext(Dispatchers.IO) {
        guarded(null) {
            if (HealthConnectClient.getSdkStatus(context) != HealthConnectClient.SDK_AVAILABLE) return@guarded null
            bodyWritePermissions - HealthConnectClient.getOrCreate(context).permissionController.getGrantedPermissions()
        }
    }

    /**
     * Scrive una misura fatta a mano: il peso (sempre) e la % di grasso (se c'è), all'istante [at]. Ogni dato va solo
     * se il suo permesso è concesso. Restituisce quanti record ha scritto (0 = niente su Health Connect).
     */
    suspend fun writeBody(context: Context, at: Instant, weightKg: Double, fatPct: Double?): Int = withContext(Dispatchers.IO) {
        guarded(0) {
            if (HealthConnectClient.getSdkStatus(context) != HealthConnectClient.SDK_AVAILABLE) return@guarded 0
            val client = HealthConnectClient.getOrCreate(context)
            val granted = client.permissionController.getGrantedPermissions()
            val offset = ZoneId.systemDefault().rules.getOffset(at)
            val version = System.currentTimeMillis()
            val records = buildList {
                if (HealthPermission.getWritePermission(WeightRecord::class) in granted)
                    add(WeightRecord(at, offset, Mass.kilograms(weightKg.coerceIn(0.0, 1000.0)), Metadata.manualEntry(bodyId(at, "weight"), version)))
                if (fatPct != null && HealthPermission.getWritePermission(BodyFatRecord::class) in granted)
                    add(BodyFatRecord(at, offset, Percentage(fatPct.coerceIn(0.0, 100.0)), Metadata.manualEntry(bodyId(at, "bodyfat"), version)))
            }
            if (records.isNotEmpty()) client.insertRecords(records)
            records.size
        }
    }

    /**
     * Cancella da Health Connect le misure di peso e grasso scritte dall'app nel giorno [date] (Health Connect lascia
     * cancellare solo i dati propri: quelli delle bilance e delle altre app restano). Restituisce i record tolti,
     * per rimetterli con [restoreBody] se l'utente annulla.
     */
    suspend fun deleteBodyDay(context: Context, date: LocalDate): List<Record> = withContext(Dispatchers.IO) {
        guarded(emptyList()) {
            if (HealthConnectClient.getSdkStatus(context) != HealthConnectClient.SDK_AVAILABLE) return@guarded emptyList()
            val client = HealthConnectClient.getOrCreate(context)
            val granted = client.permissionController.getGrantedPermissions()
            val zone = ZoneId.systemDefault()
            val range = TimeRangeFilter.between(date.atStartOfDay(zone).toInstant(), date.plusDays(1).atStartOfDay(zone).toInstant())
            val own = setOf(DataOrigin(context.packageName))
            val removed = mutableListOf<Record>()
            if (HealthPermission.getWritePermission(WeightRecord::class) in granted) {
                // Lettura prima della cancellazione (per "Annulla"): senza permesso di lettura si cancella e basta
                runCatching { removed += client.readRecords(ReadRecordsRequest(WeightRecord::class, range, own)).records }
                client.deleteRecords(WeightRecord::class, range)
            }
            if (HealthPermission.getWritePermission(BodyFatRecord::class) in granted) {
                runCatching { removed += client.readRecords(ReadRecordsRequest(BodyFatRecord::class, range, own)).records }
                client.deleteRecords(BodyFatRecord::class, range)
            }
            removed
        }
    }

    /** Rimette i record tolti da [deleteBodyDay], con lo stesso id dell'app. */
    suspend fun restoreBody(context: Context, records: List<Record>) = withContext(Dispatchers.IO) {
        if (records.isEmpty()) return@withContext
        guarded(Unit) {
            val client = HealthConnectClient.getOrCreate(context)
            val version = System.currentTimeMillis()
            val copies = records.mapNotNull { r ->
                when (r) {
                    is WeightRecord -> WeightRecord(r.time, r.zoneOffset, r.weight,
                        Metadata.manualEntry(r.metadata.clientRecordId ?: bodyId(r.time, "weight"), version))
                    is BodyFatRecord -> BodyFatRecord(r.time, r.zoneOffset, r.percentage,
                        Metadata.manualEntry(r.metadata.clientRecordId ?: bodyId(r.time, "bodyfat"), version))
                    else -> null
                }
            }
            if (copies.isNotEmpty()) client.insertRecords(copies)
        }
    }

    /** Toglie da Health Connect una misura scritta da [writeBody] (per "Annulla"). */
    suspend fun deleteBody(context: Context, at: Instant) = withContext(Dispatchers.IO) {
        guarded(Unit) {
            if (HealthConnectClient.getSdkStatus(context) != HealthConnectClient.SDK_AVAILABLE) return@guarded
            val client = HealthConnectClient.getOrCreate(context)
            val granted = client.permissionController.getGrantedPermissions()
            if (HealthPermission.getWritePermission(WeightRecord::class) in granted)
                client.deleteRecords(WeightRecord::class, emptyList(), listOf(bodyId(at, "weight")))
            if (HealthPermission.getWritePermission(BodyFatRecord::class) in granted)
                client.deleteRecords(BodyFatRecord::class, emptyList(), listOf(bodyId(at, "bodyfat")))
        }
    }

    private suspend fun client(context: Context): HealthConnectClient? {
        if (HealthConnectClient.getSdkStatus(context) != HealthConnectClient.SDK_AVAILABLE) return null
        val client = HealthConnectClient.getOrCreate(context)
        return if (writePermission in client.permissionController.getGrantedPermissions()) client else null
    }

    /** Scrive (o aggiorna) gli alimenti indicati. Restituisce quanti ne ha scritti. */
    suspend fun upsertMeals(context: Context, meals: List<MealEntity>): Int = withContext(Dispatchers.IO) {
        if (meals.isEmpty()) return@withContext 0
        guarded(0) {
            val client = client(context) ?: return@guarded 0
            val version = System.currentTimeMillis()
            // Una voce che Health Connect rifiuterebbe (data illeggibile, valori fuori dai suoi limiti) si salta da
            // sola: prima faceva fallire la scrittura di tutti i pasti, a ogni sincronizzazione
            val records = meals.mapNotNull { m ->
                runCatching { m.toRecord(version) }.onFailure { Log.w(TAG, "pasto ${m.id} non scritto", it) }.getOrNull()
            }
            records.chunked(100).forEach { client.insertRecords(it) }
            records.size
        }
    }

    private const val TAG = "UnicumMeals"

    /** Limiti di [NutritionRecord] (oltre, il costruttore lancia un'eccezione). */
    private const val MAX_KCAL = 100_000.0
    private const val MAX_MACRO_G = 100_000.0
    private const val MAX_MICRO_G = 100.0

    /** Un valore che Health Connect accetta: mai negativo né oltre [max]; null se non è un numero. */
    internal fun bounded(value: Double, max: Double): Double? = value.takeIf { it.isFinite() }?.coerceIn(0.0, max)

    suspend fun deleteMeals(context: Context, mealIds: List<Long>) = withContext(Dispatchers.IO) {
        if (mealIds.isEmpty()) return@withContext
        guarded(Unit) {
            val client = client(context) ?: return@guarded
            client.deleteRecords(NutritionRecord::class, emptyList(), mealIds.map(::clientId))
        }
    }

    private suspend fun <T> guarded(fallback: T, block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e.printStackTrace()
        fallback
    }

    internal fun MealEntity.toRecord(version: Long): NutritionRecord {
        // L'orario salvato vale come ora del giorno: lo si applica sempre alla data del pasto
        val start = Instant.ofEpochMilli(MealTime.toMillis(date, MealTime.fromMillis(createdAt)))
        val end = start.plusSeconds(60)
        val offset = ZoneId.systemDefault().rules.getOffset(start)
        fun grams(v: Float?) = v?.let { bounded(it.toDouble(), MAX_MACRO_G) }?.let { Mass.grams(it) }
        fun micro(v: Float?, perGram: Double) = v?.let { bounded(it / perGram, MAX_MICRO_G) }?.let { Mass.grams(it) }
        return NutritionRecord(
            startTime = start,
            startZoneOffset = offset,
            endTime = end,
            endZoneOffset = offset,
            metadata = Metadata.manualEntry(clientId(id), version),
            energy = bounded(kcal.toDouble(), MAX_KCAL)?.let { Energy.kilocalories(it) },
            protein = grams(protein),
            totalCarbohydrate = grams(carbs),
            totalFat = grams(fats),
            dietaryFiber = grams(fiber),
            sugar = grams(sugars),
            // Health Connect vuole il sodio: sale = sodio × 2,5
            sodium = salt?.let { bounded(it / 2.5, MAX_MICRO_G) }?.let { Mass.grams(it) },
            // Vitamine e minerali, quando l'alimento li ha (null = campo vuoto in Health Connect)
            iron = micro(micros?.ironMg, 1_000.0),
            calcium = micro(micros?.calciumMg, 1_000.0),
            potassium = micro(micros?.potassiumMg, 1_000.0),
            magnesium = micro(micros?.magnesiumMg, 1_000.0),
            vitaminC = micro(micros?.vitaminCMg, 1_000.0),
            vitaminA = micro(micros?.vitaminAUg, 1_000_000.0),
            name = if (grams > 0) "$foodName (${grams.toInt()} g)" else foodName,
            mealType = when (MealTime.baseType(mealType)) {
                "Colazione" -> MealType.MEAL_TYPE_BREAKFAST
                "Pranzo" -> MealType.MEAL_TYPE_LUNCH
                "Cena" -> MealType.MEAL_TYPE_DINNER
                // "Altro" e i pasti con un nome proprio (es. "Spuntino mattina")
                else -> MealType.MEAL_TYPE_SNACK
            }
        )
    }
}
