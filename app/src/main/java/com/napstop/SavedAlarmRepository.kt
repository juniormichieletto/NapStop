package com.napstop

import kotlinx.coroutines.flow.Flow

class SavedAlarmRepository(
    private val dao: SavedAlarmDao,
    private val recentSearchDao: RecentSearchDao? = null
) {
    val allAlarms: Flow<List<SavedAlarm>> = dao.getAllAlarms()

    val recentSearches: Flow<List<RecentSearch>>? = recentSearchDao?.getRecentSearches()

    suspend fun insertAlarm(alarm: SavedAlarm) {
        dao.insertAlarm(alarm)
    }

    suspend fun setPausedState(id: Int, isPaused: Boolean) {
        dao.updatePausedState(id, isPaused)
    }

    suspend fun deleteAlarm(alarm: SavedAlarm) {
        dao.deleteAlarm(alarm)
    }

    suspend fun deleteAlarmById(id: Int) {
        dao.deleteAlarmById(id)
    }

    suspend fun saveRecentSearch(
        title: String,
        subtitle: String = "",
        latitude: Double? = null,
        longitude: Double? = null
    ) {
        val clean = title.trim()
        if (clean.isBlank()) return
        recentSearchDao?.upsertSearch(
            RecentSearch(
                queryKey = clean.lowercase(),
                title = clean,
                subtitle = subtitle.trim(),
                latitude = latitude,
                longitude = longitude,
                timestamp = System.currentTimeMillis()
            )
        )
    }

    suspend fun clearRecentSearches() {
        recentSearchDao?.clearAll()
    }
}
