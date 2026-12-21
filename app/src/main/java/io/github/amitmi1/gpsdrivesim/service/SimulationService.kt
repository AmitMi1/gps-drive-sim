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
import io.github.amitmi1.gpsdrivesim.core.ScenarioEngine
import io.github.amitmi1.gpsdrivesim.core.ScenarioStatus
import io.github.amitmi1.gpsdrivesim.core.ShapedFix
import io.github.amitmi1.gpsdrivesim.core.SimFix
import io.github.amitmi1.gpsdrivesim.core.SpeedZone
import io.github.amitmi1.gpsdrivesim.core.ZoneStatus
import io.github.amitmi1.gpsdrivesim.core.ZoneTracker
import io.github.amitmi1.gpsdrivesim.core.Simulator
import io.github.amitmi1.gpsdrivesim.route.AppSettings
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
 * Drives the route selected in [RouteStore], following the live [SimControls] (speed, pause,
 * restart, update rate, accuracy, curve slowing, time multiplier), applying GPS noise, test
 * scenarios, and tracking the average-speed zone.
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
        SimControls.init(AppSettings(applicationContext))
        createChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopSimulation()
            ACTION_PAUSE -> SimControls.setPaused(true)
            ACTION_RESUME -> SimControls.setPaused(false)
            else -> startSimulation()
        }
        if (intent?.action == ACTION_PAUSE || intent?.action == ACTION_RESUME) {
            // A pause/resume tap on a stale notification after the drive ended: nothing to control.
            if (loop?.isActive != true) stopSelf()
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

        val initial = SimControls.settings.value
        SimControls.resetPlayback()
        var simulator = Simulator(planned.route, initial.targetSpeedKmh, slowInCurves = initial.slowInCurves)
        var restartSeen = SimControls.restartRequests.value
        // Requests made before this drive started do not apply to it.
        var scenarioSeen = SimControls.scenarioRequests.value.id
        val engine = ScenarioEngine()
        var zone: SpeedZone? = SimControls.zone.value
        var zoneTracker = zone?.let { ZoneTracker(it) }
        SimRepository.update {
            SimState(
                phase = SimPhase.Running,
                targetSpeedKmh = initial.targetSpeedKmh,
                routeLengthMeters = simulator.route.lengthMeters,
                routeName = planned.name,
                updateHz = initial.updateHz,
                accuracyMeters = initial.accuracyMeters,
                fusedStatus = it.fusedStatus,
                timeMultiplier = initial.timeMultiplier,
            )
        }

        loop = scope.launch {
            var lastNanos = SystemClock.elapsedRealtimeNanos()
            var nextTickMs = SystemClock.elapsedRealtime()
            var wasPaused = false
            var tick = 0L
            var eta: Double? = null
            var lastNotificationMs = 0L
            val first = simulator.currentFix()
            if (!emit(first, engine.shape(first, 0.0, initial.accuracyMeters, initial.noiseMeters.toDouble()), initial,
                    paused = false, eta = null, curveLimitKmh = null, scenario = null, zone = zoneTracker?.update(0.0, 0.0))) return@launch
            while (isActive) {
                val settings = SimControls.settings.value
                // Schedule against an absolute timeline so ticks do not drift; the simulator
                // advances by the time that actually passed.
                nextTickMs += 1000L / settings.updateHz
                val wait = nextTickMs - SystemClock.elapsedRealtime()
                if (wait > 0) delay(wait) else nextTickMs = SystemClock.elapsedRealtime()
                val now = SystemClock.elapsedRealtimeNanos()
                val realDt = (now - lastNanos) / 1e9
                lastNanos = now

                if (SimControls.restartRequests.value != restartSeen) {
                    restartSeen = SimControls.restartRequests.value
                    simulator = Simulator(planned.route, settings.targetSpeedKmh, slowInCurves = settings.slowInCurves)
                    SimControls.setPaused(false)
                    wasPaused = false
                    tick = 0
                    engine.cancel()
                    zoneTracker = zone?.let { ZoneTracker(it) }
                }
                SimControls.scenarioRequests.value.let { req ->
                    if (req.id != scenarioSeen) {
                        scenarioSeen = req.id
                        if (req.scenario == null) engine.cancel() else engine.trigger(req.scenario)
                    }
                }
                if (SimControls.zone.value != zone) {
                    // A zone set mid-drive counts only if the car has not reached its start yet.
                    zone = SimControls.zone.value
                    zoneTracker = zone?.let { ZoneTracker(it, simulator.distanceMeters) }
                }
                simulator.targetSpeedKmh = settings.targetSpeedKmh
                simulator.slowInCurves = settings.slowInCurves

                val paused = SimControls.paused.value
                if (paused && !wasPaused) simulator.stopInstantly()
                wasPaused = paused
                simulator.speedCapMps = engine.speedCapMps()
                val simDt = if (paused) 0.0 else realDt * settings.timeMultiplier
                val fix = if (paused) simulator.currentFix() else simulator.advance(simDt)
                val shaped = engine.shape(fix, simDt, settings.accuracyMeters, settings.noiseMeters.toDouble())
                val zoneStatus = zoneTracker?.update(fix.distanceDoneMeters, fix.elapsedSeconds)

                // The look-ahead estimate simulates the rest of the route, so refresh it every ~5 s only.
                if (tick % (5L * settings.updateHz) == 0L) {
                    eta = simulator.estimateRemainingSeconds()?.div(settings.timeMultiplier)
                }
                tick++
                val curve = simulator.curveLimitMps().takeIf { it.isFinite() && it < settings.targetSpeedKmh / 3.6 }
                if (!emit(fix, shaped, settings, paused, if (fix.arrived) 0.0 else eta, curve?.times(3.6), engine.status, zoneStatus)) break

                val nowMs = SystemClock.elapsedRealtime()
                if (nowMs - lastNotificationMs >= 1000) {
                    lastNotificationMs = nowMs
                    notificationManager.notify(NOTIFICATION_ID, buildNotification(fix, paused, engine.status))
                }
            }
        }
    }

    /**
     * Publishes [shaped] (the exact [fix] after noise and scenarios), unless a signal gap holds it
     * back. Returns false when publishing is no longer possible and the run was stopped.
     */
    private fun emit(
        fix: SimFix,
        shaped: ShapedFix,
        settings: DriveSettings,
        paused: Boolean,
        eta: Double?,
        curveLimitKmh: Double?,
        scenario: ScenarioStatus?,
        zone: ZoneStatus?,
    ): Boolean {
        val accuracy = shaped.accuracyMeters
        try {
            if (shaped.publish) {
                val out = fix.copy(lat = shaped.lat, lon = shaped.lon)
                publisher.publish(out, accuracy)
                fused.publish(out, accuracy)
            }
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
                fixesPublished = it.fixesPublished + if (shaped.publish) 1 else 0,
                lastFixPublished = shaped.publish,
                scenario = scenario,
                zone = zone,
                noiseMeters = settings.noiseMeters,
                targetSpeedKmh = settings.targetSpeedKmh,
                updateHz = settings.updateHz,
                accuracyMeters = accuracy,
                timeMultiplier = settings.timeMultiplier,
                paused = paused,
                etaSeconds = eta,
                curveLimitKmh = curveLimitKmh,
            )
        }
        return true
    }

    private fun stopSimulation() {
        teardown()
        SimControls.resetPlayback()
        SimRepository.update { it.copy(phase = SimPhase.Idle, fusedStatus = FusedStatus.Off) }
        stopSelf()
    }

    private fun fail(error: SimError, cause: Throwable) {
        Log.e(TAG, "Simulation failed: $error", cause)
        teardown()
        SimControls.resetPlayback()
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

    private fun buildNotification(fix: SimFix?, paused: Boolean = false, scenario: ScenarioStatus? = null): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, SimulationService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val pauseOrResume = PendingIntent.getService(
            this, 2,
            Intent(this, SimulationService::class.java).setAction(if (paused) ACTION_RESUME else ACTION_PAUSE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = fix?.let {
            (if (paused) "Paused · " else "") + (scenario?.let { s -> s.label + " · " } ?: "") + String.format(
                Locale.US, "%.0f km/h · %.2f km done · %.2f km left",
                it.speedMps * 3.6, it.distanceDoneMeters / 1000, it.distanceLeftMeters / 1000,
            )
        } ?: "Starting…"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_drive)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(text)
            .setContentIntent(open)
            .addAction(0, getString(if (paused) R.string.action_resume else R.string.action_pause), pauseOrResume)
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
        const val ACTION_PAUSE = "io.github.amitmi1.gpsdrivesim.PAUSE"
        const val ACTION_RESUME = "io.github.amitmi1.gpsdrivesim.RESUME"

        fun startIntent(context: Context) = Intent(context, SimulationService::class.java).setAction(ACTION_START)
        fun stopIntent(context: Context) = Intent(context, SimulationService::class.java).setAction(ACTION_STOP)
    }
}
