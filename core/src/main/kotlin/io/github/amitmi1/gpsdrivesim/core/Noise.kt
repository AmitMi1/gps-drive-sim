package io.github.amitmi1.gpsdrivesim.core

import java.util.Random
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Small GPS position error that drifts slowly, like a real receiver's, rather than jumping
 * around at every fix. Each axis is a first-order Gauss-Markov process: its standard deviation
 * is [sigma] metres and it is correlated over about [tauSeconds].
 */
class GpsJitter(seed: Long = System.nanoTime(), private val tauSeconds: Double = 10.0) {
    private val random = Random(seed)
    private var east = 0.0
    private var north = 0.0
    private var started = false

    /** Advances by [dtSeconds] and returns the (east, north) error in metres. */
    fun step(dtSeconds: Double, sigma: Double): Pair<Double, Double> {
        if (sigma <= 0.0) {
            east = 0.0; north = 0.0; started = false
            return 0.0 to 0.0
        }
        if (!started) {
            // Start from the steady state instead of from zero.
            east = random.nextGaussian() * sigma
            north = random.nextGaussian() * sigma
            started = true
        } else {
            val a = exp(-dtSeconds / tauSeconds)
            val w = sigma * sqrt(1 - a * a)
            east = a * east + w * random.nextGaussian()
            north = a * north + w * random.nextGaussian()
        }
        return east to north
    }
}
