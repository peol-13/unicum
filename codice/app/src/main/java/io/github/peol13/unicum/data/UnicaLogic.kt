package io.github.peol13.unicum.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * La parte "pura" di Unica (con test): quali strumenti mandare, quando una frase è solo una richiesta di parere, il
 * calendario del programma messo nel contesto, le modifiche scritte in modo leggibile e la cronologia accorciata.
 * Ogni parola mandata al modello costa quota a ogni passo: qui si decide cosa serve davvero.
 */
object UnicaLogic {
    /** Il testo di una risposta senza i segni di formattazione; [bold] = i tratti da disegnare in grassetto. */
    data class Rich(val text: String, val bold: List<IntRange>)

    private val HEADING = Regex("""^\s*#{1,6}\s+(.+?)\s*$""")
    private val BULLET = Regex("""^(\s*)[*-]\s+""")
    private val BOLD = Regex("""\*\*(?=\S)(.+?)(?<=\S)\*\*""")

    /** I modelli scrivono in Markdown: **grassetto**, titoli e punti elenco diventano testo normale e grassetto vero. */
    fun rich(raw: String): Rich {
        val lines = raw.lines().joinToString("\n") { line ->
            HEADING.find(line)?.let { "**" + it.groupValues[1].replace("**", "") + "**" } ?: BULLET.replace(line, "$1• ")
        }
        val out = StringBuilder()
        val bold = ArrayList<IntRange>()
        var from = 0
        for (m in BOLD.findAll(lines)) {
            out.append(lines, from, m.range.first)
            val start = out.length
            out.append(m.groupValues[1])
            bold += start until out.length
            from = m.range.last + 1
        }
        out.append(lines, from, lines.length)
        return Rich(out.toString(), bold)
    }

    const val TOPIC_MEALS = "pasti"
    const val TOPIC_TRAINING = "allenamento"

    private class Group(val topic: String?, val tools: Set<String>, val keys: List<String>)

    private val GROUPS = listOf(
        Group(
            TOPIC_MEALS,
            setOf("cerca_alimenti", "aggiungi_pasto", "modifica_pasto", "sostituisci_alimento", "aggiungi_bevanda", "giorni", "elimina"),
            listOf("mangi", "colazion", "pranz", "cena", "merend", "spuntin", "kcal", "calori", "caff", "acqua", "bevut", "bevo", "bevand", "grammi", "pasto", "pasti", "cibo", "macro", "protein", "carboidrat", "grassi", "bicchier", "espresso", "borraccia")
        ),
        // Programma: sedute future, spostamenti, consigli
        Group(
            TOPIC_TRAINING,
            setOf("programma", "aggiungi_sedute", "modifica_seduta", "elimina"),
            listOf("allen", "corsa", "corso", "corro", "corr", " km", "sedut", "programma", "ripetut", "palestra", "pesi", "ritmo", "lungo", "scarico", "gara", "salta", "workout", "cammin", "nuot", "bici")
        ),
        // Allenamenti già fatti
        Group(
            TOPIC_TRAINING,
            setOf("allenamenti", "aggiungi_allenamento", "sensazioni_allenamento", "elimina"),
            listOf("ho corso", "ho fatto", "andat", "ultim", "sensazion", "rpe", "sforzo", "parzial", "battit", "allenamenti")
        ),
        Group(
            null,
            setOf("panoramica", "giorni", "allenamenti"),
            listOf("dorm", "sonno", "hrv", "recuper", "peso", "altezza", "obiettiv", "come sto", "ieri", "mese", "media", "andament", "statistic", "scarpe", "come va", "come sono")
        ),
        Group(TOPIC_MEALS, setOf("imposta_piano_pasti", "cerca_alimenti", "programma", "giorni"), listOf("piano", "dieta", "menu", "menù"))
    )

    private fun matching(text: String): List<Group> {
        val t = " " + text.lowercase()
        return GROUPS.filter { g -> g.keys.any { t.contains(it) } }
    }

