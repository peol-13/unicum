package io.github.peol13.unicum.data

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Le risposte del telefono sui dati: **prima il giudizio a parole** (bene, poco, irregolare...), poi il confronto con i
 * giorni prima e i legami possibili (caffeina, allenamento), e solo i numeri che servono. Soglie prudenti, nessuna
 * diagnosi; i legami sono detti come ipotesi. Logica pura, con test.
 */
object UnicaInsight {
    /**
     * Una notte. [bedMinute] = ora di andare a letto in minuti dalle 12 del giorno prima (così le 23 e l'1 si
     * confrontano); [restorative] = minuti di profondo + REM, null senza le fasi.
     */
    data class Night(
        val label: String, val minutes: Int, val restorative: Int? = null, val efficiency: Int = 0,
        val bedMinute: Int = 0, val hrv: Double? = null
    )

    /** Quanti giorni prima servono per dire "di solito". */
    private const val MIN_BASE = 3

    fun hours(minutes: Int): String = when {
        minutes < 60 -> "$minutes min"
        minutes % 60 == 0 -> "${minutes / 60} h"
        else -> "${minutes / 60} h ${minutes % 60} min"
    }

    private fun clock(fromNoon: Int): String = (fromNoon + 12 * 60).let { "%02d:%02d".format(it / 60 % 24, it % 60) }

    private fun length(minutes: Int) = when {
        minutes < 5 * 60 -> "pochissimo"
        minutes < 6 * 60 + 30 -> "poco"
        minutes < 7 * 60 -> "un po' meno del necessario"
        minutes <= 9 * 60 + 15 -> "bene"
        else -> "a lungo"
    }

    /**
     * Una notte [night] rispetto alle notti [before]. [caffeineMg] = caffeina in corpo quando si è addormentato (null =
     * bevande non registrate); [trainedMinutes] = allenamento del giorno prima.
     */
    fun night(who: String, night: Night, before: List<Night>, caffeineMg: Int? = null, trainedMinutes: Int = 0): String {
        val base = before.takeIf { it.size >= MIN_BASE }
        val usual = base?.map { it.minutes }?.average()?.roundToInt()
        val restless = night.efficiency in 1..79
        val out = ArrayList<String>()
        val verdict = length(night.minutes)
        out += "$who hai dormito **$verdict**" + (if (restless) ", con diversi **risvegli**" else "") + ": ${hours(night.minutes)}" +
            when {
                usual == null -> "."
                abs(night.minutes - usual) < 30 -> ", in linea con le tue ultime notti."
                else -> ", ${hours(abs(night.minutes - usual))} ${if (night.minutes > usual) "più" else "meno"} del tuo solito (${hours(usual)})."
            }
        val deep = base?.mapNotNull { it.restorative }?.takeIf { it.size >= MIN_BASE }?.average()
        if (night.restorative != null) out += "Sonno profondo e REM ${hours(night.restorative)}" + when {
            deep == null -> "."
            night.restorative < deep * 0.85 -> ", meno del solito: il recupero è stato più debole."
            night.restorative > deep * 1.15 -> ", più del solito: notte che ristora."
            else -> ", nella tua norma."
        }
        val bed = base?.map { it.bedMinute }?.average()?.roundToInt()
        if (bed != null && abs(night.bedMinute - bed) >= 45) {
            out += "A letto alle ${clock(night.bedMinute)}, ${if (night.bedMinute > bed) "più tardi" else "prima"} del solito (${clock(bed)})."
        }
        val hrv = base?.mapNotNull { it.hrv }?.takeIf { it.size >= MIN_BASE }?.average()
        if (night.hrv != null && hrv != null) {
            val change = ((night.hrv - hrv) / hrv * 100).roundToInt()
            if (abs(change) >= 8) out += "HRV ${night.hrv.roundToInt()} ms, ${if (change > 0) "sopra" else "sotto"} la tua media del ${abs(change)}%."
        }
        val bad = night.minutes < 7 * 60 || restless || (usual != null && night.minutes <= usual - 30)
        if (caffeineMg != null) {
            if (caffeineMg >= Caffeine.SLEEP_THRESHOLD_MG) {
                out += "Quando hai preso sonno avevi ancora circa $caffeineMg mg di caffeina" +
                    if (bad) ": può aver pesato." else ", ma stavolta non sembra aver pesato."
            } else if (bad) out += "La caffeina non sembra la causa: a letto ne avevi poca."
        }
        if (trainedMinutes >= 60) out += "Il giorno prima avevi fatto $trainedMinutes minuti di allenamento."
        return out.joinToString(" ")
    }

    private fun spread(values: List<Int>): Double {
        val mean = values.average()
        return sqrt(values.sumOf { (it - mean) * (it - mean) } / values.size)
    }

