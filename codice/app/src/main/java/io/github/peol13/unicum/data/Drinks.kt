package io.github.peol13.unicum.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.peol13.unicum.i18n.tk
import io.github.peol13.unicum.i18n.tr
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

/** Una bevanda registrata fuori dai pasti. [kind] = nome italiano del tipo ([DrinkKinds]). */
data class Drink(
    val id: Long = 0,
    val date: String,
    val takenAt: Long,
    val kind: String,
    val ml: Int,
    val caffeineMg: Float
) {
    val label: String get() = DrinkKinds.label(kind)

    /** Conta come acqua bevuta solo l'acqua (un espresso non è idratazione). */
    val waterMl: Int get() = if (DrinkKinds.isWater(kind)) ml else 0
}

/** Una dose di caffeina: quando e quanti milligrammi. */
data class CaffeineDose(val atMillis: Long, val mg: Double)

/**
 * I tipi di bevanda che si aggiungono con un tocco. Caffeina per porzione da valori medi (EFSA 2015, tabelle dei
 * produttori): un espresso al bar ne ha 40-75 mg, una moka 60-100, una lattina di cola 30-35. Il nome è anche la
 * chiave salvata nel database (italiano, tradotto quando si mostra).
 */
object DrinkKinds {
    enum class Group { WATER, COFFEE, TEA, OTHER }

    data class Kind(val key: String, val ml: Int, val caffeineMg: Int, val group: Group) {
        val label: String get() = tr(key)
        /** Caffeina per una quantità diversa da quella standard (in proporzione; le compresse non hanno ml). */
        fun caffeineFor(ml: Int): Float = if (this.ml <= 0) caffeineMg.toFloat() else caffeineMg * ml / this.ml.toFloat()
    }

    /** Quantità e caffeina di un tipo cambiate dall'utente (es. la sua borraccia da 600 ml). */
    data class Size(val ml: Int, val caffeineMg: Int)

    /** Le quantità cambiate, per chiave. Le salva [UserSettings.chooseDrinkSize]; i tipi qui sotto le usano già. */
    var customSizes by mutableStateOf(emptyMap<String, Size>())

    /** I valori di partenza, senza le modifiche dell'utente. */
    val DEFAULTS: List<Kind> = listOf(
        Kind(tk("Bicchiere d'acqua"), 200, 0, Group.WATER),
        Kind(tk("Bottiglietta d'acqua"), 500, 0, Group.WATER),
        Kind(tk("Borraccia"), 850, 0, Group.WATER),
        Kind(tk("Espresso"), 30, 65, Group.COFFEE),
        Kind(tk("Caffè doppio"), 60, 130, Group.COFFEE),
        Kind(tk("Caffè moka"), 50, 90, Group.COFFEE),
        Kind(tk("Caffè americano"), 200, 80, Group.COFFEE),
        Kind(tk("Cappuccino"), 150, 65, Group.COFFEE),
        Kind(tk("Decaffeinato"), 30, 3, Group.COFFEE),
        Kind(tk("Tè nero"), 250, 45, Group.TEA),
        Kind(tk("Tè verde"), 250, 30, Group.TEA),
        Kind(tk("Cola"), 330, 32, Group.OTHER),
        Kind(tk("Energy drink"), 250, 80, Group.OTHER),
        Kind(tk("Pre-allenamento"), 300, 200, Group.OTHER),
        Kind(tk("Compressa di caffeina"), 0, 100, Group.OTHER)
    )

    private fun sized(kind: Kind): Kind =
        customSizes[kind.key]?.let { kind.copy(ml = it.ml, caffeineMg = it.caffeineMg) } ?: kind

    val ALL: List<Kind> get() = DEFAULTS.map(::sized)

    val WATER_GLASS: Kind get() = sized(DEFAULTS[0])
    val WATER_BOTTLE: Kind get() = sized(DEFAULTS[1])
    val WATER_FLASK: Kind get() = sized(DEFAULTS[2])
    val ESPRESSO: Kind get() = sized(DEFAULTS[3])

    /** Acqua in quantità libera (il pulsante "Altro…" dell'acqua): non è tra i tipi fissi. */
    val WATER_FREE = Kind(tk("Acqua"), 250, 0, Group.WATER)

    /** Il testo salvato nelle preferenze (logica pura, con test) e nel backup: una riga "chiave|ml|mg" per tipo cambiato. */
    fun encodeSizes(sizes: Map<String, Size>): String =
        sizes.entries.joinToString("\n") { "${it.key}|${it.value.ml}|${it.value.caffeineMg}" }

    /** Il contrario di [encodeSizes]; le righe rovinate o di tipi sconosciuti si saltano. */
    fun decodeSizes(text: String?): Map<String, Size> = text.orEmpty().lines().mapNotNull { line ->
        val parts = line.split("|")
        val ml = parts.getOrNull(1)?.toIntOrNull()
        val mg = parts.getOrNull(2)?.toIntOrNull()
        if (ml == null || mg == null || DEFAULTS.none { it.key == parts[0] }) null else parts[0] to Size(ml, mg)
    }.toMap()