    /** I gruppi dell'ultima frase; se non dice niente, di quella prima. */
    private fun matching(texts: List<String>): List<Group> =
        texts.asReversed().take(2).map { matching(it) }.firstOrNull { it.isNotEmpty() }.orEmpty()

    private val MEAL_TOOLS = setOf("cerca_alimenti", "aggiungi_pasto", "modifica_pasto", "sostituisci_alimento", "aggiungi_bevanda")
    private val TRAINING_TOOLS = setOf("programma", "aggiungi_sedute", "modifica_seduta", "allenamenti", "sensazioni_allenamento", "aggiungi_allenamento")

    /**
     * Di cosa si sta parlando: la prima cosa che lo dice andando indietro (una frase, un pasto appena scritto, uno
     * strumento usato). Vuoto = non si sa: niente istruzioni né programma in più, che invogliano a parlarne a caso.
     */
    fun topics(history: List<UnicaChat.Msg>): Set<String> {
        for (m in history.asReversed()) {
            if (m.role == "user") {
                matching(m.text).mapNotNull { it.topic }.toSet().takeIf { it.isNotEmpty() }?.let { return it }
            } else if (m.role == "assistant") {
                if (m.toolCallId?.startsWith("pasto") == true) return setOf(TOPIC_MEALS)
                val used = m.toolCalls.map { it.name }.toSet()
                if (used.any { it in MEAL_TOOLS }) return setOf(TOPIC_MEALS)
                if (used.any { it in TRAINING_TOOLS }) return setOf(TOPIC_TRAINING)
            }
        }
        return emptySet()
    }

    /** Strumenti che cambiano il programma o cancellano: non si danno al modello quando l'utente chiede solo un parere. */
    val PLAN_WRITES = setOf("modifica_seduta", "aggiungi_sedute", "imposta_piano_pasti", "elimina")

    private val ADVICE = Regex("meglio|consigl|secondo te|conviene|cosa faccio|che faccio|\\bquale\\b|\\bposso\\b|\\bdovrei\\b|\\butile\\b|\\?")
    private val COMMAND = Regex(
        "\\b(sposta(la|lo|li|le)?|metti(la|lo)?|segna(la|lo|le|li)?|lascia(la|lo)?|cambia(la|lo)?|togli(la|lo)?|elimina(la|lo)?|" +
            "cancella(la|lo)?|aggiungi|scrivi|registra(la|lo)?|salva|inserisci|modifica|crea|fallo|falla|fai|procedi|puoi|potresti|vorrei che)\\b"
    )

    /** "Quale è meglio?", "posso spostarla?": si risponde e basta. "Sposta…", "puoi spostarla?": si esegue. */
    fun isOnlyAdvice(text: String): Boolean {
        val t = text.lowercase()
        return ADVICE.containsMatchIn(t) && !COMMAND.containsMatchIn(t)
    }

    /** I nomi degli strumenti da mandare per le ultime frasi dell'utente ([about] = di cosa si parlava, se non lo dicono). */
    fun toolNames(texts: List<String>, all: List<String>, about: Set<String> = emptySet()): List<String> {
        val found = matching(texts).ifEmpty { GROUPS.filter { it.topic != null && it.topic in about } }
        val wanted = if (found.isEmpty()) all else all.filter { name -> found.any { name in it.tools } }
        return if (isOnlyAdvice(texts.lastOrNull().orEmpty())) wanted.filter { it !in PLAN_WRITES } else wanted
    }

    // ---- Cosa può cambiare di una seduta ----

    /** I campi del contenuto di una seduta si cambiano solo se l'utente ne ha parlato; giorno e stato sempre. */
    private val FIELD_WORDS = mapOf(
        "nome" to Regex("""\bnome\b|rinomin|chiamal"""),
        "km" to Regex("""\d\s*(km|k\b)|chilometr|distanza|accorci|allung"""),
        "minuti" to Regex("""minut|durata|\d\s*(min\b|')|accorci|allung|\bore?\b"""),
        "ritmo" to Regex("""ritmo (a|di|più)|\bpasso\b|\d[:.]\d\d|più (lent|veloc)"""),
        "rpe" to Regex("""\brpe\b|sforzo|più (facil|dur|intens|legger)"""),
        "struttura" to Regex("struttura|ripetut|serie|esercizi|riscaldamento|recuper"),
        "focus" to Regex("focus|obiettivo"),
        "tipo" to Regex("""\btipo\b|trasforma|fall[ao] (diventare)?|diventa|invece"""),
        "sport" to Regex("""\bsport\b|palestra|pesi|corsa invece|invece""")
    )

