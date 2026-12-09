package io.github.peol13.unicum.data

import android.content.Context
import io.github.peol13.unicum.UnicumAppState
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/**
 * Gli strumenti che l'app mette a disposizione di Unica. Il modello gira sul server ma **gli strumenti girano qui, sul
 * telefono**: leggono e scrivono i dati veri e al modello torna solo l'esito. Regole (scelte dell'utente):
 * le scritture si applicano subito, senza conferma; **le cancellazioni** (e lo scollegamento di Notion) chiedono prima
 * conferma all'utente con [confirm]; i cibi vengono solo dal database dell'app, mai inventati.
 */
object UnicaTools {
    /** [undo] = come tornare indietro (JSON letto da [UnicaUndo]), per il tasto "Annulla" sotto l'azione. */
    class Out(val reply: String, val step: String? = null, val undo: String? = null)

    /** Chiede conferma all'utente (testo → sì/no). Lo imposta la schermata della chat. */
    fun interface Confirm { suspend fun ask(text: String): Boolean }

    /** Quanti caratteri al massimo tornano al modello da una lettura (ogni caratteri costa quota). */
    private const val MAX_REPLY = 9000

    /** Giorni prima del periodo con cui il telefono confronta le risposte. */
    private const val BASE_DAYS = 14L

    private val DAY_PARTS_DEFAULT = listOf("energia", "sonno", "metriche")

    // ---- Definizioni (compatte: ogni parola costa quota a ogni passo) ----

    private fun prop(type: String, description: String) = JSONObject().put("type", type).also { if (description.isNotEmpty()) it.put("description", description) }

    /** Le definizioni utili per le ultime frasi dell'utente (regole in [UnicaLogic.toolNames]). */
    fun definitionsFor(vararg texts: String, about: Set<String> = emptySet()): JSONArray {
        val all = definitions
        val list = (0 until all.length()).map { all.getJSONObject(it) }
        return only(UnicaLogic.toolNames(texts.toList(), list.map { it.getString("name") }, about).toSet(), list)
    }

    /** Solo le definizioni con questi nomi. */
    fun definitionsNamed(names: Set<String>): JSONArray {
        val all = definitions
        return only(names, (0 until all.length()).map { all.getJSONObject(it) })
    }

    private fun only(names: Set<String>, list: List<JSONObject>) = JSONArray(list.filter { it.getString("name") in names })

    private fun obj(vararg p: Pair<String, JSONObject>) = JSONObject().also { o -> p.forEach { (k, v) -> o.put(k, v) } }

    private fun tool(name: String, description: String, properties: JSONObject = JSONObject(), required: List<String> = emptyList()) = JSONObject()
        .put("name", name).put("description", description)
        .put("parameters", JSONObject().put("type", "object").put("properties", properties).put("required", JSONArray(required)))

    private val foodItem = JSONObject().put("type", "object")
        .put("properties", obj("alimento" to prop("string", "Nome esatto trovato con cerca_alimenti"), "grammi" to prop("number", "Grammi")))
        .put("required", JSONArray(listOf("alimento", "grammi")))

    private fun kindsText(kinds: List<String>) =
        if (kinds.isEmpty()) "Tipo di seduta" else "Tipo, uno di: " + kinds.joinToString(", ") + " (se nessuno va bene, lascia vuoto)"

    private fun sessionItem(kinds: List<String>) = JSONObject().put("type", "object").put(
        "properties", obj(
            "nome" to prop("string", "Titolo della seduta"), "data" to prop("string", "aaaa-mm-gg"),
            "sport" to prop("string", "Corsa, Pesi o Corpo libero"), "tipo" to prop("string", kindsText(kinds)),
            "km" to prop("number", "Km"), "minuti" to prop("number", "Minuti"), "ritmo" to prop("string", "es. 5:30"),
            "rpe" to prop("number", "Sforzo 1-10"), "struttura" to prop("string", "Come si svolge: ripetute o esercizi"),
            "focus" to prop("string", "Obiettivo"), "settimana" to prop("number", "Numero di settimana")
        )
    ).put("required", JSONArray(listOf("nome", "data")))

    /** Le definizioni vanno rifatte a ogni richiesta: i tipi di seduta sono quelli del programma di chi usa l'app. */
    val definitions: JSONArray get() = build(runCatching { TrainingPlan.kindNames }.getOrDefault(emptyList()))

