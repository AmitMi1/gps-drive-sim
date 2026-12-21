package io.github.amitmi1.gpsdrivesim.route

import android.content.Context
import io.github.amitmi1.gpsdrivesim.core.NominatimGeocoder
import io.github.amitmi1.gpsdrivesim.core.OsrmRouter
import io.github.amitmi1.gpsdrivesim.service.DriveSettings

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

    var searchBaseUrl: String
        get() = prefs.getString(KEY_SEARCH, null) ?: NominatimGeocoder.PUBLIC_SERVER
        set(value) = prefs.edit().putString(KEY_SEARCH, value.trim()).apply()

    fun loadDriveSettings() = DriveSettings(
        targetSpeedKmh = prefs.getFloat(KEY_SPEED, 50f).toDouble(),
        updateHz = prefs.getInt(KEY_HZ, 1),
        accuracyMeters = prefs.getFloat(KEY_ACCURACY, 5f),
        slowInCurves = prefs.getBoolean(KEY_CURVES, true),
    )

    fun saveDriveSettings(s: DriveSettings) {
        prefs.edit()
            .putFloat(KEY_SPEED, s.targetSpeedKmh.toFloat())
            .putInt(KEY_HZ, s.updateHz)
            .putFloat(KEY_ACCURACY, s.accuracyMeters)
            .putBoolean(KEY_CURVES, s.slowInCurves)
            .apply()
    }

    private companion object {
        const val KEY_SEARCH = "search_base_url"
        const val KEY_SPEED = "target_speed_kmh"
        const val KEY_HZ = "update_hz"
        const val KEY_ACCURACY = "accuracy_m"
        const val KEY_CURVES = "slow_in_curves"
        const val KEY_OSRM = "osrm_base_url"
        const val KEY_START = "last_start"
        const val KEY_DEST = "last_destination"
    }
}