    /** Tipo "libero": quantità e caffeina scritte a mano. */
    val OTHER_KEY = tk("Altra bevanda")

    fun byKey(key: String): Kind? = if (key == WATER_FREE.key) WATER_FREE else ALL.firstOrNull { it.key == key }

    fun isWater(key: String): Boolean = byKey(key)?.group == Group.WATER

    fun label(key: String): String = tr(key)

    /** Con caffeina: quelli che il pulsante rapido della Home può proporre. */
    val caffeinated: List<Kind> get() = ALL.filter { it.caffeineMg > 0 && it.key != "Decaffeinato" }

    /**
     * I due tipi con caffeina proposti nella card della Home: i più bevuti di recente ([recent], dal più usato),
     * completati con espresso e tè nero.
     */
    fun quickCaffeine(recent: List<String>): List<Kind> =
        (recent.mapNotNull { byKey(it) }.filter { it.caffeineMg > 0 } + ESPRESSO + ALL.first { it.key == "Tè nero" })
            .distinctBy { it.key }.take(2)
}

/**
 * Acqua e caffeina che arrivano dai pasti registrati: l'"Acqua" del catalogo conta come acqua bevuta, e caffè,
 * cappuccino, tè, cola e cioccolato fondente portano caffeina (mg per 100 g, valori medi).
 */
object MealDrinks {
    private val caffeinePer100g = mapOf(
        "Caffè espresso" to 217.0,
        "Cappuccino" to 43.0,
        "Tè senza zucchero" to 18.0,
        "Coca Cola" to 10.0,
        "Coca Cola Zero" to 10.0,
        "Cioccolato fondente 70%" to 80.0,
        "Cioccolato al latte" to 20.0,
        "Gelato al caffè" to 40.0
    )

    /** Gli alimenti del catalogo che si bevono (quantità in ml); gli altri (cioccolato, gelato) sono in grammi. */
    private val liquids = setOf("Acqua", "Caffè espresso", "Cappuccino", "Tè senza zucchero", "Coca Cola", "Coca Cola Zero")

    fun isLiquid(foodName: String): Boolean = foodName in liquids

    /** true se l'alimento porta acqua o caffeina: compare tra le bevande del giorno. */
    fun counts(foodName: String): Boolean = foodName == "Acqua" || caffeinePer100g.containsKey(foodName)

    fun caffeineMg(foodName: String, grams: Int): Double = (caffeinePer100g[foodName] ?: 0.0) * grams / 100.0

    fun waterMl(foodName: String, grams: Int): Int = if (foodName == "Acqua") grams else 0

    /** Dosi di caffeina dei pasti di [date]. */
    fun doses(date: String, meals: List<Meal>): List<CaffeineDose> = meals.mapNotNull { m ->
        val mg = caffeineMg(m.name, m.quantityGrams)
        if (mg <= 0) null else CaffeineDose(MealTime.toMillis(date, m.minuteOfDay ?: MealTime.typical(m.mealType)), mg)
    }

    fun waterMl(meals: List<Meal>): Int = meals.sumOf { waterMl(it.name, it.quantityGrams) }
}

/**
 * Quanta caffeina c'è nel corpo durante la giornata. Modello a un compartimento con assorbimento: dopo un caffè il
 * livello sale per circa 45-60 minuti, poi scende dimezzandosi ogni [HALF_LIFE_H] ore (media degli adulti: 3-7 ore,
 * più lenta con la pillola o in gravidanza, più veloce per chi fuma). È una stima, non una misura. Logica pura, con test.
 */
object Caffeine {
    const val HALF_LIFE_H = 5.0
    const val ABSORPTION_HALF_LIFE_MIN = 12.0
    /** Fino a 400 mg al giorno per un adulto sano (EFSA 2015). */
    const val DAILY_LIMIT_MG = 400
    /** Sopra questa quantità all'ora di dormire la caffeina può accorciare il sonno profondo: soglia prudente. */
    const val SLEEP_THRESHOLD_MG = 50
    /** Dopo l'ora di dormire si guardano le prime 2 ore: un caffè preso tardi ha il picco già a letto. */
    private const val SLEEP_WINDOW_MIN = 120L

    private val ke = ln(2.0) / (HALF_LIFE_H * 60)            // al minuto
    private val ka = ln(2.0) / ABSORPTION_HALF_LIFE_MIN      // al minuto

    /** Milligrammi in corpo all'istante [at]. */
    fun level(doses: List<CaffeineDose>, at: Long): Double = doses.sumOf { d ->
        val t = (at - d.atMillis) / 60_000.0
        if (t <= 0) 0.0 else d.mg * ka / (ka - ke) * (exp(-ke * t) - exp(-ka * t))
    }

