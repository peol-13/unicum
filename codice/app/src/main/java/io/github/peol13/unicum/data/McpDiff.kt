package io.github.peol13.unicum.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Invio al server MCP delle sole differenze ([McpSync]): per ogni giorno, allenamento e gruppo di dati generali
 * (profilo, programma, piano dei pasti, obiettivi, scarpe) si ricorda un'impronta di quello che è già stato mandato
 * e si rimanda solo ciò che è cambiato; quello che non c'è più si manda come cancellato. Così le righe scritte sul
 * server sono poche (il limite del piano gratuito di Cloudflare è sulle scritture). Logica pura, con test.
 *
 * Chiavi delle impronte: `d:<giorno>`, `w:<giorno>|<id>`, `m:<nome>`.
 */
object McpDiff {
    val META_KEYS = listOf("profile", "plan", "mealPlan", "goals", "shoes", "foods")

    data class Result(
        val snapshot: JsonObject,
        /** Le impronte da ricordare se l'invio va a buon fine. */
        val sent: Map<String, String>,
        val days: Int,
        val workouts: Int
    )

    /** Impronta di un elemento: hash del suo JSON più la lunghezza (una collisione dovrebbe avere anche la stessa lunghezza). */
    fun print(e: JsonElement): String = e.toString().let { Integer.toHexString(it.hashCode()) + ":" + it.length }

    private fun JsonElement.str(key: String): String? = ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.contentOrNull

    /**
     * [full] = copia completa preparata da [McpSnapshot.build]; [from] = primo giorno compreso nella copia (prima di
     * quello i dati non sono stati guardati, quindi non si considerano cancellati); [sent] = impronte dell'ultimo invio
     * (vuote = si manda tutto).
     */
    fun diff(full: JsonObject, from: String, sent: Map<String, String>): Result {
        val next = sent.toMutableMap()
        val out = full.toMutableMap()

        val days = (full["days"] as? JsonArray).orEmpty()
        val keptDays = days.filter { d ->
            val key = "d:" + (d.str("date") ?: return@filter false)
            val p = print(d)
            (sent[key] != p).also { next[key] = p }
        }
        val dayKeys = days.mapNotNull { it.str("date") }.toSet()
        val goneDays = sent.keys.filter { it.startsWith("d:") }.map { it.removePrefix("d:") }
            .filter { it >= from && it !in dayKeys }
        goneDays.forEach { next.remove("d:$it") }

        val workouts = (full["workouts"] as? JsonArray).orEmpty()
        fun wKey(w: JsonElement): String? {
            val id = w.str("id") ?: return null
            return "w:" + (w.str("date") ?: "") + "|" + id
        }
        val keptWorkouts = workouts.filter { w ->
            val key = wKey(w) ?: return@filter false
            val p = print(w)
            (sent[key] != p).also { next[key] = p }
        }
        val workoutKeys = workouts.mapNotNull { wKey(it) }.toSet()
        val goneWorkoutKeys = sent.keys.filter { it.startsWith("w:") && it !in workoutKeys }
            .filter { it.removePrefix("w:").substringBefore("|") >= from }
        goneWorkoutKeys.forEach { next.remove(it) }
        // Lo stesso allenamento spostato a un altro giorno resta: si cancella solo se il suo id non c'è più
        val liveIds = workoutKeys.map { it.substringAfter("|") }.toSet()
        val goneWorkouts = goneWorkoutKeys.map { it.substringAfter("|") }.filter { it !in liveIds }.distinct()

        for (key in META_KEYS) {
            val value = full[key] ?: continue
            val p = print(value)
            if (sent["m:$key"] == p) out.remove(key) else next["m:$key"] = p
        }

        out["days"] = JsonArray(keptDays)
        out["workouts"] = JsonArray(keptWorkouts)
        out["deletedDays"] = JsonArray(goneDays.sorted().map { JsonPrimitive(it) })
        out["deletedWorkouts"] = JsonArray(goneWorkouts.map { JsonPrimitive(it) })
        out["full"] = JsonPrimitive(false)
        return Result(JsonObject(out), next, keptDays.size, keptWorkouts.size)
    }
}