    private fun build(kinds: List<String>): JSONArray = JSONArray()
        .put(tool("panoramica", "Profilo dell'utente (peso, altezza, obiettivi kcal e macro), obiettivi di corsa, scarpe e tipi di seduta. Da usare per i consigli."))
        .put(
            tool(
                "giorni", "Dati dei giorni da 'da' a 'a' (max 31): bilancio kcal e macro, pasti, bevande, attività, sonno, HRV e altre metriche.",
                obj(
                    "da" to prop("string", "aaaa-mm-gg (default: 6 giorni fa)"), "a" to prop("string", "aaaa-mm-gg (default: oggi)"),
                    "parti" to JSONObject().put("type", "array").put("items", JSONObject().put("type", "string"))
                        .put("description", "Quali parti: energia, pasti, bevande, attivita, sonno, metriche (default: energia, sonno, metriche)")
                )
            )
        )
        .put(
            tool(
                "allenamenti", "Allenamenti registrati da 'da' a 'a' (max 60 giorni). Con id: tutti i dettagli (parziali, ripetute, zone del battito, esercizi).",
                obj("da" to prop("string", "aaaa-mm-gg (default: 13 giorni fa)"), "a" to prop("string", "aaaa-mm-gg (default: oggi)"), "id" to prop("string", "Id di un allenamento"))
            )
        )
        .put(
            tool(
                "programma", "Sedute del programma di allenamento (tipo allenamento) o piano dei pasti (tipo pasti), nell'intervallo se indicato.",
                obj("tipo" to prop("string", "allenamento o pasti"), "da" to prop("string", "aaaa-mm-gg"), "a" to prop("string", "aaaa-mm-gg")), listOf("tipo")
            )
        )
        .put(tool("cerca_alimenti", "Cerca un alimento nel database dell'app e su Open Food Facts (valori per 100 g). Sempre prima di scrivere un pasto.", obj("query" to prop("string", "Nome semplice (mandorle, pasta, mela)")), listOf("query")))
        .put(
            tool(
                "aggiungi_pasto", "Scrive un pasto. Gli alimenti devono venire da cerca_alimenti.",
                obj(
                    "tipo" to prop("string", "Colazione, Pranzo, Cena oppure Merenda"),
                    "voci" to JSONObject().put("type", "array").put("items", foodItem).put("description", "Alimenti e grammi"),
                    "data" to prop("string", "aaaa-mm-gg (default: oggi)"), "ora" to prop("string", "HH:MM (default: adesso)")
                ), listOf("tipo", "voci")
            )
        )
        .put(
            tool(
                "modifica_pasto", "Cambia un alimento già scritto (id da giorni con parti pasti): grammi, tipo di pasto o orario.",
                obj("id" to prop("number", "Id della voce"), "grammi" to prop("number", "Nuovi grammi"), "tipo" to prop("string", "Nuovo tipo di pasto"), "ora" to prop("string", "Nuovo orario HH:MM")), listOf("id")
            )
        )
        .put(
            tool(
                "sostituisci_alimento", "Corregge un alimento già scritto con un altro (\"non era X ma Y\"): mai riscrivere il pasto.",
                obj("id" to prop("number", "Id della voce sbagliata"), "alimento" to prop("string", "Quello giusto"), "grammi" to prop("number", "Solo se cambiano")),
                listOf("id", "alimento")
            )
        )
        .put(
            tool(
                "elimina", "Elimina un pasto (id voce), una seduta del programma (id seduta) o un allenamento scritto a mano (id). Chiede conferma all'utente.",
                obj("cosa" to prop("string", "pasto, seduta o allenamento"), "id" to prop("string", "Id da giorni, programma o allenamenti")), listOf("cosa", "id")
            )
        )
        .put(
            tool(
                "aggiungi_bevanda", "Registra acqua, caffè o altre bevande.",
                obj("tipo" to prop("string", "Es. espresso, bicchiere d'acqua, borraccia, tè"), "ml" to prop("number", "Millilitri (default: standard del tipo)"), "data" to prop("string", "aaaa-mm-gg"), "ora" to prop("string", "HH:MM")),
                listOf("tipo")
            )
        )
        .put(
            tool(
                "aggiungi_allenamento", "Scrive un allenamento fatto (a mano).",
                obj(
                    "sport" to prop("string", "Corsa, Pesi, Corpo libero o altro"), "minuti" to prop("number", "Durata"), "kcal" to prop("number", "Calorie (se mancano si stimano)"),
                    "km" to prop("number", "Km"), "data" to prop("string", "aaaa-mm-gg"), "ora" to prop("string", "Inizio HH:MM")
                ), listOf("sport", "minuti")
            )
        )
        .put(
            tool(
                "sensazioni_allenamento", "Tipo, sforzo (RPE 1-10) e nota di un allenamento già registrato (id da allenamenti).",
                obj("id" to prop("string", "Id allenamento"), "tipo" to prop("string", "Tipo di seduta"), "rpe" to prop("number", "1-10"), "nota" to prop("string", "Nota")), listOf("id")
            )
        )
        .put(tool("aggiungi_sedute", "Aggiunge sedute al programma di allenamento.", obj("sedute" to JSONObject().put("type", "array").put("items", sessionItem(kinds))), listOf("sedute")))
        .put(
            tool(
                "modifica_seduta", "Cambia campi di una seduta del programma (id da programma). Stato: Da fare, Completata o Saltata.",
                obj(
                    "id" to prop("string", "Id seduta"), "nome" to prop("string", ""), "data" to prop("string", "aaaa-mm-gg"), "stato" to prop("string", ""),
                    "tipo" to prop("string", kindsText(kinds)), "sport" to prop("string", "Corsa, Pesi o Corpo libero"), "km" to prop("number", ""), "minuti" to prop("number", ""), "ritmo" to prop("string", ""),
                    "rpe" to prop("number", ""), "struttura" to prop("string", ""), "focus" to prop("string", "")
                ), listOf("id")
            )
        )
        .put(
            tool(
                "imposta_piano_pasti", "Scrive il piano dei pasti dei giorni indicati (sostituisce quel pasto). Alimenti da cerca_alimenti.",
                obj(
                    "giorni" to JSONObject().put("type", "array").put(
                        "items", JSONObject().put("type", "object").put(
                            "properties", obj(
                                "data" to prop("string", "aaaa-mm-gg"), "tipo" to prop("string", "Colazione, Pranzo, Cena o Altro"),
                                "voci" to JSONObject().put("type", "array").put("items", foodItem)
                            )
                        ).put("required", JSONArray(listOf("data", "tipo", "voci")))
                    ).put("description", "Un elemento per ogni pasto di ogni giorno")
                ), listOf("giorni")
            )
        )

    // ---- Esecuzione ----

    suspend fun run(context: Context, name: String, arguments: String, confirm: Confirm, said: List<String>? = null): Out {
        val args = runCatching { JSONObject(arguments.ifBlank { "{}" }) }.getOrNull() ?: return Out("errore: argomenti non validi")
        // Il modello a volte "sistema" campi che nessuno ha chiesto: si tolgono prima di scrivere
        if (name == "modifica_seduta" && said != null) UnicaLogic.unrequestedFields(args.keys().asSequence().toList(), said).forEach { args.remove(it) }
        return try {
            when (name) {
                "panoramica" -> Out(cap(UnicaData.overview(context).toString()))
                "giorni" -> days(context, args)
                "allenamenti" -> workouts(context, args)
                "programma" -> program(context, args)
                "cerca_alimenti" -> search(context, args)
                "aggiungi_pasto" -> addMeal(context, args)
                "modifica_pasto" -> editMeal(context, args)
                "sostituisci_alimento" -> {
                    val e = UnicumRepository.mealEntities(context, listOf(args.optLong("id", -1))).firstOrNull() ?: return Out("errore: voce non trovata")
                    val wanted = args.optString("alimento").trim()
                    val food = resolveFood(context, wanted) ?: return Out("errore: non ho trovato '$wanted'")
                    replace(context, e, food, args.optDouble("grammi", Double.NaN).takeIf { !it.isNaN() }?.roundToInt())
                }
                "elimina" -> delete(context, args, confirm)
                "aggiungi_bevanda" -> addDrink(context, args)
                "aggiungi_allenamento" -> addWorkout(context, args)
                "sensazioni_allenamento" -> feeling(context, args)
                "aggiungi_sedute" -> addSessions(context, args, confirm)
                "modifica_seduta" -> editSession(context, args, confirm)
                "imposta_piano_pasti" -> setMealPlan(context, args)
                else -> Out("errore: strumento sconosciuto")
            }
        } catch (e: Exception) {
            Out("errore: " + (e.message ?: e.javaClass.simpleName))
        }
    }

    private fun cap(s: String): String =
        if (s.length <= MAX_REPLY) s else s.take(MAX_REPLY) + " ...[troncato: chiedi un intervallo più breve o meno parti]"

    private fun date(args: JSONObject, key: String, default: LocalDate): LocalDate {
        val raw = args.optString(key).trim()
        if (raw.isEmpty()) return default
        return runCatching { LocalDate.parse(raw) }.getOrElse { throw IllegalArgumentException("data non valida: \"$raw\" (serve aaaa-mm-gg)") }
    }

    private fun minuteOf(args: JSONObject, key: String): Int? {
        val raw = args.optString(key).trim()
        if (raw.isEmpty()) return null
        val m = Regex("^(\\d{1,2})[:.](\\d{2})$").matchEntire(raw) ?: throw IllegalArgumentException("orario non valido: \"$raw\" (serve HH:MM)")
        val h = m.groupValues[1].toInt()
        val mi = m.groupValues[2].toInt()
        if (h !in 0..23 || mi !in 0..59) throw IllegalArgumentException("orario non valido: \"$raw\"")
        return h * 60 + mi
    }

    private fun norm(s: String) = FoodCatalog.normalize(s)

    // ---- Lettura ----

