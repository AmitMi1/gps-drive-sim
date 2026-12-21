package io.github.amitmi1.gpsdrivesim.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.LocationManager
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import io.github.amitmi1.gpsdrivesim.MainActivity
import io.github.amitmi1.gpsdrivesim.R
import io.github.amitmi1.gpsdrivesim.core.SimFix
import io.github.amitmi1.gpsdrivesim.core.Simulator
import io.github.amitmi1.gpsdrivesim.route.RouteStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Foreground service that runs the drive and publishes one mock fix per tick, with the screen off
 * and while other apps are in front.
 *
 * Drives the route selected in [RouteStore] at a fixed target speed (speed controls come in step 4).
 */
class SimulationService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private lateinit var publisher: MockLocationPublisher
    private lateinit var fused: FusedMockPublisher
    private lateinit var notificationManager: NotificationManager

    override fun onCreate() {
        super.onCreate()
        publisher = MockLocationPublisher(getSystemService(LocationManager::class.java))
        fused = FusedMockPublisher(applicationContext)
        notificationManager = getSystemService(NotificationManager::class.java)
        RouteStore.init(applicationContext)
        createChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopSimulation()
            else -> startSimulation()
        }
        // Recovery after the process is killed comes in a later step.
        return START_NOT_STICKY
    }

    private fun startSimulation() {
        if (loop?.isActive == true) return

        // startForeground must run promptly after startForegroundService, before anything that can fail.
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, buildNotification(null),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            )
        } catch (e: SecurityException) {
            fail(SimError.MissingLocationPermission, e)
            return
        }

        val planned = RouteStore.selected.value
        if (planned == null) {
            fail(SimError.NoRoute, IllegalStateException("Choose a route before starting"))
            return
        }

        try {
            publisher.start()
        } catch (e: SecurityException) {
            fail(SimError.NotMockLocationApp, e)
            return
        } catch (e: RuntimeException) {
            fail(SimError.Unexpected, e)
            return
        }

        fused.start { status, detail ->
            SimRepository.update { it.copy(fusedStatus = status) }
            if (detail != null) Log.w(TAG, "Fused mock mode: $status: $detail")
        }

        acquireWakeLock()

        val simulator = Simulator(planned.route, DEFAULT_TARGET_SPEED_KMH)
        val hz = DEFAULT_UPDATE_HZ
        val accuracy = DEFAULT_ACCURACY_M
        SimRepository.update {
            SimState(
                phase = SimPhase.Running,
                targetSpeedKmh = simulator.targetSpeedKmh,
                routeLengthMeters = simulator.route.lengthMeters,
                routeName = planned.name,
                updateHz = hz,
                accuracyMeters = accuracy,
                fusedStatus = it.fusedStatus,
            )
        }

        loop = scope.launch {
            val periodMs = 1000L / hz
            var lastNanos = SystemClock.elapsedRealtimeNanos()
            var nextTickMs = SystemClock.elapsedRealtime()
            emit(simulator.currentFix(), accuracy)
            while (isActive) {
                // Schedule against an absolute timeline so ticks do not drift; the simulator
                // advances by the time that actually passed.
                nextTickMs += periodMs
                delay((nextTickMs - SystemClock.elapsedRealtime()).coerceAtLeast(0))
                val now = SystemClock.elapsedRealtimeNanos()
                val fix = simulator.advance((now - lastNanos) / 1e9)
                lastNanos = now
                if (!emit(fix, accuracy)) break
            }
        }
    }

    /** Publishes one fix. Returns false when publishing is no longer possible and the run was stopped. */
    private fun emit(fix: SimFix, accuracy: Float): Boolean {
        try {
            publisher.publish(fix, accuracy)
            fused.publish(fix, accuracy)
        } catch (e: SecurityException) {
            // The user picked another mock location app while we were running.
            fail(SimError.NotMockLocationApp, e)
            return false
        } catch (e: IllegalArgumentException) {
            fail(SimError.NotMockLocationApp, e)
            return false
        }
        SimRepository.update {
            it.copy(
                phase = if (fix.arrived) SimPhase.Arrived else SimPhase.Running,
                fix = fix,
                fixesPublished = it.fixesPublished + 1,
            )
        }
        notificationManager.notify(NOTIFICATION_ID, buildNotification(fix))
        return true
    }

    private fun stopSimulation() {
        teardown()
        SimRepository.update { it.copy(phase = SimPhase.Idle, fusedStatus = FusedStatus.Off) }
        stopSelf()
    }

    private fun fail(error: SimError, cause: Throwable) {
        Log.e(TAG, "Simulation failed: $error", cause)
        teardown()
        SimRepository.update {
            it.copy(phase = SimPhase.Error, error = error, errorDetail = cause.message, fusedStatus = FusedStatus.Off)
        }
        stopSelf()
    }

    private fun teardown() {
        loop?.cancel()
        loop = null
        publisher.stop()
        fused.stop()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() {
        teardown()
        if (SimRepository.state.value.phase == SimPhase.Running || SimRepository.state.value.phase == SimPhase.Arrived) {
            SimRepository.update { it.copy(phase = SimPhase.Idle, fusedStatus = FusedStatus.Off) }
        }
        scope.cancel()
        super.onDestroy()
    }

    /**
     * A foreground service alone does not keep the CPU awake with the screen off: without this,
     * Doze would stall the update loop. The timeout is a safety net if teardown never runs.
     */
    private fun acquireWakeLock() {
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "GpsDriveSim:drive").apply {
            setReferenceCounted(false)
            acquire(TimeUnit.HOURS.toMillis(12))
        }
    }

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW)
        notificationManager.createNotificationChannel(channel)
    }

    private fun buildNotification(fix: SimFix?): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, SimulationService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val text = fix?.let {
            String.format(
                Locale.US, "%.0f km/h · %.2f km done · %.2f km left",
                it.speedMps * 3.6, it.distanceDoneMeters / 1000, it.distanceLeftMeters / 1000,
            )
        } ?: "Starting…"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_drive)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(text)
            .setContentIntent(open)
            .addAction(0, getString(R.string.action_stop), stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val TAG = "SimulationService"
        private const val CHANNEL_ID = "drive"
        private const val NOTIFICATION_ID = 1
        const val ACTION_START = "io.github.amitmi1.gpsdrivesim.START"
        const val ACTION_STOP = "io.github.amitmi1.gpsdrivesim.STOP"
        const val DEFAULT_UPDATE_HZ = 1
        const val DEFAULT_ACCURACY_M = 5f
        const val DEFAULT_TARGET_SPEED_KMH = 50.0

        fun startIntent(context: Context) = Intent(context, SimulationService::class.java).setAction(ACTION_START)
        fun stopIntent(context: Context) = Intent(context, SimulationService::class.java).setAction(ACTION_STOP)
    }
}
