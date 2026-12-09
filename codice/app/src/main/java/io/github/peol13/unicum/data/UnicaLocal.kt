package io.github.peol13.unicum.data

/**
 * I testi facili, capiti dal telefono senza AI: pasti con i grammi, bevande e poche domande tipiche sui dati. Regola:
 * si risponde solo se **tutta** la frase è stata capita; al minimo dubbio null e la richiesta va al modello. Solo la
 * lettura della frase (pura, con test); l'esecuzione è in [UnicaTools.local].
 */
object UnicaLocal {
    sealed interface Request
    /** [units]: voci dette a pezzi ("due mele"), per posizione in [meal]: i grammi li dà la porzione media. */
    data class Meal(val meal: UnicaLogic.ParsedMeal, val units: Map<Int, Int> = emptyMap()) : Request
    /** "Le mandorle erano 20 g": nuova quantità di un alimento già scritto. */
    data class Grams(val food: String, val grams: Int) : Request
    /** Una seduta del giorno [on] da segnare saltata ([to] null) o da spostare a [to]. [run] = detta "corsa". */
    data class Session(val on: java.time.LocalDate, val to: java.time.LocalDate?, val run: Boolean) : Request
    /** "Che allenamento ho domani?" */
    data class Plan(val on: java.time.LocalDate) : Request
    /** "Cosa ho mangiato oggi?" */
    data class Eaten(val period: Period) : Request
    data class Drinks(val drinks: List<Drink>) : Request
    /** [kind] = chiave del tipo di bevanda ([DrinkKinds]); [ml] null = quantità standard; [time] vuoto = adesso. */
    data class Drink(val kind: String, val count: Int, val ml: Int? = null, val time: String = "", val yesterday: Boolean = false)
    data class Question(val about: About, val period: Period) : Request
    /** "Non è cotoletta ma croccole": [old] già scritto, [new] quello giusto. */
    data class Replace(val old: String, val new: String) : Request

    enum class About { SLEEP, KCAL, PROTEIN, WATER, COFFEE, HRV, STEPS }
    enum class Period { TODAY, YESTERDAY, WEEK }

    fun parse(text: String, today: java.time.LocalDate): Request? {
        val t = text.lowercase().replace('’', '\'').trim().trimEnd('.', '!').replace(Regex("\\s+"), " ")
        if (t.isEmpty() || t.length > 160) return null
        return plan(t, today) ?: eaten(t) ?: question(t)
            ?: if ('?' in t) null else session(t, today) ?: grams(t) ?: replacement(t) ?: drinks(t) ?: meal(t, today)
    }

    // ---- Programma ----

    private const val SESSION = "(?:(?:il |la |l')?(corsa|allenamento|seduta))"
    private const val DAY = "(oggi|ieri|domani|dopodomani|lunedì|martedì|mercoledì|giovedì|venerdì|sabato|domenica)"
    private val WEEKDAYS = listOf("lunedì", "martedì", "mercoledì", "giovedì", "venerdì", "sabato", "domenica")

    /** Un giorno detto a parole; i giorni della settimana sono quelli in arrivo (oggi compreso). */
    private fun day(word: String, today: java.time.LocalDate): java.time.LocalDate = when (word) {
        "oggi" -> today
        "ieri" -> today.minusDays(1)
        "domani" -> today.plusDays(1)
        "dopodomani" -> today.plusDays(2)
        else -> today.plusDays(((WEEKDAYS.indexOf(word) + 1 - today.dayOfWeek.value + 7) % 7).toLong())
    }

    private val PLAN_QUESTION = Regex("(?:che|quale|cosa) (?:allenamento|seduta|corsa) (?:ho|c'è|devo fare|mi tocca) (?:per )?$DAY ?\\??")

    private fun plan(t: String, today: java.time.LocalDate): Plan? =
        PLAN_QUESTION.matchEntire(t)?.let { Plan(day(it.groupValues[1], today)) }

    private val SKIP = Regex("(?:segna(?: come)? saltat[ao]|ho saltato|salto) $SESSION(?: di)? $DAY")
    private val SKIP_AFTER = Regex("segna $SESSION di $DAY (?:come )?saltat[ao]")
    private val MOVE = Regex("sposta $SESSION(?: di $DAY)? a $DAY")