    private suspend fun days(context: Context, a: JSONObject): Out {
        val today = LocalDate.now()
        val to = date(a, "a", today)
        val from = date(a, "da", to.minusDays(6))
        if (from.isAfter(to)) return Out("errore: 'da' è dopo 'a'")
        if (ChronoUnit.DAYS.between(from, to) >= 31) return Out("errore: al massimo 31 giorni per volta")
        val parts = a.optJSONArray("parti")?.let { arr -> (0 until arr.length()).map { arr.optString(it).trim().lowercase() } }
            ?.filter { it in UnicaData.DAY_PARTS }?.toSet()?.takeIf { it.isNotEmpty() } ?: DAY_PARTS_DEFAULT.toSet()
        val res = UnicaData.days(context, from, to, parts)
        if (res.isEmpty()) return Out("nessun dato tra $from e $to")
        return Out(cap(res.toString()))
    }

    private suspend fun workouts(context: Context, a: JSONObject): Out {
        val id = a.optString("id").trim()
        if (id.isNotEmpty()) {
            val w = UnicaData.workout(context, id) ?: return Out("errore: allenamento non trovato")
            return Out(cap(w.toString()))
        }
        val to = date(a, "a", LocalDate.now())
        val from = date(a, "da", to.minusDays(13))
        if (from.isAfter(to)) return Out("errore: 'da' è dopo 'a'")
        if (ChronoUnit.DAYS.between(from, to) >= 60) return Out("errore: al massimo 60 giorni per volta")
        val res = UnicaData.workouts(context, from.toString(), to.toString())
        if (res.isEmpty()) return Out("nessun allenamento tra $from e $to")
        return Out(cap(res.toString()))
    }

    private fun program(context: Context, a: JSONObject): Out {
        val from = a.optString("da").trim().ifEmpty { null }
        val to = a.optString("a").trim().ifEmpty { null }
        return when (a.optString("tipo").trim().lowercase()) {
            "allenamento", "allenamenti" -> Out(cap(UnicaData.plan(context, from, to).toString()))
            "pasti" -> Out(cap(UnicaData.mealPlan(context, from, to).toString()))
            else -> Out("errore: tipo deve essere allenamento o pasti")
        }
    }

    /** Solo database dell'app e alimenti tuoi (senza rete): serve a ritrovare un alimento già scritto. */
    private fun foods(query: String): List<Food> = FoodCatalog.search(query, null, UserSettings.customFoods)

    /** Prodotti trovati su Open Food Facts in questa sessione, per nome: aggiungi_pasto li ritrova senza richiamare il servizio. */
    private val seenOnline = java.util.concurrent.ConcurrentHashMap<String, Food>()

    /** Come il dialog dei pasti: alimenti tuoi, già mangiati o salvati, database dell'app; se non bastano, Open Food Facts. */
    private suspend fun localSearch(context: Context, query: String): FoodCatalog.Result {
        val cached = UnicumRepository.searchCachedFoods(context, query)
        val used = UnicumRepository.usedFoods(context)
        return FoodCatalog.searchResult(query, null, UserSettings.customFoods + cached + used)
    }

    /** Open Food Facts ha anche schede sbagliate (es. 610 kcal con macro da 140): si scartano quelle con kcal lontane da quelle dei macro. */
    private fun coherent(f: Food): Boolean {
        val fromMacros = 4 * f.proteinPer100g + 4 * f.carbsPer100g + 9 * f.fatsPer100g
        return kotlin.math.abs(f.caloriesPer100g - fromMacros) <= maxOf(40f, fromMacros * 0.35f)
    }

    private suspend fun onlineSearch(query: String, localNames: Set<String>): Pair<List<Food>, Boolean> {
        val r = OpenFoodFacts.search(query, limit = 10)
        val found = r.getOrNull().orEmpty().filter { it.name.lowercase() !in localNames && coherent(it) }.distinctBy { it.name.lowercase() }
        found.forEach { seenOnline[norm(it.name)] = it }
        return found to r.isFailure
    }

    private suspend fun search(context: Context, args: JSONObject): Out {
        val q = args.optString("query").trim()
        if (q.isEmpty()) return Out("errore: manca la query")
        val local = localSearch(context, q)
        val strong = local.foods.filterIndexed { i, _ -> local.strength[i] == 0 }
        // Poche corrispondenze buone nell'app: si cerca anche su Open Food Facts (prodotti confezionati e piatti con marca)
        var online = emptyList<Food>()
        var onlineFailed = false
        if (strong.size < 3) {
            val names = (local.foods.map { it.name.lowercase() } + FoodCatalog.defaultFoods.map { it.name.lowercase() }).toHashSet()
            val (f, failed) = onlineSearch(q, names)
            online = f
            onlineFailed = failed
        }
        val weak = local.foods.filterIndexed { i, _ -> local.strength[i] != 0 }
        val shown = (strong.take(4).map { it to "app" } + online.take(5).map { it to "online" } + weak.take(3).map { it to "app" }).take(9)
        if (shown.isEmpty()) {
            return Out("nessun risultato per '$q'" + (if (onlineFailed) " (la ricerca online non è riuscita)" else " nemmeno online") + ": prova un nome più semplice o un sinonimo")
        }
        val arr = JSONArray()
        for ((f, origin) in shown) {
            arr.put(
                JSONObject().put("nome", f.name).put("origine", origin).put("kcal_100g", f.caloriesPer100g)
                    .put("proteine_100g", f.proteinPer100g.toDouble()).put("carboidrati_100g", f.carbsPer100g.toDouble()).put("grassi_100g", f.fatsPer100g.toDouble())
                    .also { o -> f.brand?.takeIf { it.isNotBlank() }?.let { o.put("marca", it) } }
            )
        }
        return Out(arr.toString())
    }

    /** L'alimento a cui si riferisce [wanted]: nome esatto nell'app, poi tra i prodotti già trovati online, poi la migliore corrispondenza (anche online). */
    private suspend fun resolveFood(context: Context, wanted: String): Food? {
        val local = localSearch(context, wanted)
        local.foods.firstOrNull { norm(it.name) == norm(wanted) }?.let { return it }
        seenOnline[norm(wanted)]?.let { return it }
        local.foods.firstOrNull()?.takeIf { local.strength[0] == 0 }?.let { return it }
        val names = (local.foods.map { it.name.lowercase() } + FoodCatalog.defaultFoods.map { it.name.lowercase() }).toHashSet()
        val (online, _) = onlineSearch(wanted, names)
        return online.firstOrNull { norm(it.name) == norm(wanted) } ?: online.firstOrNull() ?: local.foods.firstOrNull()
    }

    // ---- Pasti ----

    private fun mealTypeOf(raw: String): String {
        val t = raw.trim().ifEmpty { "Altro" }
        MealTime.TYPES.firstOrNull { norm(it) == norm(t) }?.let { return it }
        return t.take(30).replaceFirstChar { it.uppercase() }
    }

    private fun defaultMinute(type: String, date: LocalDate): Int =
        if (date == LocalDate.now()) MealTime.now() else when (MealTime.baseType(type)) {
            "Colazione" -> 8 * 60
            "Pranzo" -> 13 * 60
            "Cena" -> 20 * 60
            else -> 16 * 60 + 30
        }

    /** "A cena" detto alle 19 non deve scrivere alle 20: un pasto di oggi non sta nel futuro. */
    private fun notLater(day: LocalDate, minute: Int): Int = if (day == LocalDate.now()) minOf(minute, MealTime.now()) else minute

