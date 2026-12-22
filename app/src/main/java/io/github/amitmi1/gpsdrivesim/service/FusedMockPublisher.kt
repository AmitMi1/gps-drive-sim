package io.github.amitmi1.gpsdrivesim.service

import android.annotation.SuppressLint
import android.content.Context
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.LocationServices
import io.github.amitmi1.gpsdrivesim.core.SimFix

/**
 * Also feeds Google Play's fused location provider, which most navigation apps read instead of
 * raw GPS. Uses FusedLocationProviderClient mock mode; locations stay flagged as mock.
 * Does nothing on devices without Google Play services.
 */
class FusedMockPublisher(private val context: Context) {

    private val client by lazy { LocationServices.getFusedLocationProviderClient(context) }

    @Volatile
    private var active = false

    @SuppressLint("MissingPermission")
    fun start(onStatus: (FusedStatus, String?) -> Unit) {
        val availability = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context)
        if (availability != ConnectionResult.SUCCESS) {
            onStatus(FusedStatus.Unavailable, null)
            return
        }
        onStatus(FusedStatus.Starting, null)
        client.setMockMode(true)
            .addOnSuccessListener {
                active = true
                onStatus(FusedStatus.Active, null)
            }
            .addOnFailureListener { e -> onStatus(FusedStatus.Failed, e.message) }
    }

    @SuppressLint("MissingPermission")
    fun publish(fix: SimFix, accuracyMeters: Float) {
        if (active) client.setMockLocation(fix.toLocation(FUSED_PROVIDER, accuracyMeters))
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        if (active) {
            active = false
            client.setMockMode(false)
        }
    }

    /**
     * Turns fused mock mode off even if this process did not turn it on: a killed earlier run
     * may have left it on. Failures (not the mock location app, no Play services) are ignored.
     */
    @SuppressLint("MissingPermission")
    fun clearLeftovers() {
        if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) != ConnectionResult.SUCCESS) return
        try {
            client.setMockMode(false).addOnFailureListener { }
        } catch (e: SecurityException) {
            // Not allowed to mock: then nothing of ours is left on.
        }
    }

    private companion object {
        const val FUSED_PROVIDER = "fused"
    }
}