    /** Il livello ogni [stepMin] minuti tra [from] e [to] (estremi compresi). */
    fun curve(doses: List<CaffeineDose>, from: Long, to: Long, stepMin: Int = 5): List<Pair<Long, Double>> {
        val step = stepMin * 60_000L
        val out = ArrayList<Pair<Long, Double>>()
        var t = from
        while (t < to) { out += t to level(doses, t); t += step }
        out += to to level(doses, to)
        return out
    }

    /** Il massimo nelle prime 2 ore dopo [bedtime]: quanta caffeina c'è mentre ti addormenti. */
    fun atSleep(doses: List<CaffeineDose>, bedtime: Long): Double =
        (0..SLEEP_WINDOW_MIN step 5).maxOf { level(doses, bedtime + it * 60_000L) }

    /**
     * Fino a che ora si può prendere ancora [extraMg] di caffeina restando sotto la soglia del sonno, cercando da
     * [now] all'ora di dormire. null = già adesso sarebbe troppo.
     */
    fun lastOkTime(doses: List<CaffeineDose>, bedtime: Long, extraMg: Double, now: Long): Long? {
        fun ok(t: Long) = atSleep(doses + CaffeineDose(t, extraMg), bedtime) <= SLEEP_THRESHOLD_MG
        if (now >= bedtime || !ok(now)) return null
        // Più il caffè è tardi, più ne resta a letto: si cerca il confine a passi di 5 minuti
        var lo = now
        var hi = bedtime
        while (hi - lo > 5 * 60_000L) {
            val mid = lo + (hi - lo) / 2
            if (ok(mid)) lo = mid else hi = mid
        }
        return lo - lo % (5 * 60_000L)
    }

    /** Ora abituale di andare a letto (minuto della notte, vedi [SleepRegularity]); 23:00 se non ci sono notti. */
    fun usualBedMinute(nights: List<SleepNight>, zone: ZoneId = ZoneId.systemDefault()): Int =
        SleepRegularity.summarize(nights.takeLast(14).map { it.startMillis to it.endMillis }, zone)?.avgBed ?: (23 * 60)

    /** L'istante di andare a letto la sera di [date], con l'orario abituale [bedMinute] (oltre le 24 = dopo mezzanotte). */
    fun bedtimeOf(date: LocalDate, bedMinute: Int, zone: ZoneId = ZoneId.systemDefault()): Long =
        date.atStartOfDay(zone).toInstant().toEpochMilli() + bedMinute * 60_000L

    fun minuteOfDay(millis: Long, zone: ZoneId = ZoneId.systemDefault()): Int =
        Instant.ofEpochMilli(millis).atZone(zone).let { it.hour * 60 + it.minute }
}

/**
 * Quanta acqua bere in un giorno: un minimo (2 litri, o quello scelto dall'utente) che sale con lo sforzo degli
 * allenamenti. Il sudore si stima dalle calorie (circa 1 ml per kcal: quasi tutta l'energia diventa calore, e
 * ogni ml di sudore che evapora ne porta via circa 0,6 kcal); da reintegrare al 125%, come consigliano ACSM e ISSN
 * (125-150% di quanto perso). Le calorie contengono già durata, intensità e peso. Logica pura, con test.
 */
object Hydration {
    const val DEFAULT_MIN_ML = 2000
    const val SWEAT_ML_PER_KCAL = 1.0
    const val REPLACE_FACTOR = 1.25
    /** MET di riserva quando la fonte non dà le calorie (attività moderata-intensa). */
    private const val FALLBACK_MET = 8.0

    /** Acqua consigliata dopo un allenamento da [kcal] (a passi di 50 ml, al massimo 3 litri). */
    fun afterWorkoutMl(kcal: Double): Int = round50(kcal.coerceAtLeast(0.0) * SWEAT_ML_PER_KCAL * REPLACE_FACTOR).coerceAtMost(3000)

    /** Le calorie di un allenamento: quelle della fonte o, se mancano, una stima da durata e peso. */
    fun workoutKcal(kcal: Double?, minutes: Double, weightKg: Int): Double =
        kcal?.takeIf { it > 0 } ?: (FALLBACK_MET * weightKg * minutes.coerceAtLeast(0.0) / 60.0)

    /** Quanto aggiungere al minimo per gli allenamenti del giorno ([workoutKcal] in totale), al massimo 4 litri. */
    fun extraMl(workoutKcal: Int): Int = round50(workoutKcal.coerceAtLeast(0) * SWEAT_ML_PER_KCAL * REPLACE_FACTOR).coerceAtMost(4000)

    /** Obiettivo del giorno: il minimo ([minMl], null = 2 litri) più l'aggiunta per gli allenamenti. */
    fun goalMl(minMl: Int?, workoutKcal: Int): Int = round50((minMl ?: DEFAULT_MIN_ML).toDouble()) + extraMl(workoutKcal)

    private fun round50(ml: Double): Int = (ml / 50.0).roundToInt() * 50
}
