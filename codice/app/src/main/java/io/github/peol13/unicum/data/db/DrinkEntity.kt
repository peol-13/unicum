package io.github.peol13.unicum.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Una bevanda registrata fuori dai pasti (versione 13): acqua, caffè, tè, energy drink...
 * [kind] è il nome italiano del tipo (vedi `DrinkKinds`), si traduce solo quando si mostra.
 */
@Entity(tableName = "drinks", indices = [Index("date")])
data class DrinkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: String,              // "2026-11-29"
    val takenAt: Long,             // istante in cui è stata bevuta
    val kind: String,
    val ml: Int,
    val caffeineMg: Float
)