    /** I cibi di una lista "voci" risolti sul database (e su Open Food Facts): tutto o niente. Ritorna (cibo, grammi) oppure l'errore da mostrare. */
    private suspend fun resolveFoods(context: Context, voci: JSONArray?): Pair<List<Pair<Food, Int>>?, String?> {
        if (voci == null || voci.length() == 0) return null to "errore: nessun alimento"
        val out = ArrayList<Pair<Food, Int>>()
        val missing = ArrayList<String>()
        for (i in 0 until voci.length()) {
            val v = voci.optJSONObject(i) ?: continue
            val wanted = v.optString("alimento").trim()
            val grams = Math.round(v.optDouble("grammi", 0.0)).toInt()
            if (wanted.isEmpty() || grams !in 1..5000) return null to "errore: alimento o grammi non validi ('$wanted', $grams)"
            val food = resolveFood(context, wanted)
            if (food == null) missing += wanted else out += food to grams
        }
        if (missing.isNotEmpty()) return null to "errore: non ho trovato nel database né online: ${missing.joinToString(", ")}. Non ho scritto niente: cercali con cerca_alimenti con un altro nome."
        // I prodotti con codice a barre usati si salvano in locale (come fa il dialog dei pasti): si ritrovano anche senza internet
        val own = UserSettings.customFoods
        val branded = out.map { it.first }.filter { f -> f.barcode != null && own.none { it.name == f.name } }
        if (branded.isNotEmpty()) UnicumRepository.cacheOnlineFoods(context, branded)
        return out to null
    }

    private suspend fun addMeal(context: Context, args: JSONObject): Out {
        val day = date(args, "data", LocalDate.now())
        val type = mealTypeOf(args.optString("tipo"))
        val minute = notLater(day, minuteOf(args, "ora") ?: defaultMinute(type, day))
        val (items, err) = resolveFoods(context, args.optJSONArray("voci"))
        if (items == null) return Out(err!!)
        // Il modello a volte riscrive l'intero pasto per correggerne un pezzo: quello che c'è già non si ripete
        val present = UnicumRepository.mealEntitiesBetween(context, day.toString(), day.toString()).filter { it.mealType == type }
        val (again, meals) = items.map { (f, g) -> f.portion(g, type, minute) }
            .partition { m -> present.any { it.foodName == m.name && it.grams.roundToInt() == m.quantityGrams } }
        val already = again.joinToString(", ") { m -> "${m.name} (id ${present.first { it.foodName == m.name }.id})" }
        if (meals.isEmpty()) return Out("non scritto: c'è già in $type: $already. Per correggere un alimento usa sostituisci_alimento.")
        UserSettings.markFoodUsed(meals.map { it.name })
        AnonCount.action("pasto")
        val ids = UnicumRepository.insertMeals(context, day.toString(), meals)
        UnicumAppState.reloadFromDatabase(context)
        HealthConnectWriter.upsertMeals(context, UnicumRepository.mealEntities(context, ids))
        val total = meals.sumOf { it.calories }
        val list = meals.zip(ids).joinToString(", ") { (m, id) -> "${m.name} ${m.quantityGrams} g (${m.calories} kcal, id $id)" }
        return Out(
            "ok: scritto $type del $day alle ${MealTime.format(minute)}: $list. Totale $total kcal." + (if (again.isEmpty()) "" else " Già presenti, non riscritti: $already."),
            "Scritto in $type (${UnicaLogic.day(day.toString())}): ${meals.joinToString(", ") { "${it.name} ${it.quantityGrams} g" }} · $total kcal",
            UnicaUndo.meals(ids)
        )
    }

    /** Gli alimenti del pasto capito dal modello, cercati come nel dialog dei pasti; a parte i nomi non trovati. */
    suspend fun foodsOf(context: Context, parsed: UnicaLogic.ParsedMeal): Pair<List<Pair<Food, Int>>, List<String>> {
        val found = ArrayList<Pair<Food, Int>>()
        val missing = ArrayList<String>()
        for (item in parsed.voci) {
            val grams = Math.round(item.grammi).toInt()
            val food = if (grams in 1..5000) resolveFood(context, item.alimento) else null
            if (food == null) missing += item.alimento else found += food to grams
        }
        return found to missing
    }

    /**
     * Il pasto capito da una sola chiamata al modello: gli alimenti si cercano qui. Con [write] = false si dice solo la
     * stima. Quelli non trovati si elencano, gli altri si scrivono. Nella risposta ci sono gli id (per correggere dopo).
     */
    suspend fun meal(context: Context, parsed: UnicaLogic.ParsedMeal, write: Boolean): Out {
        val day = runCatching { LocalDate.parse(parsed.data) }.getOrDefault(LocalDate.now())
        val said = runCatching { minuteOf(JSONObject().put("ora", parsed.ora), "ora") }.getOrNull()
        val type = mealTypeOf(parsed.tipo.ifBlank { UnicaLogic.mealTypeAt(said ?: MealTime.now()) })
        val minute = notLater(day, said ?: defaultMinute(type, day))
        val (found, missing) = foodsOf(context, parsed)
        val lost = if (missing.isEmpty()) "" else "\nNon trovati: ${missing.joinToString(", ")}."
        if (found.isEmpty()) return Out("Non ho trovato questi alimenti, non ho scritto niente.$lost")
        val meals = found.map { (f, g) -> f.portion(g, type, minute) }
        val total = meals.sumOf { it.calories }
        val list = meals.joinToString("\n") { "• ${it.name} ${it.quantityGrams} g · ${it.calories} kcal" }
        val macros = "Totale $total kcal · proteine ${meals.sumOf { it.protein.toDouble() }.roundToInt()} g, " +
            "carboidrati ${meals.sumOf { it.carbohydrates.toDouble() }.roundToInt()} g, grassi ${meals.sumOf { it.fats.toDouble() }.roundToInt()} g"
        if (!write) return Out("Stima (non ho scritto niente):\n$list\n$macros$lost")
        val online = found.map { it.first }.filter { f -> f.barcode != null && UserSettings.customFoods.none { it.name == f.name } }
        if (online.isNotEmpty()) UnicumRepository.cacheOnlineFoods(context, online)
        UserSettings.markFoodUsed(meals.map { it.name })
        AnonCount.action("pasto")
        val ids = UnicumRepository.insertMeals(context, day.toString(), meals)
        UnicumAppState.reloadFromDatabase(context)
        HealthConnectWriter.upsertMeals(context, UnicumRepository.mealEntities(context, ids))
        val shown = "Scritto in $type (${UnicaLogic.day(day.toString())}):\n$list\n$macros$lost"
        val withIds = meals.zip(ids).joinToString("; ") { (m, id) -> "${m.name} ${m.quantityGrams} g (id $id)" }
        return Out("Scritto in $type del $day: $withIds. Totale $total kcal.$lost", shown, UnicaUndo.meals(ids))
    }

    // ---- Testi facili, senza modello ----