    private fun session(t: String, today: java.time.LocalDate): Session? {
        (SKIP.matchEntire(t) ?: SKIP_AFTER.matchEntire(t))?.let {
            return Session(day(it.groupValues[2], today), null, it.groupValues[1] == "corsa")
        }
        val m = MOVE.matchEntire(t) ?: return null
        val on = day(m.groupValues[2].ifEmpty { "oggi" }, today)
        val to = day(m.groupValues[3], today)
        return if (on == to) null else Session(on, to, m.groupValues[1] == "corsa")
    }

    // ---- Domande ----

    private val PERIODS = listOf(
        Regex("\\b(questa settimana|in settimana|della settimana|di questa settimana)\\b") to Period.WEEK,
        Regex("\\b(ieri notte|di ieri|ieri)\\b") to Period.YESTERDAY,
        Regex("\\b(di oggi|oggi|stanotte|sta notte|stamattina|questa notte|finora|fino ad ora)\\b") to Period.TODAY
    )

    /** Parole che non cambiano la domanda: tolte queste e il periodo deve restare solo l'argomento. */
    private val FILLERS = Regex("(?<![\\p{L}'])(com'è|come|va|è|andat[oaie]|stat[oaie]|messo|con|l'|quante|quanti|quanta|quanto|ho|le|i|il|la|lo|gli|mie|miei|mio|mia|di|totali|totale|in|sono|dimmi|mangiat[eoia]|assunt[eoia]|bevut[eoia]|pres[eoia]|fatt[eoia])(?![\\p{L}])|\\bl'")

    private val SUBJECTS = mapOf(
        "calorie" to About.KCAL, "kcal" to About.KCAL, "proteine" to About.PROTEIN, "acqua" to About.WATER,
        "caffè" to About.COFFEE, "caffe" to About.COFFEE, "caffeina" to About.COFFEE,
        "dormito" to About.SLEEP, "sonno" to About.SLEEP, "ore sonno" to About.SLEEP, "ore dormito" to About.SLEEP, "ore" to null,
        "hrv" to About.HRV, "passi" to About.STEPS
    )

    private fun question(t: String): Question? {
        var q = t.trimEnd('?', ' ')
        val found = PERIODS.filter { (re, _) -> re.containsMatchIn(q) }
        if (found.size > 1) return null
        found.forEach { (re, _) -> q = re.replace(q, " ") }
        val asks = t.endsWith("?") || Regex("^(quant|dimmi|com)").containsMatchIn(t)
        // "ho bevuto acqua oggi" è un racconto, non una domanda
        if (!asks && (t.startsWith("ho ") || found.isEmpty())) return null
        val subject = FILLERS.replace(q, " ").replace(Regex("\\s+"), " ").trim()
        // "quanto ho mangiato oggi" = le calorie
        val about = if (subject.isEmpty() && Regex("^quanto ho mangiato\\b").containsMatchIn(t)) About.KCAL else SUBJECTS[subject] ?: return null
        return Question(about, found.firstOrNull()?.second ?: Period.TODAY)
    }

    private val EATEN = Regex("(?:cosa|che cosa) ho mangiato (oggi|ieri) ?\\??")

    private fun eaten(t: String): Eaten? =
        EATEN.matchEntire(t)?.let { Eaten(if (it.groupValues[1] == "ieri") Period.YESTERDAY else Period.TODAY) }

    // ---- Correzioni di un alimento già scritto ----

    private val GRAMS_FIX = listOf(
        Regex("(?:(?:il|lo|la|le|gli|i) |l')?(.+?) (?:era|erano) (\\d{1,4}) ?(?:g|gr|grammi)"),
        Regex("(?:porta|correggi) (?:(?:il|lo|la|le|gli|i) |l')?(.+?) a (\\d{1,4}) ?(?:g|gr|grammi)")
    )

    private fun grams(t: String): Grams? {
        val m = GRAMS_FIX.firstNotNullOfOrNull { it.matchEntire(t) } ?: return null
        val food = m.groupValues[1].trim()
        val g = m.groupValues[2].toInt()
        return if (g in 1..2000 && FOOD_NAME.matches(food) && !NOT_FOOD.containsMatchIn(food)) Grams(food, g) else null
    }

