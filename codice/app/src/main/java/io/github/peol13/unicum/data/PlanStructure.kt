package io.github.peol13.unicum.data

/**
 * Legge la "Struttura" di una seduta del programma Notion e ne ricava i pezzi in ordine, per dividere la
 * corsa senza scrivere le ripetute a mano. Riconosce le due forme usate nel programma:
 * - ripetute: `10' di corsa facile + 3×(4' a 6:45 + 2' lento) + 5' defaticamento` (riscaldamento e
 *   defaticamento facoltativi; durate in `'` minuti, `''` secondi, `km` o `m`, anche come intervallo `40–60''`),
 *   o a parole: `50' di corsa facile + 4 allunghi da 20'' con 40–60'' di camminata`;
 * - progressivo: `15' progressivi: 5' a 7:10–6:50, 5' a 6:50–6:25, 5' a 6:25–6:05 min/km`.
 * Tutto il resto (corsa continua, test) restituisce null: la corsa resta divisa per km.
 */
object PlanStructure {

    /** Tipi di seduta per cui la struttura del programma divide la corsa. */
    val STRUCTURED_KINDS = setOf("Intervalli", "Progressivo")

    /** Una durata o distanza, anche come intervallo ("40–60''" = 50''). */
    private val amount = Regex("""^\s*(\d+(?:[.,]\d+)?)(?:\s*[–—-]\s*(\d+(?:[.,]\d+)?))?\s*(''|"|″|'|′|’|km\b|m\b)""")
    private val repeat = Regex("""^\s*(\d+)\s*[×xX]\s*\((.*)\)\s*$""")
    private val repeatStart = Regex("""\d+\s*[×xX]\s*\(""")
    /**
     * Ripetute scritte a parole: "4 allunghi da 20'' con 40–60'' di camminata" = 4×(20'' + 50''), anche senza recupero
     * ("6 allunghi da 100 m"). Il recupero viene dopo "con", "e" o "+".
     */
    private val wordRepeat = Regex("""^\s*(\d+)\s+(?:[\p{L}’']+\s+){1,3}?da\s+(.+)$""", RegexOption.IGNORE_CASE)
    private val wordRepeatStart = Regex("""\b\d+\s+(?:[\p{L}’']+\s+){1,3}?da\s+\d""", RegexOption.IGNORE_CASE)
    private val restJoin = Regex("""^\s*(?:con|e|\+|più)\s+""", RegexOption.IGNORE_CASE)
    /** "senza l'ultimo recupero", oppure "chiudi la registrazione dopo l'ultimo allungo": l'ultima ripetuta non ha recupero. */
    private val noLastRest = Regex("""senza\s+(l['’]\s*)?ultimo\s+recupero|dopo\s+l['’]\s*ultim""", RegexOption.IGNORE_CASE)

    fun parse(structure: String?): List<PlanStep>? {
        if (structure.isNullOrBlank()) return null
        val main = mainPart(structure)
        return progressive(main) ?: repeats(main)
    }

    /**
     * La sequenza: la frase con le ripetute o il progressivo (saltando quelle "non registrato", es.
     * `Riscaldamento (non registrato): 10' facili. Blocco principale: 2×(6' + 2'), poi 25' facili = 41'.`),
     * altrimenti la prima; senza etichetta davanti, ", RPE …" e il totale "= 41'"; "poi" vale come "+".
     */
    private fun mainPart(text: String): String {
        val sentences = text.replace('\n', ' ').split(Regex("""\.\s+""")).map { it.trim() }.filter { it.isNotEmpty() }
        val recorded = sentences.filterNot { it.contains("non registrat", ignoreCase = true) }
        var s = recorded.firstOrNull { sen ->
            repeatStart.containsMatchIn(sen) || wordRepeatStart.containsMatchIn(sen) || sen.contains("progressiv", ignoreCase = true)
        }
            ?: sentences.firstOrNull() ?: return ""
        s = stripLabel(s)
        s = s.substringBefore(", RPE").substringBefore(" RPE ").substringBefore(" = ")
        s = s.replace(Regex(""",?\s+poi\s+""", RegexOption.IGNORE_CASE), " + ")
        return s.trim().trimEnd('.', ',')
    }

    /** Un'etichetta senza numeri davanti ("Ripetute: 10' …", tipica dei PDF) non fa parte della sequenza. */
    private fun stripLabel(s: String): String {
        val colon = s.indexOf(':')
        return if (colon > 0 && s.substring(0, colon).none { it.isDigit() }) s.substring(colon + 1).trim() else s.trim()
    }

    /** Una durata all'inizio del testo: secondi oppure metri. */
    fun part(token: String): IntervalPart? = partAt(token)?.first

    /** La durata all'inizio del testo e dove finisce. Un intervallo ("40–60''") vale la media. */
    private fun partAt(token: String): Pair<IntervalPart, Int>? {
        val m = amount.find(token) ?: return null
        val a = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val b = m.groupValues[2].takeIf { it.isNotEmpty() }?.replace(',', '.')?.toDoubleOrNull()
        val n = if (b != null) (a + b) / 2 else a
        val p = when (m.groupValues[3]) {
            "''", "\"", "″" -> IntervalPart(seconds = n.toInt())
            "'", "′", "’" -> IntervalPart(seconds = (n * 60).toInt())
            "km" -> IntervalPart(meters = n * 1000)
            "m" -> IntervalPart(meters = n)
            else -> null
        }?.takeIf { it.isSet } ?: return null
        return p to m.range.last + 1
    }