    /**
     * Esegue quello che il telefono ha capito da solo ([UnicaLocal]). Null = non se la sente (un alimento che il database
     * non riconosce bene, o nessun dato per rispondere): ci pensa il modello. Più azioni = più risultati.
     */
    suspend fun local(
        context: Context, request: UnicaLocal.Request, written: List<Long> = emptyList(), confirm: Confirm = Confirm { false }
    ): List<Out>? = when (request) {
        is UnicaLocal.Grams -> findWritten(context, request.food, written)?.let { e ->
            listOf(editMeal(context, JSONObject().put("id", e.id).put("grammi", request.grams)))
        }
        is UnicaLocal.Session -> {
            NotionPlan.init(context); LocalPlan.init(context); PlanEdits.init(context)
            val found = sessionsOn(request.on).filter { !request.run || Sport.ofWorkout(it.sport ?: Sport.RUN.key)?.family == Sport.Family.RUN }
            // Solo se è chiaro quale: con due sedute decide il modello
            found.singleOrNull()?.let { s ->
                val args = JSONObject().put("id", s.id)
                if (request.to == null) args.put("stato", LocalPlan.STATUS_SKIPPED) else args.put("data", request.to.toString())
                listOf(editSession(context, args, confirm))
            }
        }
        is UnicaLocal.Plan -> {
            NotionPlan.init(context); LocalPlan.init(context); PlanEdits.init(context)
            if (TrainingPlan.runs.isEmpty()) null else listOf(Out(planned(request.on)))
        }
        is UnicaLocal.Eaten -> listOf(Out(eatenList(context, request.period)))
        is UnicaLocal.Replace -> {
            val e = findWritten(context, request.old, written)
            val food = if (e == null) null else resolveFood(context, request.new)
            val stem = stemOf(request.new)
            // Solo se quello trovato è davvero quello detto
            if (e == null || food == null || stem == null || !norm(food.name).contains(stem)) null else listOf(replace(context, e, food, null))
        }
        is UnicaLocal.Meal -> {
            val items = request.meal.voci.mapIndexedNotNull { i, item ->
                val r = localSearch(context, item.alimento)
                if (r.foods.isEmpty() || r.strength[0] != 0) return@mapIndexedNotNull null
                val count = request.units[i] ?: return@mapIndexedNotNull item
                // A pezzi: serve la porzione media dello stesso alimento che verrà scritto
                val portion = resolveFood(context, item.alimento)?.let { FoodPortions.of(it).firstOrNull() } ?: return@mapIndexedNotNull null
                item.copy(grammi = (portion.grams * count).toDouble())
            }
            if (items.size != request.meal.voci.size) null else listOf(meal(context, request.meal.copy(voci = items), write = true))
        }
        is UnicaLocal.Drinks -> request.drinks.flatMap { d ->
            List(d.count) {
                val args = JSONObject().put("tipo", d.kind)
                d.ml?.let { ml -> args.put("ml", ml) }
                if (d.time.isNotEmpty()) args.put("ora", d.time)
                if (d.yesterday) args.put("data", LocalDate.now().minusDays(1).toString())
                addDrink(context, args)
            }
        }
        is UnicaLocal.Question -> answer(context, request)?.let { listOf(Out(it)) }
    }

    private suspend fun answer(context: Context, q: UnicaLocal.Question): String? {
        val today = LocalDate.now()
        val to = if (q.period == UnicaLocal.Period.YESTERDAY) today.minusDays(1) else today
        val from = if (q.period == UnicaLocal.Period.WEEK) today.with(java.time.DayOfWeek.MONDAY) else to
        val days = ChronoUnit.DAYS.between(from, to).toInt() + 1
        val week = q.period == UnicaLocal.Period.WEEK
        val period = when (q.period) {
            UnicaLocal.Period.TODAY -> "Oggi"
            UnicaLocal.Period.YESTERDAY -> "Ieri"
            UnicaLocal.Period.WEEK -> "Questa settimana"
        }
        // Per i confronti: le due settimane prima del periodo
        val start = from.minusDays(BASE_DAYS)
        val all = days + BASE_DAYS.toInt()
        return when (q.about) {
            UnicaLocal.About.SLEEP -> sleepAnswer(context, q.period, from, to)
            UnicaLocal.About.KCAL, UnicaLocal.About.PROTEIN -> {
                val protein = q.about == UnicaLocal.About.PROTEIN
                val byDay = UnicumRepository.mealEntitiesBetween(context, start.toString(), to.toString()).groupBy { it.date }
                    .mapValues { (_, list) -> list.sumOf { if (protein) it.protein.toDouble() else it.kcal.toDouble() }.roundToInt() }
                var inside = byDay.filterKeys { it >= from.toString() }
                if (inside.isEmpty()) return "$period non ci sono pasti registrati."
                // La giornata di oggi è a metà: nella media della settimana non conta, se c'è altro
                if (week && inside.size > 1) inside = inside.filterKeys { it != today.toString() }
                UnicaInsight.amount(
                    period, if (protein) "preso" else "mangiato", if (protein) "g di proteine" else "kcal",
                    if (protein) UserSettings.proteinGoal else UserSettings.intakeGoalKcal, inside.values.toList(),
                    partial = !week && to == today, before = byDay.filterKeys { it < from.toString() }.values.toList()
                )
            }
            UnicaLocal.About.WATER, UnicaLocal.About.COFFEE -> {
                val history = DrinkData.history(context, all, to)
                val water = q.about == UnicaLocal.About.WATER
                fun value(d: DrinkHistoryDay) = if (water) d.waterMl else d.caffeineMg
                var inside = history.filter { it.date >= from && value(it) > 0 }
                if (inside.isEmpty()) return if (water) "$period non hai registrato acqua." else "$period non risulta caffeina."
                if (week && water && inside.size > 1) inside = inside.filter { it.date != today }
                val before = history.filter { it.date < from && value(it) > 0 }.map { value(it) }
                if (water) {
                    UnicaInsight.amount(
                        period, "bevuto", "ml di acqua", inside.map { it.goalMl }.average().roundToInt(), inside.map { value(it) },
                        partial = !week && to == today, before = before
                    )
                } else {
                    val atBed = if (to != today || week) null else {
                        val day = DrinkData.loadDay(context, today.toString(), UnicumRepository.loadHealth(context, 15, today.toString()).sleep)
                        Caffeine.atSleep(day.allDoses, day.bedtime).roundToInt()
                    }
                    UnicaInsight.caffeine(period, inside.map { value(it) }, before, atBed)
                }
            }
            UnicaLocal.About.HRV, UnicaLocal.About.STEPS -> {
                val hrv = q.about == UnicaLocal.About.HRV
                val list = UnicumRepository.loadDays(context, (0 until all).map { start.plusDays(it.toLong()) })
                fun value(d: WeekDay) = if (hrv) d.hrv?.roundToInt() else d.steps
                var inside = list.filter { it.date >= from && value(it) != null }
                // I passi di oggi sono parziali
                if (!hrv && week && inside.size > 1) inside = inside.filter { !it.isToday }
                if (inside.isEmpty()) return null
                val values = inside.mapNotNull { value(it) }
                if (!hrv && !week && to == today) return "Oggi sei a **${values.single()} passi**, la giornata non è finita."
                UnicaInsight.trend(
                    period, if (hrv) "l'HRV è" else "i passi sono", if (hrv) "ms" else "passi",
                    values, list.filter { it.date < from }.mapNotNull { value(it) }
                )
            }
        }
    }

