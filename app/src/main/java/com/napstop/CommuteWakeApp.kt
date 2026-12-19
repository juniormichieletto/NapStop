package com.napstop

import android.app.Application
import android.content.Context
import org.osmdroid.config.Configuration

class CommuteWakeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Initialize DatabaseProvider
        DatabaseProvider.init(this)
        // Initialize OSMDroid configuration without deprecated PreferenceManager
        val osmPrefs = getSharedPreferences("${packageName}_osmdroid", Context.MODE_PRIVATE)
        Configuration.getInstance().load(this, osmPrefs)
        // Important: set the user agent to avoid getting blocked by OpenStreetMap
        Configuration.getInstance().userAgentValue = packageName
    }
}
