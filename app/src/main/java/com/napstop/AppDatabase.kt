package com.napstop

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [SavedAlarm::class, RecentSearch::class],
    version = 3,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun savedAlarmDao(): SavedAlarmDao
    abstract fun recentSearchDao(): RecentSearchDao
}
