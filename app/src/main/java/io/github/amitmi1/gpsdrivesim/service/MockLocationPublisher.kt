package io.github.amitmi1.gpsdrivesim.service

import android.annotation.SuppressLint
import android.location.Criteria
import android.location.LocationManager
import android.location.provider.ProviderProperties
import android.os.Build
import io.github.amitmi1.gpsdrivesim.core.SimFix

/**
 * Feeds simulated fixes into the platform GPS and network providers through the documented
 * test provider API. Every location delivered this way is flagged as mock by the system.
 */
class MockLocationPublisher(private val locationManager: LocationManager) {

    val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)

    /**
     * Registers and enables the test providers.
     * @throws SecurityException if this app is not the selected mock location app.
     */
    fun start() {
        for (provider in providers) {
            // A crash in an earlier run can leave a provider behind; start from a clean state.
            removeQuietly(provider)
            addProvider(provider)
            locationManager.setTestProviderEnabled(provider, true)
        }
    }

    /**
     * Publishes [fix] on every provider.
     * @throws SecurityException if the app was deselected as mock location app while running.
     * @throws IllegalArgumentException if the system removed the test providers meanwhile.
     */
    fun publish(fix: SimFix, accuracyMeters: Float) {
        for (provider in providers) {
            locationManager.setTestProviderLocation(provider, fix.toLocation(provider, accuracyMeters))
        }
    }

    fun stop() {
        providers.forEach(::removeQuietly)
    }

    /**
     * Removes test providers left behind by a run that did not end cleanly: when the process is
     * killed, teardown never runs and the phone keeps reporting the last simulated location.
     * Safe to call when there are none, or when this app is not the mock location app.
     */
    fun clearLeftovers() = stop()

    private fun removeQuietly(provider: String) {
        try {
            locationManager.removeTestProvider(provider)
        } catch (e: IllegalArgumentException) {
            // Not registered: nothing to remove.
        } catch (e: SecurityException) {
            // No longer the mock location app: the system already removed our providers.
        }
    }

    @SuppressLint("WrongConstant")
    private fun addProvider(provider: String) {
        val isGps = provider == LocationManager.GPS_PROVIDER
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val properties = ProviderProperties.Builder()
                .setHasNetworkRequirement(!isGps)
                .setHasSatelliteRequirement(isGps)
                .setHasAltitudeSupport(true)
                .setHasSpeedSupport(true)
                .setHasBearingSupport(true)
                .setPowerUsage(if (isGps) ProviderProperties.POWER_USAGE_HIGH else ProviderProperties.POWER_USAGE_LOW)
                .setAccuracy(if (isGps) ProviderProperties.ACCURACY_FINE else ProviderProperties.ACCURACY_COARSE)
                .build()
            locationManager.addTestProvider(provider, properties)
        } else {
            @Suppress("DEPRECATION")
            locationManager.addTestProvider(
                provider,
                /* requiresNetwork = */ !isGps,
                /* requiresSatellite = */ isGps,
                /* requiresCell = */ false,
                /* hasMonetaryCost = */ false,
                /* supportsAltitude = */ true,
                /* supportsSpeed = */ true,
                /* supportsBearing = */ true,
                if (isGps) Criteria.POWER_HIGH else Criteria.POWER_LOW,
                if (isGps) Criteria.ACCURACY_FINE else Criteria.ACCURACY_COARSE,
            )
        }
    }
}