    /** I campi che il modello vuole cambiare ma di cui l'utente non ha parlato: si ignorano. */
    fun unrequestedFields(asked: Collection<String>, userTexts: List<String>): Set<String> {
        val t = userTexts.joinToString(" ").lowercase()
        return asked.filter { f -> FIELD_WORDS[f]?.containsMatchIn(t) == false }.toSet()
    }

    // ---- Pasti con una sola chiamata ----

    private val MEAL_SAID = Regex("\\bho mangiato\\b|\\bmangiat[oaie]\\b|\\b(a|per) (colazione|pranzo|cena|merenda)\\b|\\bcome (merenda|spuntino)\\b|\\b(colazione|pranzo|cena|merenda|spuntino):")
    private val NOT_A_NEW_MEAL = Regex(
        "\\?|\\bquant|\\bcosa\\b|\\bcome (è|va|sono)\\b|modific|cambia|\\btogli|elimin|cancell|invece|\\berano\\b|\\bera\\b|sbagliat|corregg|\\bpiano\\b|dieta|men[uù]|" +
            "bevut|\\bbevo\\b|allen|corsa|\\bcorso\\b|palestra|consigl|meglio|\\bposso\\b|dovrei|domani"
    )

    /** "A pranzo ho mangiato 80 g di pasta": un pasto da scrivere e basta. Il resto passa dalla chat con gli strumenti. */
    fun isMealLog(text: String): Boolean {
        val t = text.lowercase()
        return MEAL_SAID.containsMatchIn(t) && !NOT_A_NEW_MEAL.containsMatchIn(t)
    }

    /** Con una foto: "quante calorie ha?" chiede solo la stima; senza domande si registra. */
    fun asksOnlyEstimate(text: String): Boolean {
        val t = text.lowercase()
        if (Regex("\\b(registra|scrivi|aggiungi|segna|metti|salva|inserisci)").containsMatchIn(t)) return false
        return t.contains("?") || Regex("\\bquant|\\bstima|cosa (è|c'è|ci)|che cos").containsMatchIn(t)
    }

    @Serializable
    data class MealItem(val alimento: String = "", val grammi: Double = 0.0)

    /** Quello che il modello ha capito di un pasto (foto o frase): l'app cerca gli alimenti e scrive. */
    @Serializable
    data class ParsedMeal(val tipo: String = "", val data: String = "", val ora: String = "", val voci: List<MealItem> = emptyList(), val nota: String = "")

