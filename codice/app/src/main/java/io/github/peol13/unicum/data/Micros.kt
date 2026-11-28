package io.github.peol13.unicum.data

import io.github.peol13.unicum.i18n.tk
import kotlinx.serialization.Serializable

/**
 * Vitamine e minerali di un alimento (per 100 g) o di una voce di pasto (per la quantità mangiata).
 * Ogni valore è null se non è noto: "non noto" non vuol dire zero, e i totali del giorno lo dicono.
 *
 * Scelta dei nutrienti (28/11/2026, con l'utente): quelli che le Tabelle CREA hanno per la maggior parte degli
 * alimenti del catalogo (ferro, calcio, potassio, vitamina C ~70-75%, vitamina A 65%) più il magnesio (~41%),
 * utile a chi si allena. Folati, B12 e vitamina D nelle schede CREA quasi non ci sono (17%, 5%, 1%).
 *
 * Nel database Room è una classe `@Embedded`: colonne `ironMg`, `calciumMg`, … in `meal_entries`, `foods` e
 * `custom_foods` (versione 12).
 */
@Serializable
data class Micros(
    val ironMg: Float? = null,
    val calciumMg: Float? = null,
    val potassiumMg: Float? = null,
    val magnesiumMg: Float? = null,
    val vitaminCMg: Float? = null,
    /** Vitamina A in microgrammi di retinolo equivalente (RE). */
    val vitaminAUg: Float? = null
) {
    operator fun get(n: Micronutrient): Float? = when (n) {
        Micronutrient.IRON -> ironMg
        Micronutrient.CALCIUM -> calciumMg
        Micronutrient.POTASSIUM -> potassiumMg
        Micronutrient.MAGNESIUM -> magnesiumMg
        Micronutrient.VITAMIN_C -> vitaminCMg
        Micronutrient.VITAMIN_A -> vitaminAUg
    }

    val isEmpty: Boolean get() = Micronutrient.entries.all { get(it) == null }

    /** Gli stessi valori moltiplicati per [factor] (una porzione: grammi / 100). */
    fun scaled(factor: Float) = Micros(
        ironMg?.times(factor), calciumMg?.times(factor), potassiumMg?.times(factor),
        magnesiumMg?.times(factor), vitaminCMg?.times(factor), vitaminAUg?.times(factor)
    )

    companion object {
        /** Da una mappa nutriente → valore; null se non c'è nessun valore. */
        fun of(values: Map<Micronutrient, Float?>): Micros? = Micros(
            values[Micronutrient.IRON], values[Micronutrient.CALCIUM], values[Micronutrient.POTASSIUM],
            values[Micronutrient.MAGNESIUM], values[Micronutrient.VITAMIN_C], values[Micronutrient.VITAMIN_A]
        ).takeUnless { it.isEmpty }
    }
}

/** null resta null; un oggetto senza valori diventa null (così nel DB e nei backup non restano oggetti vuoti). */
fun Micros?.orNullIfEmpty(): Micros? = this?.takeUnless { it.isEmpty }

/**
 * I micronutrienti seguiti, con unità e valori di riferimento giornalieri per un adulto.
 *
 * Riferimenti: LARN 2014 (SINU, IV revisione), PRI per ferro, calcio, magnesio, vitamine C e A; AI per il potassio.
 * Ferro 10 mg (donne in età fertile 18 mg, fino a 49 anni), calcio 1000 mg (1200 mg da 60 anni), potassio 3900 mg,
 * magnesio 240 mg, vitamina C 105 mg uomini / 85 mg donne, vitamina A 700 µg uomini / 600 µg donne.
 */
enum class Micronutrient(val label: String, val unit: String, val decimals: Int) {
    IRON(tk("Ferro (Fe)"), "mg", 1),
    CALCIUM(tk("Calcio (Ca)"), "mg", 0),
    POTASSIUM(tk("Potassio (K)"), "mg", 0),
    MAGNESIUM(tk("Magnesio (Mg)"), "mg", 0),
    VITAMIN_C(tk("Vitamina C"), "mg", 0),
    VITAMIN_A(tk("Vitamina A"), "µg", 0);

    /** Fabbisogno giornaliero di riferimento (LARN 2014) per sesso ed età. */
    fun reference(isMale: Boolean, age: Int): Float = when (this) {
        IRON -> if (!isMale && age < 50) 18f else 10f
        CALCIUM -> if (age >= 60) 1200f else 1000f
        POTASSIUM -> 3900f
        MAGNESIUM -> 240f
        VITAMIN_C -> if (isMale) 105f else 85f
        VITAMIN_A -> if (isMale) 700f else 600f
    }
}

/**
 * Totale di un micronutriente su più voci: somma dei valori noti, e per quante voci il valore c'è.
 * [known] < [items] = totale incompleto (alcuni alimenti non hanno il dato), da dire all'utente.
 */
data class MicroTotal(val amount: Float?, val known: Int, val items: Int)

object MicroTotals {
    fun of(meals: List<Meal>, n: Micronutrient): MicroTotal {
        val values = meals.mapNotNull { it.micros?.get(n) }
        return MicroTotal(values.takeIf { it.isNotEmpty() }?.sum(), values.size, meals.size)
    }

    /** Voci con almeno un micronutriente noto. */
    fun withAnyData(meals: List<Meal>): Int = meals.count { it.micros?.isEmpty == false }
}
