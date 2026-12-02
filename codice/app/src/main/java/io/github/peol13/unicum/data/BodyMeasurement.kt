package io.github.peol13.unicum.data

import kotlin.math.abs

/**
 * Controllo di una misura del corpo scritta a mano: peso obbligatorio, massa grassa (kg o lb) e grasso corporeo (%)
 * facoltativi. Health Connect conosce solo la percentuale: se c'è solo la massa grassa la si ricava dal peso.
 * Logica pura (con test): i campi arrivano come testo, con la virgola o il punto.
 */
object BodyMeasurement {
    val WEIGHT_KG = 20.0..300.0
    val FAT_PCT = 2.0..70.0
    /** Scarto ammesso tra la % scritta e quella che viene da massa grassa / peso (arrotondamenti). */
    const val MAX_MISMATCH_PCT = 1.0

    enum class Problem { NO_WEIGHT, WEIGHT_RANGE, PCT_RANGE, MASS_RANGE, MISMATCH }

    /** Esito: i valori da salvare (kg e %) oppure il primo problema trovato. */
    data class Check(val weightKg: Double?, val fatPct: Double?, val problem: Problem?) {
        val ok get() = problem == null && weightKg != null
    }

    /** "72,5" o "72.5" → 72.5; vuoto o non numerico → null. */
    fun parse(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

    /** Lascia scrivere solo cifre e un separatore decimale, con al massimo [decimals] decimali. */
    fun cleanInput(text: String, decimals: Int = 2): String {
        val out = StringBuilder()
        var sep = false
        var after = 0
        for (c in text) when {
            c.isDigit() && (!sep || after < decimals) -> { out.append(c); if (sep) after++ }
            (c == ',' || c == '.') && !sep && out.isNotEmpty() -> { out.append(c); sep = true }
        }
        return out.toString().take(6)
    }

    /** [weight] e [fatMass] nell'unità scelta dall'utente ([imperial] = lb), [fatPct] in %. */
    fun check(weight: String, fatMass: String, fatPct: String, imperial: Boolean = Units.imperial): Check {
        val w = parse(weight)?.let { Units.toKg(it, imperial) } ?: return Check(null, null, Problem.NO_WEIGHT)
        if (w !in WEIGHT_KG) return Check(w, null, Problem.WEIGHT_RANGE)
        val pct = parse(fatPct)
        if (fatPct.isNotBlank() && (pct == null || pct !in FAT_PCT)) return Check(w, null, Problem.PCT_RANGE)
        val massKg = parse(fatMass)?.let { Units.toKg(it, imperial) }
        val fromMass = massKg?.let { it / w * 100 }
        if (fatMass.isNotBlank() && (fromMass == null || fromMass !in FAT_PCT)) return Check(w, null, Problem.MASS_RANGE)
        if (pct != null && fromMass != null && abs(pct - fromMass) > MAX_MISMATCH_PCT) return Check(w, null, Problem.MISMATCH)
        return Check(w, pct ?: fromMass, null)
    }
}
