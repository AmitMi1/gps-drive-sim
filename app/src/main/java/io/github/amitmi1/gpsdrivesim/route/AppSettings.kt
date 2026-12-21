package io.github.amitmi1.gpsdrivesim.route

import android.content.Context
import io.github.amitmi1.gpsdrivesim.core.OsrmRouter

/** Small persisted settings: the routing server and the last typed start and destination. */
class AppSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var osrmBaseUrl: String
        get() = prefs.getString(KEY_OSRM, null) ?: OsrmRouter.DEMO_SERVER
        set(value) = prefs.edit().putString(KEY_OSRM, value.trim()).apply()

    var lastStart: String
        get() = prefs.getString(KEY_START, "") ?: ""
        set(value) = prefs.edit().putString(KEY_START, value).apply()

    var lastDestination: String
        get() = prefs.getString(KEY_DEST, "") ?: ""
        set(value) = prefs.edit().putString(KEY_DEST, value).apply()

    private companion object {
        const val KEY_OSRM = "osrm_base_url"
        const val KEY_START = "last_start"
        const val KEY_DEST = "last_destination"
    }
}