    /** Più notti [nights] (in ordine) rispetto a quelle [before]. [lateCaffeine] = notti iniziate con troppa caffeina. */
    fun week(who: String, nights: List<Night>, before: List<Night>, lateCaffeine: Int = 0): String {
        if (nights.size == 1) return night("$who (una sola notte registrata)", nights[0], before)
        val average = nights.map { it.minutes }.average().roundToInt()
        val irregular = nights.size >= 3 && (spread(nights.map { it.minutes }) >= 60 || spread(nights.map { it.bedMinute }) >= 60)
        val out = ArrayList<String>()
        out += "$who hai dormito **${length(average)}**" + (if (irregular) " e in modo **irregolare**" else "") +
            ": in media ${hours(average)} a notte su ${nights.size} notti."
        if (before.size >= MIN_BASE) {
            val usual = before.map { it.minutes }.average().roundToInt()
            out += if (abs(average - usual) < 20) "Più o meno come nei giorni prima."
            else "Sono ${hours(abs(average - usual))} a notte ${if (average > usual) "in più" else "in meno"} rispetto ai giorni prima."
        }
        val worst = nights.minBy { it.minutes }
        val best = nights.maxBy { it.minutes }
        if (best.minutes - worst.minutes >= 45) {
            out += "La notte peggiore ${worst.label} (${hours(worst.minutes)}), la migliore ${best.label} (${hours(best.minutes)})."
        }
        if (lateCaffeine > 0) {
            out += (if (lateCaffeine == 1) "Una notte è iniziata" else "$lateCaffeine notti sono iniziate") + " con ancora parecchia caffeina in corpo."
        }
        return out.joinToString(" ")
    }

    private fun against(value: Int, goal: Int) = when {
        value < goal * 0.75 -> "molto sotto"
        value < goal * 0.92 -> "un po' sotto"
        value <= goal * 1.08 -> "in linea con"
        value <= goal * 1.25 -> "un po' sopra"
        else -> "molto sopra"
    }

    /**
     * Calorie, proteine o acqua rispetto all'obiettivo. [values] = i giorni del periodo con dati; [partial] = il giorno
     * non è finito; [before] = i giorni con dati prima del periodo.
     */
    fun amount(who: String, verb: String, unit: String, goal: Int, values: List<Int>, partial: Boolean, before: List<Int>): String {
        val week = values.size > 1
        val value = if (week) values.average().roundToInt() else values.single()
        val out = ArrayList<String>()
        out += if (partial && !week) {
            val left = goal - value
            val share = (value * 100.0 / goal).roundToInt()
            if (left > 0) "$who sei al **$share%** dell'obiettivo: hai $verb $value $unit, ne mancano $left."
            else "$who hai **raggiunto l'obiettivo**: $value $unit su $goal" + if (value > goal * 1.08) ", e sei già oltre." else "."
        } else {
            "$who ${if (week) "in media " else ""}sei **${against(value, goal)}** l'obiettivo: $value $unit ${if (week) "al giorno " else ""}su $goal."
        }
        if (week) {
            val ok = values.count { abs(it - goal) <= goal * 0.08 }
            val swing = values.size >= 3 && spread(values) >= goal * 0.2
            out += (if (swing) "I giorni sono molto diversi tra loro" else "I giorni sono abbastanza regolari") + ", $ok su ${values.size} vicini all'obiettivo."
        }
        if (before.size >= MIN_BASE && !(partial && !week)) {
            val usual = before.average().roundToInt()
            out += if (abs(value - usual) <= usual * 0.08) "È il tuo solito."
            else "È ${if (value > usual) "più" else "meno"} del tuo solito (circa $usual $unit)."
        }
        return out.joinToString(" ")
    }

    /** Caffeina: [values] = mg dei giorni del periodo, [atBed] = mg stimati stasera all'ora di dormire (null = non è oggi). */
    fun caffeine(who: String, values: List<Int>, before: List<Int>, atBed: Int?): String {
        val value = values.average().roundToInt()
        val level = when {
            value > Caffeine.DAILY_LIMIT_MG -> "troppa"
            value >= 250 -> "parecchia"
            value >= 100 -> "una quantità normale di"
            else -> "poca"
        }
        val out = ArrayList<String>()
        out += "$who hai preso **$level** caffeina: ${if (values.size > 1) "in media " else ""}$value mg${if (values.size > 1) " al giorno" else ""}."
        if (before.size >= MIN_BASE) {
            val usual = before.average().roundToInt()
            if (abs(value - usual) >= 60) out += "È ${if (value > usual) "più" else "meno"} del tuo solito (circa $usual mg)."
        }
        if (atBed != null) out += if (atBed >= Caffeine.SLEEP_THRESHOLD_MG) "All'ora di dormire ne avrai ancora circa $atBed mg: può disturbare il sonno."
        else "Per stasera non dovrebbe disturbare il sonno."
        return out.joinToString(" ")
    }

    /** HRV o passi: il valore (o la media) rispetto ai giorni prima. */
    fun trend(who: String, what: String, unit: String, values: List<Int>, before: List<Int>): String {
        val value = values.average().roundToInt()
        val shown = "${if (values.size > 1) "in media " else ""}$value $unit"
        if (before.size < MIN_BASE) return "$who $what: $shown. Non ho ancora abbastanza giorni per un confronto."
        val usual = before.average()
        val change = ((value - usual) / usual * 100).roundToInt()
        val judged = when {
            change >= 8 -> "**sopra** il tuo solito"
            change <= -8 -> "**sotto** il tuo solito"
            else -> "**nella tua norma**"
        }
        return "$who $what: $judged, $shown contro ${usual.roundToInt()} dei giorni prima."
    }
}