    private const val ARTICLE = "(?:(?:il|lo|la|le|gli|i|un|uno|una|delle|dei|del) |l')?"
    private const val OF = "(?:di |del |dello |della |dell'|dei |degli |delle )"
    private val REPLACEMENTS = listOf(
        Regex("non (?:è|era|sono|erano) $ARTICLE(.+?),? ma $ARTICLE(.+)") to false,
        Regex("(?:al posto|invece) $OF(.+?) (?:metti|c'era|c'erano|era|erano) $ARTICLE(.+)") to false,
        Regex("(?:sostituisci|cambia) $ARTICLE(.+?) con $ARTICLE(.+)") to false,
        Regex("(?:metti )?$ARTICLE(.+?) (?:al posto|invece) $OF(.+)") to true
    )

    private fun replacement(t: String): Replace? {
        val said = t.replace(Regex("^(sì|si|no|ok|guarda)\\b[ ,]*"), "")
        for ((re, newFirst) in REPLACEMENTS) {
            val m = re.matchEntire(said) ?: continue
            val a = m.groupValues[1].trim()
            val b = m.groupValues[2].trim()
            val (old, new) = if (newFirst) b to a else a to b
            if (!FOOD_NAME.matches(old) || !FOOD_NAME.matches(new)) return null
            return Replace(old, new)
        }
        return null
    }

    // ---- Pezzi comuni di pasti e bevande ----

    private val MEAL_WORDS = linkedMapOf(
        "colazione" to ("Colazione" to "08:00"), "pranzo" to ("Pranzo" to "13:00"), "cena" to ("Cena" to "20:00"),
        "merenda" to ("Merenda" to "16:30"), "spuntino" to ("Merenda" to "16:30")
    )

    private class Frame(val rest: String, val type: String, val time: String, val yesterday: Boolean)

    private val WHEN = Regex("\\b(?:(?:a|per|come|di) )?(colazione|pranzo|cena|merenda|spuntino)\\b:?|\\b(oggi|ieri sera|ieri|stamattina|stasera)\\b")
    private val VERB = Regex("^(?:ho (?:mangiato|bevuto|preso|fatto)|mangiato|bevuto|preso|registra|aggiungi|segna|scrivi)\\b")

    /** Toglie "a pranzo", "ieri", "ho mangiato"… e li ricorda; null se ci sono due pasti diversi. */
    private fun frame(t: String): Frame? {
        var type = ""
        var time = ""
        var yesterday = false
        val meals = HashSet<String>()
        var rest = WHEN.replace(t) { m ->
            val meal = m.groupValues[1]
            if (meal.isNotEmpty()) {
                meals += meal
                MEAL_WORDS.getValue(meal).let { type = it.first; time = it.second }
            } else when (val word = m.groupValues[2]) {
                "ieri", "ieri sera" -> { yesterday = true; if (word == "ieri sera" && time.isEmpty()) time = "20:00" }
                "stamattina" -> if (time.isEmpty()) time = "08:00"
                "stasera" -> if (time.isEmpty()) time = "20:00"
            }
            " "
        }
        if (meals.size > 1) return null
        rest = rest.replace(Regex("\\s+"), " ").trim(' ', ',', ':')
        rest = VERB.replace(rest, "").trim(' ', ',', ':')
        return Frame(rest, type, time, yesterday)
    }

    private fun pieces(rest: String) = rest.split(Regex(",| e | \\+ | poi | più ")).map { it.trim() }.filter { it.isNotEmpty() }

    // ---- Bevande ----

    private val NUMBERS = mapOf("un" to 1, "uno" to 1, "una" to 1, "un'" to 1, "due" to 2, "tre" to 3, "quattro" to 4, "cinque" to 5)

    private val DRINKS = listOf(
        "caff[eè] doppio" to "Caffè doppio", "caff[eè] (?:con la )?moka|moka" to "Caffè moka", "caff[eè] americano" to "Caffè americano",
        "decaffeinato|caff[eè] deca" to "Decaffeinato", "caff[eè]|espresso|espressi" to "Espresso", "cappuccin[oi]" to "Cappuccino",
        "bicchier[ei](?: d'acqua| di acqua)" to "Bicchiere d'acqua", "bottigliett[ae](?: d'acqua| di acqua)?" to "Bottiglietta d'acqua",
        "borracci[ae](?: d'acqua| di acqua)?" to "Borraccia", "t[eè] verde" to "Tè verde", "t[eè] nero" to "Tè nero", "energy drink" to "Energy drink"
    ).map { (re, key) -> Regex("(?:(\\d{1,2}|un'|un|uno|una|due|tre|quattro|cinque) ?)?(?:$re)") to key }