    /** "4 allunghi da 20'' con 40–60'' di camminata" → 4 ripetute, 20'', 50''; null se il pezzo non è scritto così. */
    private fun wordRepeats(tok: String): Triple<Int, IntervalPart, IntervalPart?>? {
        val m = wordRepeat.matchEntire(tok) ?: return null
        val n = m.groupValues[1].toIntOrNull() ?: return null
        val after = m.groupValues[2]
        val (work, end) = partAt(after) ?: return null
        val tail = after.substring(end)
        // Recupero: subito dopo "con"/"e"/"+", oppure dopo qualche parola ("20'' veloci con 40'' di camminata")
        val join = Regex("""\s(?:con|e|\+|più)\s+(?=\d)""", RegexOption.IGNORE_CASE).find(tail)
        val rest = join?.let { partAt(tail.substring(it.range.last + 1))?.first }
            ?: restJoin.find(tail)?.let { partAt(tail.substring(it.range.last + 1))?.first }
        return Triple(n, work, rest)
    }

    /** Divide su " + " fuori dalle parentesi. */
    private fun splitPlus(s: String): List<String> {
        val out = mutableListOf<String>()
        var depth = 0
        var start = 0
        var i = 0
        while (i < s.length) {
            when (s[i]) {
                '(' -> depth++
                ')' -> depth--
                '+' -> if (depth == 0) { out += s.substring(start, i); start = i + 1 }
            }
            i++
        }
        out += s.substring(start)
        return out.map { it.trim() }.filter { it.isNotEmpty() }
    }

    /**
     * Un gruppo `N×(…)` seguito da un commento dopo la virgola (`6×(3' + 2'), senza l'ultimo recupero`) diventa il
     * gruppo da solo più, se il commento comincia con una durata, un pezzo a parte (`3×(4' + 2'), 5' defaticamento`).
     */
    private fun splitTrailing(tokens: List<String>): Pair<List<String>, Set<Int>> {
        val out = mutableListOf<String>()
        val dropLastRest = mutableSetOf<Int>()
        tokens.forEach { tok ->
            val start = Regex("""^\s*\d+\s*[×xX]\s*\(""").find(tok)
            if (start == null) { out += tok; return@forEach }
            var depth = 0
            var close = -1
            for (i in start.range.last until tok.length) {
                if (tok[i] == '(') depth++ else if (tok[i] == ')') { depth--; if (depth == 0) { close = i; break } }
            }
            if (close < 0) { out += tok; return@forEach }
            out += tok.substring(0, close + 1)
            val tail = tok.substring(close + 1).trim().trimStart(',', ';').trim()
            when {
                tail.isEmpty() -> Unit
                part(tail) != null -> out += tail
                noLastRest.containsMatchIn(tail) -> dropLastRest += out.lastIndex
            }
        }
        return out to dropLastRest
    }

    private fun repeats(main: String): List<PlanStep>? {
        val (tokens, dropLastRest) = splitTrailing(splitPlus(main))
        val idx = tokens.indexOfFirst { repeat.matches(it) || wordRepeats(it) != null }
        if (idx < 0) return null
        val steps = mutableListOf<PlanStep>()
        tokens.forEachIndexed { i, tok ->
            val rm = repeat.matchEntire(tok)
            val words = if (rm == null) wordRepeats(tok) else null
            if (rm != null || words != null) {
                // toIntOrNull: un numero enorme scritto per sbaglio in Notion non deve chiudere l'app
                val n: Int
                val work: IntervalPart
                val rest: IntervalPart?
                if (rm != null) {
                    n = rm.groupValues[1].toIntOrNull() ?: return null
                    val inner = splitPlus(rm.groupValues[2])
                    work = inner.getOrNull(0)?.let(::part) ?: return null
                    rest = inner.getOrNull(1)?.let(::part)
                } else {
                    n = words!!.first; work = words.second; rest = words.third
                }
                if (n !in 1..50) return null
                // A parole il commento sta nello stesso pezzo: "…; chiudi la registrazione dopo l'ultimo allungo"
                val dropLast = i in dropLastRest || (words != null && noLastRest.containsMatchIn(tok))
                for (r in 1..n) {
                    steps += PlanStep(StepKind.WORK, r, work)
                    // "senza l'ultimo recupero": l'ultima ripetuta non ha recupero
                    if (rest != null && !(r == n && dropLast)) steps += PlanStep(StepKind.REST, r, rest)
                }
            } else {
                val p = part(tok) ?: return null
                // Prima delle ripetute è riscaldamento, dopo è defaticamento
                steps += PlanStep(if (i < idx) StepKind.WARM_UP else StepKind.COOL_DOWN, null, p)
            }
        }
        return steps
    }

    private fun progressive(main: String): List<PlanStep>? {
        if (!main.contains("progressiv", ignoreCase = true) || !main.contains(':')) return null
        val blocks = main.substringAfter(':').split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val parts = blocks.map { part(it) ?: return null }
        if (parts.size < 2) return null
        return parts.mapIndexed { i, p -> PlanStep(StepKind.WORK, i + 1, p) }
    }
}
