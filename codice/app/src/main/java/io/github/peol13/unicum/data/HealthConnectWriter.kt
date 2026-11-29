package io.github.peol13.unicum.data

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.MealType
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Mass
import io.github.peol13.unicum.data.db.MealEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

/**
 * Scrive su Health Connect i pasti registrati in UNICUM (così compaiono anche in Samsung Health).
 * Ogni alimento diventa un NutritionRecord con un id stabile ("unicum-meal-<id>"): riscriverlo
 * lo aggiorna, non lo duplica. Senza il permesso di scrittura non fa nulla. Non solleva eccezioni.
 */
object HealthConnectWriter {
    val writePermission: String = HealthPermission.getWritePermission(NutritionRecord::class)

    private fun clientId(mealId: Long) = "unicum-meal-$mealId"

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
