package com.napstop

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class StopCategory(val label: String) {
    HOME("Home"),
    WORK("Work"),
    TRANSIT("Transit"),
    PIN("Stop");

    companion object {
        fun fromName(raw: String?): StopCategory =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: PIN
    }
}

@Entity(tableName = "saved_alarms")
data class SavedAlarm(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val radius: Float = 500f,
    val timestamp: Long = System.currentTimeMillis(),
    val isPaused: Boolean = false,
    val category: String = StopCategory.PIN.name
)