    /** La notte (o le notti) del periodo, raccontata rispetto alle due settimane prima. */
    private suspend fun sleepAnswer(context: Context, period: UnicaLocal.Period, from: LocalDate, to: LocalDate): String? {
        val zone = ZoneId.systemDefault()
        val health = UnicumRepository.loadHealth(context, (ChronoUnit.DAYS.between(from, to) + 1 + BASE_DAYS).toInt(), to.toString())
        // Una notte per giorno: la sessione più lunga
        val nights = health.sleep.filter { it.date >= from.minusDays(BASE_DAYS).toString() && it.date <= to.toString() }
            .groupBy { it.date }.map { (_, list) -> list.maxBy { it.durationMinutes } }.sortedBy { it.date }
        val (inside, before) = nights.partition { it.date >= from.toString() }
        if (inside.isEmpty()) return null
        fun story(n: SleepNight): UnicaInsight.Night {
            val at = Instant.ofEpochMilli(n.startMillis).atZone(zone)
            return UnicaInsight.Night(
                label = UnicaLogic.day(n.date), minutes = n.durationMinutes,
                restorative = if (n.hasStages) n.deepMinutes + n.remMinutes else null, efficiency = n.efficiencyPercent,
                bedMinute = (at.hour * 60 + at.minute + 12 * 60) % (24 * 60), hrv = health.metric(MetricType.HRV_NIGHT, n.date)
            )
        }
        /** Caffeina in corpo all'inizio della notte; null se quel giorno non risulta niente di registrato. */
        suspend fun caffeine(n: SleepNight): Int? {
            val doses = DrinkData.loadDay(context, n.date, health.sleep).allDoses
            return if (doses.isEmpty()) null else Caffeine.atSleep(doses, n.startMillis).roundToInt()
        }
        if (period == UnicaLocal.Period.WEEK) {
            val late = inside.count { (caffeine(it) ?: 0) >= Caffeine.SLEEP_THRESHOLD_MG }
            return UnicaInsight.week("Questa settimana", inside.map(::story), before.map(::story), late)
        }
        val night = inside.last()
        val eve = LocalDate.parse(night.date).minusDays(1)
        val trained = UnicumRepository.loadDays(context, listOf(eve)).single().activityMinutes
        return UnicaInsight.night(
            if (period == UnicaLocal.Period.TODAY) "Stanotte" else "La notte di ieri",
            story(night), before.map(::story), caffeine(night), trained
        )
    }

    private fun sessionsOn(day: LocalDate) = TrainingPlan.runs.filter {
        it.date == day.toString() && it.status != LocalPlan.STATUS_DONE && it.status != LocalPlan.STATUS_SKIPPED
    }

    private fun planned(day: LocalDate): String {
        val name = UnicaLogic.day(day.toString())
        val found = sessionsOn(day)
        if (found.isEmpty()) {
            val next = TrainingPlan.runs.filter { (it.date ?: "") > day.toString() && it.status != LocalPlan.STATUS_SKIPPED }.minByOrNull { it.date!! }
            return "**Niente in programma** $name." + (next?.let { " La prossima seduta è «${it.name}», ${UnicaLogic.day(it.date)}." } ?: "")
        }
        return "In programma $name: " + found.joinToString("; ") { s ->
            val details = listOfNotNull(s.km?.let { "%.1f km".format(java.util.Locale.ITALY, it) }, s.minutes?.let { "$it min" }, s.pace?.let { "ritmo $it" })
            "**${s.name}**" + (if (details.isEmpty()) "" else " (${details.joinToString(", ")})") + (s.structure?.let { ": $it" } ?: "")
        } + "."
    }

    private suspend fun eatenList(context: Context, period: UnicaLocal.Period): String {
        val yesterday = period == UnicaLocal.Period.YESTERDAY
        val day = if (yesterday) LocalDate.now().minusDays(1) else LocalDate.now()
        val name = if (yesterday) "Ieri" else "Oggi"
        val meals = UnicumRepository.mealEntitiesBetween(context, day.toString(), day.toString())
        if (meals.isEmpty()) return "$name non ci sono pasti registrati."
        val total = UnicaInsight.amount(
            name, "mangiato", "kcal", UserSettings.intakeGoalKcal, listOf(meals.sumOf { it.kcal.toDouble() }.roundToInt()),
            partial = !yesterday, before = emptyList()
        )
        return total + "\n" + meals.groupBy { it.mealType }.entries.joinToString("\n") { (type, list) ->
            "- **$type**: " + list.joinToString(", ") { "${it.foodName} ${it.grams.roundToInt()} g" }
        }
    }

    private fun mealOf(e: io.github.peol13.unicum.data.db.MealEntity): Meal {
        val at = Instant.ofEpochMilli(e.createdAt).atZone(ZoneId.systemDefault())
        return Meal(
            name = e.foodName, calories = e.kcal.roundToInt(), mealType = e.mealType, quantityGrams = e.grams.roundToInt(),
            protein = e.protein, carbohydrates = e.carbs, fats = e.fats, id = e.id, minuteOfDay = at.hour * 60 + at.minute,
            fiber = e.fiber, sugars = e.sugars, salt = e.salt, micros = e.micros
        )
    }

    /** Toglie la voce sbagliata e scrive quella giusta con la stessa quantità, pasto e orario. */
    private suspend fun replace(context: Context, e: io.github.peol13.unicum.data.db.MealEntity, food: Food, grams: Int?): Out {
        val old = mealOf(e)
        val g = grams ?: old.quantityGrams
        if (g !in 1..5000) return Out("errore: grammi non validi")
        val new = food.portion(g, old.mealType, old.minuteOfDay ?: MealTime.now())
        if (food.barcode != null && UserSettings.customFoods.none { it.name == food.name }) UnicumRepository.cacheOnlineFoods(context, listOf(food))
        val ids = UnicumRepository.insertMeals(context, e.date, listOf(new))
        UnicumRepository.deleteMeal(context, e.id)
        UnicumAppState.reloadFromDatabase(context)
        HealthConnectWriter.deleteMeals(context, listOf(e.id))
        HealthConnectWriter.upsertMeals(context, UnicumRepository.mealEntities(context, ids))
        return Out(
            "ok: al posto di ${old.name} ora c'è ${new.name} ${new.quantityGrams} g (id ${ids.first()}), ${new.calories} kcal",
            "${old.mealType}: ${old.name} → ${new.name} ${new.quantityGrams} g · ${old.calories} → ${new.calories} kcal",
            UnicaUndo.replaced(e.date, old, ids)
        )
    }

    /** La voce di cui parla [said] ("cotolette"): prima tra quelle scritte in questa chat, poi tra quelle di oggi. */
    private suspend fun findWritten(context: Context, said: String, written: List<Long>): io.github.peol13.unicum.data.db.MealEntity? {
        val stem = stemOf(said) ?: return null
        fun matches(name: String) = norm(name).split(' ').any { it.startsWith(stem) }
        val today = LocalDate.now().toString()
        val fromChat = UnicumRepository.mealEntities(context, written).filter { matches(it.foodName) }
        return fromChat.maxByOrNull { it.id }
            ?: UnicumRepository.mealEntitiesBetween(context, today, today).filter { matches(it.foodName) }.singleOrNull()
    }

    /** L'inizio della prima parola, senza la vocale finale: "cotolette" e "cotoletta" si ritrovano. */
    private fun stemOf(text: String): String? =
        norm(text).split(' ').firstOrNull { it.length >= 3 }?.let { if (it.length > 4) it.dropLast(1) else it }