    private val WATER_ML = Regex("(\\d{2,4}) ?ml (?:di |d')acqua")

    private fun drinks(t: String): Drinks? {
        val f = frame(t) ?: return null
        val out = pieces(f.rest).map { piece ->
            val ml = WATER_ML.matchEntire(piece)
            if (ml != null) {
                val v = ml.groupValues[1].toInt()
                if (v > 3000) return null
                Drink("Bicchiere d'acqua", 1, v, f.time, f.yesterday)
            } else {
                val (m, key) = DRINKS.firstNotNullOfOrNull { (re, key) -> re.matchEntire(piece)?.let { it to key } } ?: return null
                val n = m.groupValues[1]
                val count = if (n.isEmpty()) 1 else NUMBERS[n] ?: n.toIntOrNull() ?: return null
                if (count !in 1..10) return null
                Drink(key, count, null, f.time, f.yesterday)
            }
        }
        return if (out.isEmpty()) null else Drinks(out)
    }

    // ---- Pasti ----

    private val GRAMS_FIRST = Regex("(\\d{1,4}) ?(?:g|gr|grammi) (?:di |d')?(.+)")
    private val GRAMS_LAST = Regex("(.+?) (\\d{1,4}) ?(?:g|gr|grammi)")
    private val FOOD_NAME = Regex("[a-zàèéìòù']+(?: [a-zàèéìòù']+){0,4}")

    private val COUNTED = Regex("(\\d{1,2}|un'|un|uno|una|due|tre|quattro|cinque) ?(.+)")
    private val SAYS_MEAL = Regex("\\b(ho mangiato|colazione|pranzo|cena|merenda|spuntino|registra|aggiungi|segna)\\b")

    /** Parole che dicono che non è un semplice "ho mangiato questo". */
    private val NOT_FOOD = Regex("\\b(togli|elimina|cancella|cambia|modifica|invece|erano|era|sbagliato|domani|piano|dieta|non|circa|quasi|mezzo|mezza|metà|ma|però|senza)\\b")

    private fun meal(t: String, today: java.time.LocalDate): Meal? {
        if (NOT_FOOD.containsMatchIn(t)) return null
        val f = frame(t) ?: return null
        // "una banana" vale solo se è chiaro che si sta registrando un pasto
        val logging = SAYS_MEAL.containsMatchIn(t)
        val units = HashMap<Int, Int>()
        val items = pieces(f.rest).mapIndexed { i, piece ->
            val counted = if (logging && !GRAMS_FIRST.matches(piece) && !GRAMS_LAST.matches(piece)) COUNTED.matchEntire(piece) else null
            if (counted != null) {
                val n = counted.groupValues[1]
                val count = NUMBERS[n] ?: n.toIntOrNull() ?: return null
                val name = counted.groupValues[2].trim()
                if (count !in 1..10 || !FOOD_NAME.matches(name)) return null
                units[i] = count
                return@mapIndexed UnicaLogic.MealItem(name, 0.0)
            }
            val first = GRAMS_FIRST.matchEntire(piece)
            val last = if (first == null) GRAMS_LAST.matchEntire(piece) else null
            val grams = (first?.groupValues?.get(1) ?: last?.groupValues?.get(2))?.toIntOrNull() ?: return null
            val food = (first?.groupValues?.get(2) ?: last?.groupValues?.get(1))!!.trim()
            if (grams !in 1..2000 || !FOOD_NAME.matches(food)) return null
            UnicaLogic.MealItem(food, grams.toDouble())
        }
        if (items.isEmpty()) return null
        val date = if (f.yesterday) today.minusDays(1).toString() else ""
        return Meal(UnicaLogic.ParsedMeal(tipo = f.type, data = date, ora = f.time, voci = items), units)
    }
}
