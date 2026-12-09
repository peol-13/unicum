package io.github.peol13.unicum.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

/**
 * Le chat con Unica, salvate **solo sul telefono** (cartella `files/unica`, una per file, foto comprese): si riaprono
 * dall'elenco anche dopo giorni e si continuano dal punto in cui erano. Non vanno nel backup né sul server. In più tiene
 * il conto dei "neuroni" di Workers AI usati oggi da questo telefono, per tenere d'occhio il livello gratuito.
 */
object UnicaStore {
    /** Una riga mostrata nella chat. [kind]: "user", "unica" o "note" (azione fatta sull'app). [photo] = nome del file. */
    class Line(
        val kind: String, val text: String, val photo: String? = null, val cost: String? = null,
        /** Per le righe "note": come annullare ([UnicaUndo]), la richiesta del modello e se è già stato annullato. */
        val undo: String? = null, val callId: String? = null, val undone: Boolean = false,
        /** Una stima non ancora scritta ([UnicaLogic.ParsedMeal]): tasto "Registra", senza chiamare il modello. */
        val pending: String? = null
    )

    class Chat(
        val id: String,
        var title: String,
        val createdAt: Long,
        var updatedAt: Long,
        val lines: MutableList<Line> = mutableListOf(),
        /** Quello che si manda al modello (compresi gli esiti degli strumenti), per riprendere la conversazione. */
        val history: MutableList<UnicaChat.Msg> = mutableListOf()
    )

    private fun dir(context: Context) = File(context.applicationContext.filesDir, "unica").also { it.mkdirs() }

    fun newChat(): Chat = Chat(UUID.randomUUID().toString().take(12), "", System.currentTimeMillis(), System.currentTimeMillis())

    fun list(context: Context): List<Chat> =
        dir(context).listFiles { f -> f.name.endsWith(".json") }.orEmpty()
            .mapNotNull { runCatching { read(it) }.getOrNull() }
            .filter { it.lines.isNotEmpty() }
            .sortedByDescending { it.updatedAt }

    fun load(context: Context, id: String): Chat? = File(dir(context), "$id.json").takeIf { it.exists() }?.let { runCatching { read(it) }.getOrNull() }

    fun save(context: Context, chat: Chat) {
        if (chat.lines.isEmpty()) return
        if (chat.title.isBlank()) {
            chat.title = chat.lines.firstOrNull { it.kind == "user" }?.let { it.text.trim().ifEmpty { "Foto" } }?.take(48) ?: "Chat"
        }
        chat.updatedAt = System.currentTimeMillis()
        val o = JSONObject().put("id", chat.id).put("title", chat.title).put("createdAt", chat.createdAt).put("updatedAt", chat.updatedAt)
            .put("lines", JSONArray(chat.lines.map { l ->
                JSONObject().put("kind", l.kind).put("text", l.text).also { j ->
                    l.photo?.let { j.put("photo", it) }; l.cost?.let { j.put("cost", it) }
                    l.undo?.let { j.put("undo", it) }; l.callId?.let { j.put("callId", it) }
                    if (l.undone) j.put("undone", true)
                    l.pending?.let { j.put("pending", it) }
                }
            }))
            .put("history", JSONArray(chat.history.map { m ->
                JSONObject().put("role", m.role).put("text", m.text).also { j ->
                    if (m.toolCalls.isNotEmpty()) j.put("toolCalls", JSONArray(m.toolCalls.map { c -> JSONObject().put("id", c.id).put("name", c.name).put("arguments", c.arguments) }))
                    m.toolCallId?.let { j.put("toolCallId", it) }
                }
            }))
        val file = File(dir(context), "${chat.id}.json")
        val tmp = File(dir(context), "${chat.id}.json.tmp")
        tmp.writeText(o.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(file)) { file.writeText(o.toString(), Charsets.UTF_8); tmp.delete() }
    }

    fun delete(context: Context, id: String) {
        dir(context).listFiles { f -> f.name == "$id.json" || f.name.startsWith("$id-") }.orEmpty().forEach { it.delete() }
    }

    /** Salva una foto mandata in una chat e dà il nome del file. */
    fun savePhoto(context: Context, chatId: String, bytes: ByteArray): String {
        val name = "$chatId-${System.currentTimeMillis()}.jpg"
        File(dir(context), name).writeBytes(bytes)
        return name
    }

    fun photoBytes(context: Context, name: String): ByteArray? = File(dir(context), name).takeIf { it.exists() }?.readBytes()

    private fun read(f: File): Chat {
        val o = JSONObject(f.readText(Charsets.UTF_8))
        val chat = Chat(o.getString("id"), o.optString("title"), o.optLong("createdAt"), o.optLong("updatedAt"))
        o.optJSONArray("lines")?.let { a ->
            for (i in 0 until a.length()) a.getJSONObject(i).let { j ->
                chat.lines += Line(
                    j.getString("kind"), j.optString("text"), j.optString("photo").ifEmpty { null }, j.optString("cost").ifEmpty { null },
                    j.optString("undo").ifEmpty { null }, j.optString("callId").ifEmpty { null }, j.optBoolean("undone"),
                    j.optString("pending").ifEmpty { null }
                )
            }
        }
        o.optJSONArray("history")?.let { a ->
            for (i in 0 until a.length()) a.getJSONObject(i).let { j ->
                val calls = j.optJSONArray("toolCalls")?.let { c ->
                    (0 until c.length()).map { c.getJSONObject(it).let { x -> UnicaChat.Call(x.optString("id"), x.optString("name"), x.optString("arguments")) } }
                }.orEmpty()
                chat.history += UnicaChat.Msg(j.getString("role"), j.optString("text"), calls, j.optString("toolCallId").ifEmpty { null })
            }
        }
        return chat
    }

    // ---- Conto dei neuroni di oggi (il giorno di Workers AI cambia a mezzanotte UTC) ----

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("unica", Context.MODE_PRIVATE)

    private fun todayUtc(): String = LocalDate.now(ZoneOffset.UTC).toString()

    fun addNeurons(context: Context, n: Double) {
        val p = prefs(context)
        val base = if (p.getString("day", null) == todayUtc()) p.getFloat("neurons", 0f) else 0f
        p.edit().putString("day", todayUtc()).putFloat("neurons", base + n.toFloat()).apply()
    }

    fun neuronsToday(context: Context): Double {
        val p = prefs(context)
        return if (p.getString("day", null) == todayUtc()) p.getFloat("neurons", 0f).toDouble() else 0.0
    }
}