    private suspend fun editMeal(context: Context, a: JSONObject): Out {
        val id = a.optLong("id", -1)
        val e = UnicumRepository.mealEntities(context, listOf(id)).firstOrNull() ?: return Out("errore: voce non trovata")
        val zone = ZoneId.systemDefault()
        val at = Instant.ofEpochMilli(e.createdAt).atZone(zone)
        val old = Meal(
            name = e.foodName, calories = e.kcal.roundToInt(), mealType = e.mealType, quantityGrams = e.grams.roundToInt(),
            protein = e.protein, carbohydrates = e.carbs, fats = e.fats, id = e.id, minuteOfDay = at.hour * 60 + at.minute,
            fiber = e.fiber, sugars = e.sugars, salt = e.salt, micros = e.micros
        )
        var m = old
        a.optDouble("grammi", Double.NaN).takeIf { !it.isNaN() }?.let { g ->
            val grams = g.roundToInt()
            if (grams !in 1..5000) return Out("errore: grammi non validi")
            val food = foods(old.name).firstOrNull { norm(it.name) == norm(old.name) }
            m = m.withGrams(grams, food)
        }
        a.optString("tipo").trim().takeIf { it.isNotEmpty() }?.let { m = m.copy(mealType = mealTypeOf(it)) }
        minuteOf(a, "ora")?.let { m = m.copy(minuteOfDay = it) }
        UnicumRepository.updateMeal(context, e.date, m)
        UnicumAppState.reloadFromDatabase(context)
        HealthConnectWriter.upsertMeals(context, UnicumRepository.mealEntities(context, listOf(id)))
        return Out(
            "ok: ${m.name} ora è ${m.quantityGrams} g, ${m.calories} kcal, ${m.mealType} alle ${MealTime.format(m.minuteOfDay ?: 0)}",
            "Modificato: ${m.name} ${old.quantityGrams} → ${m.quantityGrams} g · ${m.calories} kcal, ${m.mealType}",
            UnicaUndo.mealEdit(e.date, old, m)
        )
    }

    // ---- Eliminazioni (con conferma) ----

    private suspend fun delete(context: Context, a: JSONObject, confirm: Confirm): Out {
        val what = a.optString("cosa").trim().lowercase()
        val id = a.optString("id").trim()
        when (what) {
            "pasto" -> {
                val e = UnicumRepository.mealEntities(context, listOfNotNull(id.toLongOrNull())).firstOrNull() ?: return Out("errore: voce non trovata")
                if (!confirm.ask("Eliminare «${e.foodName}» (${e.grams.roundToInt()} g) del ${e.date}?")) return Out("annullato: l'utente non ha confermato")
                UnicumRepository.deleteMeal(context, e.id)
                UnicumAppState.reloadFromDatabase(context)
                HealthConnectWriter.deleteMeals(context, listOf(e.id))
                return Out("ok: eliminato ${e.foodName}", "Eliminato: ${e.foodName} del ${e.date}")
            }
            "seduta" -> {
                val run = TrainingPlan.runs.firstOrNull { it.id == id } ?: return Out("errore: seduta non trovata")
                if (!confirm.ask("Eliminare la seduta «${run.name}» del ${run.date ?: "senza data"}?")) return Out("annullato: l'utente non ha confermato")
                if (!ensureLocalPlan(context, confirm)) return Out("annullato: l'utente non ha confermato")
                LocalPlan.delete(id)
                return Out("ok: seduta eliminata", "Eliminata la seduta: ${run.name}")
            }
            "allenamento" -> {
                val n = id.toLongOrNull() ?: return Out("errore: id non valido")
                val day = UnicumRepository.lastDays(400).firstOrNull { d -> UnicumRepository.activityEntitiesBetween(context, d, d).any { it.id == n && it.source == "manual" } }
                    ?: return Out("errore: allenamento a mano non trovato (quelli degli orologi non si eliminano)")
                val act = UnicumRepository.activityEntitiesBetween(context, day, day).first { it.id == n }
                if (!confirm.ask("Eliminare l'allenamento «${act.type}» di ${act.durationMinutes} minuti del $day?")) return Out("annullato: l'utente non ha confermato")
                UnicumRepository.deleteActivity(context, n)
                UnicumAppState.reloadFromDatabase(context)
                return Out("ok: allenamento eliminato", "Eliminato l'allenamento: ${act.type} del $day")
            }
        }
        return Out("errore: cosa deve essere pasto, seduta o allenamento")
    }

    // ---- Bevande e allenamenti ----

    private suspend fun addDrink(context: Context, a: JSONObject): Out {
        val wanted = norm(a.optString("tipo"))
        if (wanted.isEmpty()) return Out("errore: manca il tipo")
        val kinds = DrinkKinds.ALL
        val kind = kinds.firstOrNull { norm(it.label) == wanted || norm(it.key) == wanted }
            ?: kinds.firstOrNull { norm(it.label).contains(wanted) || wanted.contains(norm(it.label)) }
            ?: return Out("errore: tipo di bevanda non riconosciuto. Tipi: ${kinds.joinToString(", ") { it.label }}")
        val ml = if (a.has("ml")) a.optDouble("ml", 0.0).roundToInt() else kind.ml
        if (ml < 0 || ml > 5000) return Out("errore: ml non validi")
        val day = date(a, "data", LocalDate.now())
        val minute = minuteOf(a, "ora") ?: if (day == LocalDate.now()) MealTime.now() else 12 * 60
        val at = MealTime.toMillis(day.toString(), minute)
        val drinkId = DrinkData.insert(context, Drink(0, day.toString(), at, kind.key, ml, kind.caffeineFor(ml)))
        UnicumAppState.reloadFromDatabase(context)
        if (DrinkKinds.isWater(kind.key) && day == LocalDate.now()) WaterReminders.dismiss(context)
        return Out("ok: ${kind.label} $ml ml registrato il $day alle ${MealTime.format(minute)}", "Registrato: ${kind.label} $ml ml", UnicaUndo.drink(drinkId))
    }

    private suspend fun addWorkout(context: Context, a: JSONObject): Out {
        val sport = a.optString("sport").trim().ifEmpty { return Out("errore: manca lo sport") }
        val minutes = a.optDouble("minuti", 0.0).roundToInt()
        if (minutes !in 1..1000) return Out("errore: minuti non validi")
        val km = a.optDouble("km", Double.NaN).takeIf { !it.isNaN() && it > 0 }
        val known = Sport.entries.firstOrNull { norm(it.key) == norm(sport) }
        val type = known?.key ?: sport.take(40).replaceFirstChar { it.uppercase() }
        val met = when (known) { Sport.RUN -> 9.8; Sport.WEIGHTS, Sport.BODYWEIGHT -> 5.0; else -> 5.0 }
        val kcal = if (a.has("kcal")) a.optDouble("kcal", 0.0).roundToInt() else (UserSettings.weightKg * met * minutes / 60.0).roundToInt()
        val day = date(a, "data", LocalDate.now())
        val start = minuteOf(a, "ora")
        val ids = UnicumRepository.insertActivity(
            context, day.toString(),
            Activity(type, minutes, kcal, distanceMeters = km?.let { (it * 1000).roundToInt() }, startMinute = start)
        )
        UnicumAppState.reloadFromDatabase(context)
        return Out(
            "ok: scritto $type di $minutes minuti, $kcal kcal, il $day" + (if (a.has("kcal")) "" else " (kcal stimate)"),
            "Allenamento scritto: $type $minutes min · $kcal kcal",
            UnicaUndo.activities(ids)
        )
    }

