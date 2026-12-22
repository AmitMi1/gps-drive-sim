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
import io.github.amitmi1.gpsdrivesim.core.Scenario
import io.github.amitmi1.gpsdrivesim.core.ScenarioEngine
import io.github.amitmi1.gpsdrivesim.core.ScenarioStatus
import io.github.amitmi1.gpsdrivesim.core.ShapedFix
import io.github.amitmi1.gpsdrivesim.core.SimFix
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
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Foreground service that runs the drive and publishes one mock fix per tick, with the screen off
 * and while other apps are in front.
 *
 * Drives the route selected in [RouteStore], following the live [SimControls] (speed, pause,
 * restart, update rate, accuracy, curve slowing, time multiplier), applying GPS noise and test
 * scenarios. With [ACTION_HOLD] it instead holds the phone still at [SimControls.holdPoint]
 * (a teleport), with the same output settings, noise and scenarios.
 */
class SimulationService : Service() {

    // The update loops run on the main thread, like onStartCommand: a Stop then never lands in the
    // middle of a tick, which would remove the providers while the tick publishes to them (a false
    // error), and no tick runs after Stop (no state or notification brought back). Only the costly
    // ETA look-ahead runs elsewhere, while its loop waits.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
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
            ACTION_HOLD -> startHold()
            else -> startSimulation()
        }
        if (intent?.action == ACTION_PAUSE || intent?.action == ACTION_RESUME) {
            // A pause/resume tap on a stale notification after the drive ended: nothing to control.
            if (loop?.isActive != true) stopSelf()
        }
        // Recovery after the process is killed comes in a later step.
        return START_NOT_STICKY
    }

    /** Goes to the foreground and opens the mock providers. Returns false when that failed. */
    private fun beginPublishing(holding: Boolean, checkBeforeOpening: () -> Boolean = { true }): Boolean {
        // startForeground must run promptly after startForegroundService, before anything that can fail.
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, buildNotification(null, holding = holding),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            )
        } catch (e: SecurityException) {
            fail(SimError.MissingLocationPermission, e)
            return false
        }
        if (!checkBeforeOpening()) return false

        try {
            publisher.start()
        } catch (e: SecurityException) {
            fail(SimError.NotMockLocationApp, e)
            return false
        } catch (e: RuntimeException) {
            fail(SimError.Unexpected, e)
            return false
        }

        fused.start { status, detail ->
            SimRepository.update { it.copy(fusedStatus = status) }
            if (detail != null) Log.w(TAG, "Fused mock mode: $status: $detail")
        }

        acquireWakeLock()
        return true
    }

    private fun startSimulation() {
        if (loop?.isActive == true) return

        val planned = RouteStore.selected.value
        val ok = beginPublishing(holding = false) {
            if (planned == null) fail(SimError.NoRoute, IllegalStateException("Choose a route before starting"))
            planned != null
        }
        if (!ok || planned == null) return

        val initial = SimControls.settings.value
        SimControls.resetPlayback()
        var simulator = Simulator(planned.route, initial.targetSpeedKmh, initial.acceleration.limits, slowInCurves = initial.slowInCurves)
        var restartSeen = SimControls.restartRequests.value
        // Requests made before this drive started do not apply to it.
        var scenarioSeen = SimControls.scenarioRequests.value.id
        val engine = ScenarioEngine()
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
                    paused = false, eta = null, curveLimitKmh = null, scenario = null)) return@launch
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
                    simulator = Simulator(planned.route, settings.targetSpeedKmh, settings.acceleration.limits, slowInCurves = settings.slowInCurves)
                    SimControls.setPaused(false)
                    wasPaused = false
                    tick = 0
                    engine.cancel()
                }
                SimControls.scenarioRequests.value.let { req ->
                    if (req.id != scenarioSeen) {
                        scenarioSeen = req.id
                        if (req.scenario == null) engine.cancel() else engine.trigger(req.scenario)
                    }
                }
                simulator.targetSpeedKmh = settings.targetSpeedKmh
                simulator.slowInCurves = settings.slowInCurves
                if (simulator.limits != settings.acceleration.limits) simulator.limits = settings.acceleration.limits

                val paused = SimControls.paused.value
                if (paused && !wasPaused) simulator.stopInstantly()
                wasPaused = paused
                simulator.speedCapMps = engine.speedCapMps()
                val simDt = if (paused) 0.0 else realDt * settings.timeMultiplier
                val fix = if (paused) simulator.currentFix() else simulator.advance(simDt)
                // Paused, the car stands still but time goes on for the receiver: a signal gap or an
                // accuracy drop runs its course and fixes keep coming, as the README says.
                val scenarioDt = if (paused) realDt else simDt
                val shaped = engine.shape(fix, scenarioDt, settings.accuracyMeters, settings.noiseMeters.toDouble())

                // The look-ahead estimate simulates the rest of the route, so refresh it every ~5 s only.
                if (tick % (5L * settings.updateHz) == 0L) {
                    val sim = simulator
                    eta = withContext(Dispatchers.Default) { sim.estimateRemainingSeconds() }?.div(settings.timeMultiplier)
                }
                tick++
                val curve = simulator.curveLimitMps().takeIf { it.isFinite() && it < settings.targetSpeedKmh / 3.6 }
                if (!emit(fix, shaped, settings, paused, if (fix.arrived) 0.0 else eta, curve?.times(3.6), engine.status)) break

                val nowMs = SystemClock.elapsedRealtime()
                if (nowMs - lastNotificationMs >= 1000) {
                    lastNotificationMs = nowMs
                    renewWakeLock(nowMs)
                    notificationManager.notify(NOTIFICATION_ID, buildNotification(fix, paused, engine.status, settings))
                }
            }
        }
    }

    /**
     * Teleport: publishes [SimControls.holdPoint] at the update rate, standing still (speed 0, no
     * bearing), with the current accuracy, noise and scenarios. A new hold point moves there at once.
     */
    private fun startHold() {
        if (loop?.isActive == true) {
            // Already holding: the loop picks up the new point by itself. A running drive is left alone.
            return
        }
        val first = SimControls.holdPoint.value
        val ok = beginPublishing(holding = true) {
            if (first == null) fail(SimError.NoRoute, IllegalStateException("Choose a point to teleport to"))
            first != null
        }
        if (!ok) return

        val initial = SimControls.settings.value
        SimControls.resetPlayback()
        var scenarioSeen = SimControls.scenarioRequests.value.id
        val engine = ScenarioEngine()
        SimRepository.update {
            SimState(
                phase = SimPhase.Holding,
                updateHz = initial.updateHz,
                accuracyMeters = initial.accuracyMeters,
                fusedStatus = it.fusedStatus,
            )
        }

        loop = scope.launch {
            var lastNanos = SystemClock.elapsedRealtimeNanos()
            var nextTickMs = SystemClock.elapsedRealtime()
            var elapsed = 0.0
            var lastNotificationMs = 0L
            var dt = 0.0
            while (isActive) {
                val settings = SimControls.settings.value
                val point = SimControls.holdPoint.value ?: break
                SimControls.scenarioRequests.value.let { req ->
                    if (req.id != scenarioSeen) {
                        scenarioSeen = req.id
                        when (val s = req.scenario) {
                            null -> engine.cancel()
                            // Nothing is moving, so there is nothing to stop.
                            is Scenario.Standstill -> Unit
                            else -> engine.trigger(s)
                        }
                    }
                }
                val fix = SimFix(
                    lat = point.lat, lon = point.lon, altitude = point.altitude ?: 30.0,
                    speedMps = 0.0, bearingDeg = 0.0,
                    distanceDoneMeters = 0.0, distanceLeftMeters = 0.0,
                    elapsedSeconds = elapsed, arrived = false,
                )
                val shaped = engine.shape(fix, dt, settings.accuracyMeters, settings.noiseMeters.toDouble())
                if (!emit(fix, shaped, settings, paused = false, eta = null, curveLimitKmh = null,
                        scenario = engine.status, phase = SimPhase.Holding)) break

                val nowMs = SystemClock.elapsedRealtime()
                if (nowMs - lastNotificationMs >= 1000) {
                    lastNotificationMs = nowMs
                    renewWakeLock(nowMs)
                    notificationManager.notify(NOTIFICATION_ID, buildNotification(fix, false, engine.status, settings, holding = true))
                }

                nextTickMs += 1000L / settings.updateHz
                val wait = nextTickMs - SystemClock.elapsedRealtime()
                if (wait > 0) delay(wait) else nextTickMs = SystemClock.elapsedRealtime()
                val now = SystemClock.elapsedRealtimeNanos()
                dt = (now - lastNanos) / 1e9
                lastNanos = now
                elapsed += dt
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
        phase: SimPhase = if (fix.arrived) SimPhase.Arrived else SimPhase.Running,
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
                phase = phase,
                fix = fix,
                fixesPublished = it.fixesPublished + if (shaped.publish) 1 else 0,
                lastFixPublished = shaped.publish,
                scenario = scenario,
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
        if (SimRepository.state.value.phase in setOf(SimPhase.Running, SimPhase.Arrived, SimPhase.Holding)) {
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
            acquire(WAKE_LOCK_TIMEOUT_MS)
        }
        wakeLockRenewedMs = SystemClock.elapsedRealtime()
    }

    private var wakeLockRenewedMs = 0L

    /**
     * Called from the publishing loops. Each renewal starts the timeout again, so a drive or teleport
     * of any length stays awake, while a loop that dies without teardown lets go within the timeout.
     */
    private fun renewWakeLock(nowMs: Long) {
        if (nowMs - wakeLockRenewedMs < WAKE_LOCK_RENEW_MS) return
        wakeLockRenewedMs = nowMs
        wakeLock?.takeIf { it.isHeld }?.acquire(WAKE_LOCK_TIMEOUT_MS)
    }

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW)
        notificationManager.createNotificationChannel(channel)
    }

    private fun buildNotification(
        fix: SimFix?,
        paused: Boolean = false,
        scenario: ScenarioStatus? = null,
        settings: DriveSettings = SimControls.settings.value,
        holding: Boolean = false,
    ): Notification {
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
        val content = NotificationText.of(fix, paused, scenario, settings, holding)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_drive)
            .setContentTitle(content.title)
            .setContentText(content.text)
            .setSubText(getString(R.string.notification_subtext))
            .setContentIntent(open)
            .apply {
                // After arrival there is nothing to pause.
                if (fix?.arrived != true && !holding) {
                    addAction(0, getString(if (paused) R.string.action_resume else R.string.action_pause), pauseOrResume)
                }
            }
            .addAction(0, getString(R.string.action_stop), stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private val WAKE_LOCK_TIMEOUT_MS = TimeUnit.MINUTES.toMillis(30)
        private val WAKE_LOCK_RENEW_MS = TimeUnit.MINUTES.toMillis(5)
        private const val TAG = "SimulationService"
        private const val CHANNEL_ID = "drive"
        private const val NOTIFICATION_ID = 1
        const val ACTION_START = "io.github.amitmi1.gpsdrivesim.START"
        const val ACTION_STOP = "io.github.amitmi1.gpsdrivesim.STOP"
        const val ACTION_PAUSE = "io.github.amitmi1.gpsdrivesim.PAUSE"
        const val ACTION_RESUME = "io.github.amitmi1.gpsdrivesim.RESUME"
        const val ACTION_HOLD = "io.github.amitmi1.gpsdrivesim.HOLD"

        fun startIntent(context: Context) = Intent(context, SimulationService::class.java).setAction(ACTION_START)
        /** Teleport to [SimControls.holdPoint]; set it with [SimControls.teleportTo] first. */
        fun holdIntent(context: Context) = Intent(context, SimulationService::class.java).setAction(ACTION_HOLD)
        fun stopIntent(context: Context) = Intent(context, SimulationService::class.java).setAction(ACTION_STOP)
    }
}
