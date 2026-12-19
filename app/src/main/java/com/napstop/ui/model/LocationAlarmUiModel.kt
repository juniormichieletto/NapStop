package com.napstop.ui.model

import com.napstop.SavedAlarm
import com.napstop.StopCategory
import com.napstop.util.CommuteFormatters
import org.osmdroid.util.GeoPoint

/**
 * Trigger type for a geofence location alarm.
 */
enum class GeofenceTrigger(val label: String) {
    ARRIVING("Arriving"),
    LEAVING("Leaving")
}

/**
 * UI representation of a location alarm for presentation in the UI layer.
 */
data class LocationAlarmUiModel(
    val id: Int = 0,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Int,
    val category: StopCategory = StopCategory.PIN,
    val trigger: GeofenceTrigger = GeofenceTrigger.ARRIVING,
    val isEnabled: Boolean = true,
    val isCurrentTarget: Boolean = false,
    val isAlarmActive: Boolean = false,
    val useImperialUnits: Boolean = false
) {
    val subtitle: String
        get() {
            val formattedRadius = CommuteFormatters.formatRadius(radiusMeters.toFloat(), useImperialUnits)
            return "$formattedRadius · ${trigger.label}"
        }

    val geoPoint: GeoPoint
        get() = GeoPoint(latitude, longitude)

    val isTriggerActive: Boolean
        get() = isCurrentTarget && isAlarmActive && isEnabled

    val isPaused: Boolean
        get() = !isEnabled
}

/**
 * Convert Room database [SavedAlarm] entity to UI presentation model.
 */
fun SavedAlarm.toUiModel(
    currentTarget: GeoPoint? = null,
    isAlarmActive: Boolean = false,
    pausedAlarmIds: Set<Int> = emptySet(),
    useImperialUnits: Boolean = false
): LocationAlarmUiModel {
    val isTarget = currentTarget?.let {
        Math.abs(it.latitude - this.latitude) < 0.0001 &&
            Math.abs(it.longitude - this.longitude) < 0.0001
    } ?: false

    val paused = this.isPaused || pausedAlarmIds.contains(this.id)

    return LocationAlarmUiModel(
        id = this.id,
        name = this.name,
        latitude = this.latitude,
        longitude = this.longitude,
        radiusMeters = this.radius.toInt(),
        category = StopCategory.fromName(this.category),
        trigger = GeofenceTrigger.ARRIVING,
        isEnabled = !paused,
        isCurrentTarget = isTarget,
        isAlarmActive = isTarget && isAlarmActive,
        useImperialUnits = useImperialUnits
    )
}