    private suspend fun feeling(context: Context, a: JSONObject): Out {
        val id = a.optString("id").trim()
        if (UnicumRepository.loadWorkoutSummary(context, id) == null) return Out("errore: allenamento non trovato")
        val old = UnicumRepository.loadWorkoutFeedback(context)[id] ?: WorkoutFeedback()
        val rpe = if (a.has("rpe")) a.optInt("rpe", -1).also { if (it !in 1..10) return Out("errore: rpe da 1 a 10") } else old.rpe
        val new = old.copy(kind = a.optString("tipo").trim().ifEmpty { old.kind }, rpe = rpe, note = a.optString("nota").trim().ifEmpty { old.note })
        UnicumRepository.saveWorkoutFeedback(context, id, new)
        UnicumAppState.reloadFromDatabase(context)
        return Out("ok: sensazioni salvate", "Sensazioni salvate sull'allenamento", UnicaUndo.feeling(id, old, new))
    }

    // ---- Programma di allenamento ----

    /** Il programma deve stare nell'app: se veniva da Notion lo si copia (stessi id) e si scollega Notion, dopo conferma. */
    private suspend fun ensureLocalPlan(context: Context, confirm: Confirm): Boolean {
        NotionPlan.init(context); LocalPlan.init(context); PlanEdits.init(context)
        if (!NotionPlan.connected) return true
        if (!confirm.ask("Il programma ora è su Notion. Per modificarlo lo copio nell'app e scollego Notion. Procedo?")) return false
        LocalPlan.adopt(TrainingPlan.runs, "Notion")
        PlanEdits.importBackup(PlanEditsData())
        NotionPlan.disconnect()
        return true
    }

    private fun sportOf(raw: String): String? {
        if (raw.isBlank()) return null
        return Sport.entries.firstOrNull { norm(it.key) == norm(raw) }?.key
    }

    private suspend fun addSessions(context: Context, a: JSONObject, confirm: Confirm): Out {
        val arr = a.optJSONArray("sedute")
        if (arr == null || arr.length() == 0) return Out("errore: nessuna seduta")
        val runs = ArrayList<PlannedRun>()
        for (i in 0 until arr.length()) {
            val s = arr.optJSONObject(i) ?: continue
            val name = s.optString("nome").trim()
            if (name.isEmpty()) return Out("errore: ogni seduta ha bisogno di un nome")
            val day = date(s, "data", LocalDate.now()).toString()
            runs += PlannedRun(
                id = LocalPlan.newId(), name = name, date = day, kind = s.optString("tipo").trim().ifEmpty { null },
                status = LocalPlan.STATUS_TODO, km = s.optDouble("km", Double.NaN).takeIf { !it.isNaN() },
                minutes = s.optDouble("minuti", Double.NaN).takeIf { !it.isNaN() }?.roundToInt(),
                pace = s.optString("ritmo").trim().ifEmpty { null }, rpe = s.optDouble("rpe", Double.NaN).takeIf { !it.isNaN() }?.roundToInt(),
                structure = s.optString("struttura").trim().ifEmpty { null }, focus = s.optString("focus").trim().ifEmpty { null },
                week = s.optDouble("settimana", Double.NaN).takeIf { !it.isNaN() }?.roundToInt(), sport = sportOf(s.optString("sport"))
            )
        }
        if (!ensureLocalPlan(context, confirm)) return Out("annullato: l'utente non ha confermato")
        runs.forEach { LocalPlan.upsert(it) }
        return Out(
            "ok: aggiunte ${runs.size} sedute: " + runs.joinToString("; ") { "${it.name} (${it.date}, id ${it.id})" },
            "Programma: aggiunte " + runs.joinToString("; ") { "«${it.name}» ${UnicaLogic.day(it.date)}" },
            UnicaUndo.newSessions(runs)
        )
    }

    private suspend fun editSession(context: Context, a: JSONObject, confirm: Confirm): Out {
        val id = a.optString("id").trim()
        val old = TrainingPlan.runs.firstOrNull { it.id == id } ?: return Out("errore: seduta non trovata")
        fun s(k: String) = a.optString(k).trim().ifEmpty { null }
        fun n(k: String) = a.optDouble(k, Double.NaN).takeIf { !it.isNaN() }
        if (a.has("data")) date(a, "data", LocalDate.now())
        if (!ensureLocalPlan(context, confirm)) return Out("annullato: l'utente non ha confermato")
        val saved = LocalPlan.runs.firstOrNull { it.id == id }
        LocalPlan.upsert(
            old.copy(
                name = s("nome") ?: old.name, date = s("data") ?: old.date, kind = s("tipo") ?: old.kind, status = s("stato") ?: old.status,
                km = n("km") ?: old.km, minutes = n("minuti")?.roundToInt() ?: old.minutes, pace = s("ritmo") ?: old.pace,
                rpe = n("rpe")?.roundToInt() ?: old.rpe, structure = s("struttura") ?: old.structure, focus = s("focus") ?: old.focus,
                sport = sportOf(a.optString("sport")) ?: old.sport
            )
        )
        // Si racconta com'è davvero adesso, non cosa si è chiesto
        val now = TrainingPlan.runs.firstOrNull { it.id == id } ?: return Out("errore: seduta non salvata")
        val changed = UnicaLogic.changes(old, now)
        if (changed.isEmpty()) return Out("nessun cambiamento: «${old.name}» è già così (${UnicaLogic.day(old.date)}, ${old.status ?: "senza stato"})")
        val others = if (now.date == old.date) emptyList() else TrainingPlan.runs.filter { it.id != id && it.date == now.date && it.status != LocalPlan.STATUS_SKIPPED }
        val warning = if (others.isEmpty()) "" else
            ". Attenzione: ${UnicaLogic.day(now.date)} ora ha anche " + others.joinToString(" e ") { "«${it.name}»" }
        val written = LocalPlan.runs.first { it.id == id }
        return Out("ok: «${now.name}»: $changed$warning", "«${now.name}»: $changed$warning", saved?.let { UnicaUndo.session(it, written) })
    }

    // ---- Piano dei pasti ----

    private suspend fun setMealPlan(context: Context, a: JSONObject): Out {
        val arr = a.optJSONArray("giorni")
        if (arr == null || arr.length() == 0) return Out("errore: nessun giorno")
        MealPlan.init(context)
        // Si risolve tutto prima di scrivere: se manca un alimento non si cambia niente
        val plan = ArrayList<Triple<String, String, List<PlanFood>>>()
        for (i in 0 until arr.length()) {
            val d = arr.optJSONObject(i) ?: continue
            val day = date(d, "data", LocalDate.now()).toString()
            val (items, err) = resolveFoods(context, d.optJSONArray("voci"))
            if (items == null) return Out(err!!)
            plan += Triple(day, d.optString("tipo").trim(), items.map { (f, g) -> PlanFood(f, g) })
        }
        val undo = UnicaUndo.mealPlan(plan.map { (day, type, _) -> Triple(day, MealPlan.planType(type), MealPlan.meal(day, type)) }.distinctBy { it.first to it.second })
        plan.forEach { (day, type, foods) -> MealPlan.setMeal(day, type, foods) }
        return Out("ok: piano dei pasti scritto per ${plan.map { it.first }.distinct().size} giorni", "Piano dei pasti scritto: ${plan.size} pasti", undo)
    }
}
