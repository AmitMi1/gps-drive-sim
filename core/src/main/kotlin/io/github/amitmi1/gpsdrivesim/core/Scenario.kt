package io.github.amitmi1.gpsdrivesim.core

/** Test scenarios that can be triggered during a drive. Durations are in simulated seconds. */
sealed interface Scenario {
    /** No fixes at all for [seconds]; the car keeps driving meanwhile. */
    data class SignalGap(val seconds: Double) : Scenario
    /** Reported accuracy is [accuracyMeters] for [seconds], with a matching position error. */
    data class AccuracyDegradation(val seconds: Double, val accuracyMeters: Float) : Scenario
    /** One single fix [meters] to the right of the road, with normal reported accuracy. */
    data class PositionJump(val meters: Double) : Scenario
    /** The car brakes normally to a stop, stands for [seconds], then drives on. */
    data class Standstill(val seconds: Double) : Scenario

    companion object {
        /**
         * Largest distance a scenario takes, for accuracy or a jump. Far beyond any real GPS error;
         * much more and positions leave the valid range, and Android drops them.
         */
        const val MAX_METERS = 5_000.0
        /** Longest a scenario lasts. */
        const val MAX_SECONDS = 3_600.0
    }
}

/**
 * What a running scenario shows in the UI. [remainingSeconds] is null while not yet counting;
 * [totalSeconds] is its full duration, when it has one.
 */
data class ScenarioStatus(val label: String, val remainingSeconds: Double?, val totalSeconds: Double? = null)

/** The fix to publish, after noise and scenarios, or [publish] = false for none at all. */
data class ShapedFix(
    val publish: Boolean,
    val lat: Double,
    val lon: Double,
    val accuracyMeters: Float,
)

/**
 * Applies GPS noise and the active [Scenario] to the simulator's exact fixes.
 * Call [speedCapMps] before advancing the simulator, then [shape] with the new fix.
 */
class ScenarioEngine(private val jitter: GpsJitter = GpsJitter()) {
    private var active: Scenario? = null
    private var elapsed = 0.0
    /** Standstill: counting has started (the car has stopped). */
    private var holding = false

    fun trigger(scenario: Scenario) {
        active = scenario
        elapsed = 0.0
        holding = false
    }

    fun cancel() {
        active = null
    }

    val status: ScenarioStatus?
        get() = when (val s = active) {
            null -> null
            is Scenario.SignalGap -> ScenarioStatus("Signal gap", s.seconds - elapsed, s.seconds)
            is Scenario.AccuracyDegradation -> ScenarioStatus("Poor accuracy (${s.accuracyMeters.toInt()} m)", s.seconds - elapsed, s.seconds)
            is Scenario.PositionJump -> ScenarioStatus("Position jump", null)
            is Scenario.Standstill -> ScenarioStatus(if (holding) "Standstill" else "Braking to standstill", if (holding) s.seconds - elapsed else null, s.seconds)
        }

    /** Speed cap for the simulator's next step: zero during a standstill. */
    fun speedCapMps(): Double = if (active is Scenario.Standstill) 0.0 else Double.POSITIVE_INFINITY

    /**
     * Shapes [fix], which the simulator produced after [simDtSeconds] of simulated time.
     * [noiseMeters] is the everyday GPS error (0 = off).
     */
    fun shape(fix: SimFix, simDtSeconds: Double, accuracyMeters: Float, noiseMeters: Double): ShapedFix {
        var accuracy = accuracyMeters
        var sigma = noiseMeters
        var publish = true
        var jumpMeters = 0.0

        when (val s = active) {
            null -> Unit
            is Scenario.SignalGap -> {
                elapsed += simDtSeconds
                if (elapsed < s.seconds) publish = false else active = null
            }
            is Scenario.AccuracyDegradation -> {
                elapsed += simDtSeconds
                if (elapsed <= s.seconds) {
                    // Within limits even if given more: an infinite or huge value would publish
                    // positions that are not valid.
                    val m = s.accuracyMeters.toDouble().takeIf { it.isFinite() }?.coerceIn(0.0, Scenario.MAX_METERS) ?: Scenario.MAX_METERS
                    accuracy = m.toFloat()
                    // Roughly half the reported 68% radius per axis.
                    sigma = maxOf(sigma, m / 2.0)
                } else {
                    active = null
                }
            }
            is Scenario.PositionJump -> {
                jumpMeters = s.meters.takeIf { it.isFinite() }?.coerceIn(-Scenario.MAX_METERS, Scenario.MAX_METERS) ?: 0.0
                active = null
            }
            is Scenario.Standstill -> {
                // Count from the first fix at standstill: the step that brought the car to a stop
                // was still partly moving, so it does not count toward the standing time.
                if (holding) {
                    elapsed += simDtSeconds
                    if (elapsed >= s.seconds) active = null
                } else if (fix.speedMps < 0.05) {
                    holding = true
                }
                if (fix.arrived) active = null
            }
        }

        val (east, north) = jitter.step(simDtSeconds, sigma)
        var point = Geo.offset(GeoPoint(fix.lat, fix.lon), east, north)
        if (jumpMeters != 0.0) point = Geo.destination(point, fix.bearingDeg + 90.0, jumpMeters)
        return ShapedFix(publish, point.lat, point.lon, accuracy)
    }
}