    private val lenient = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true; explicitNulls = false }

    /** Il JSON dentro la risposta (anche tra ``` o con parole intorno); null se non c'è. */
    fun parseMeal(reply: String): ParsedMeal? {
        val a = reply.indexOf('{')
        val b = reply.lastIndexOf('}')
        if (a < 0 || b <= a) return null
        val meal = runCatching { lenient.decodeFromString(ParsedMeal.serializer(), reply.substring(a, b + 1)) }.getOrNull() ?: return null
        return meal.copy(voci = meal.voci.filter { it.alimento.isNotBlank() && it.grammi >= 1 && it.grammi <= 5000 })
    }

    fun encodeMeal(meal: ParsedMeal): String = lenient.encodeToString(ParsedMeal.serializer(), meal)

    /** Il tipo di pasto dall'ora, se non è stato detto. */
    fun mealTypeAt(minute: Int): String = when (minute / 60) {
        in 4..10 -> "Colazione"
        in 11..14 -> "Pranzo"
        in 19..23 -> "Cena"
        else -> "Merenda"
    }

    // ---- Giorni e sedute scritti per esteso ----

    private fun short(d: LocalDate) =
        d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ITALIAN) + " " + d.dayOfMonth + "/" + d.monthValue

    /** "gio 10/12", oppure il testo com'è se non è una data. */
    fun day(date: String?): String =
        date?.let { s -> runCatching { short(LocalDate.parse(s)) }.getOrDefault(s) } ?: "senza data"

    /** Cosa è cambiato in una seduta, campo per campo; vuoto = niente. */
    fun changes(old: PlannedRun, new: PlannedRun): String {
        val out = ArrayList<String>()
        fun num(v: Double?) = v?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() }
        fun add(label: String, a: String?, b: String?) { if (a != b) out += "$label ${a ?: "–"} → ${b ?: "–"}" }
        if (old.name != new.name) add("nome", old.name, new.name)
        if (old.date != new.date) add("data", day(old.date), day(new.date))
        add("stato", old.status, new.status)
        add("tipo", old.kind, new.kind)
        add("km", num(old.km), num(new.km))
        add("minuti", old.minutes?.toString(), new.minutes?.toString())
        add("ritmo", old.pace, new.pace)
        add("RPE", old.rpe?.toString(), new.rpe?.toString())
        add("sport", old.sport, new.sport)
        if (old.structure != new.structure) out += "struttura cambiata"
        if (old.focus != new.focus) out += "obiettivo cambiato"
        return out.joinToString(", ")
    }

    /** Questa settimana e la prossima, un rigo per giorno (anche senza sedute): il modello non deve calcolare date. */
    fun calendar(today: LocalDate, runs: List<PlannedRun>): String {
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val byDay = runs.groupBy { it.date }
        val out = StringBuilder("Programma di questa settimana e della prossima (l'id serve per modificare):")
        for (i in 0L until 14L) {
            val d = monday.plusDays(i)
            if (i == 7L) out.append("\nSettimana prossima:")
            out.append('\n').append(short(d)).append(' ').append(d)
            if (d == today) out.append(" (OGGI)")
            val list = byDay[d.toString()].orEmpty()
            if (list.isEmpty()) out.append(": niente")
            list.forEach { r ->
                val info = listOfNotNull(
                    r.status, r.kind, r.km?.let { "$it km" }, r.rpe?.let { "RPE $it" },
                    r.focus?.replace('\n', ' ')?.let { if (it.length <= 70) it else it.take(70) + "…" }
                ).joinToString(", ")
                out.append(": «").append(r.name).append("» [id ").append(r.id).append("] ").append(info)
            }
        }
        return out.toString()
    }

    // ---- Cronologia ----

    /** Quanti messaggi al massimo si rimandano al modello. */
    private const val MAX_HISTORY = 20

    /** Esiti degli strumenti del giro precedente: più di così si taglia. */
    private const val OLD_TOOL_CHARS = 600

    /**
     * La conversazione da mandare: il giro in corso e quello prima per intero (esiti lunghi tagliati), dei giri più
     * vecchi solo domande e risposte (gli strumenti usati lì si pagherebbero a ogni richiesta).
     */
    fun compact(history: List<UnicaChat.Msg>): List<UnicaChat.Msg> {
        val users = history.indices.filter { history[it].role == "user" }
        val lastUser = users.lastOrNull() ?: return history
        val keepFrom = users.getOrNull(users.size - 2) ?: lastUser
        val out = history.mapIndexedNotNull { i, m ->
            when {
                i >= lastUser -> m
                i >= keepFrom ->
                    if (m.role == "tool" && m.text.length > OLD_TOOL_CHARS) UnicaChat.Msg("tool", m.text.take(OLD_TOOL_CHARS) + "…(tagliato)", toolCallId = m.toolCallId)
                    else m
                m.role == "tool" || m.toolCalls.isNotEmpty() -> null
                else -> m
            }
        }
        // Mai spezzare una coppia richiesta-esito: si taglia solo da un messaggio dell'utente
        var from = (out.size - MAX_HISTORY).coerceAtLeast(0)
        while (from < out.size && out[from].role != "user") from++
        return if (from < out.size) out.drop(from) else out.drop(out.indexOfLast { it.role == "user" })
    }
}
