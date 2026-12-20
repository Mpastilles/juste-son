// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Clock drift between playback (Bluetooth speaker clock) and capture (phone
 * clock), risk R4.
 *
 * Method: the sweeps of a point are played at a known spacing (in playback samples). In the
 * recording, the spacing between the impulse responses of the sweeps equals this spacing × (1 + ε).
 * The delay between two responses is measured to a fraction of a sample by the slope of the
 * phase of their cross-spectrum (both responses have the same shape, only their position differs).
 * With 7.5 s of spacing, 0.05 sample of precision gives 0.15 ppm.
 *
 * Effect of a drift ε on an exponential sweep: the recording is the sweep stretched by a factor
 * 1 + ε. Each frequency then arrives early or late by about ε × (time at which the sweep
 * plays it): the impulse response spreads into a small "chirp" (1.2 ms from 20 Hz to 20 kHz for
 * 200 ppm over 6 s). The magnitude is barely affected, but the peak moves away from the treble, which the
 * extraction window (5 ms fade before the peak) attenuates. Compensation: deconvolve by the sweep
 * stretched by the same factor, which amounts to resampling the recording, without its cost.
 */
object ClockDrift {

    /**
     * Delay of [b] relative to [a] (in samples, fraction included), measured on excerpts
     * of [length] samples starting [pre] samples before their peaks [peakA] and [peakB].
     * Result: (peakB − peakA) + fractional correction.
     */
    fun delaySamples(
        a: DoubleArray, peakA: Int,
        b: DoubleArray, peakB: Int,
        sampleRate: Int,
        length: Int = 2048,
        pre: Int = 256,
        loHz: Double = 200.0,
        hiHz: Double = 8_000.0,
    ): Double {
        val n = length
        require(n and (n - 1) == 0)
        val ar = DoubleArray(n); val ai = DoubleArray(n)
        val br = DoubleArray(n); val bi = DoubleArray(n)
        for (i in 0 until n) {
            // Same Hann window for both excerpts.
            val w = 0.5 * (1.0 - cos(2.0 * PI * (i + 0.5) / n))
            ar[i] = w * at(a, peakA - pre + i)
            br[i] = w * at(b, peakB - pre + i)
        }
        Fft.transform(ar, ai)
        Fft.transform(br, bi)
        // Possible whole-sample step (two neighbouring peaks of the same height): first searched
        // on the cross-correlation, then refined by the phase.
        val integer = integerLag(ar, ai, br, bi)
        var num = 0.0
        var den = 0.0
        for (k in 1 until n / 2) {
            val f = k.toDouble() * sampleRate / n
            if (f < loHz || f > hiHz) continue
            // C = A · conj(B); if b(t) = a(t − τ), arg C = ω τ.
            val cr = ar[k] * br[k] + ai[k] * bi[k]
            val ci = ai[k] * br[k] - ar[k] * bi[k]
            val omega = 2.0 * PI * k / n
            // Remove the whole part before reading the phase (no wrapping).
            val rot = omega * integer
            val rr = cr * cos(rot) + ci * kotlin.math.sin(rot)
            val ri = ci * cos(rot) - cr * kotlin.math.sin(rot)
            val phi = atan2(ri, rr)
            val w = sqrt(cr * cr + ci * ci)
            num += w * phi * omega
            den += w * omega * omega
        }
        val frac = if (den > 0.0) num / den else 0.0
        return (peakB - peakA) + integer + frac
    }

    /** Drift in ppm, by least squares on the measured delays [delays] for the nominal spacings [spacings]. */
    fun driftPpm(spacings: DoubleArray, delays: DoubleArray): Double {
        require(spacings.size == delays.size && spacings.isNotEmpty())
        var num = 0.0
        var den = 0.0
        for (i in spacings.indices) {
            num += (delays[i] - spacings[i]) * spacings[i]
            den += spacings[i] * spacings[i]
        }
        return num / den * 1e6
    }

    /** Sweep as captured when the recording is stretched by a factor 1 + ppm·10⁻⁶. */
    fun stretched(sweep: ExpSweep, ppm: Double): ExpSweep {
        val a = 1.0 + ppm * 1e-6
        return ExpSweep(
            sampleRate = sweep.sampleRate,
            durationS = sweep.durationS * a,
            startHz = sweep.startHz / a,
            endHz = sweep.endHz / a,
            fadeS = sweep.fadeS * a,
            peakDbfs = sweep.peakDbfs,
        )
    }

    private fun at(x: DoubleArray, i: Int) = if (i in x.indices) x[i] else 0.0

    /** Whole shift (−8..8) that maximizes the cross-correlation (computed by inverse FFT). */
    private fun integerLag(ar: DoubleArray, ai: DoubleArray, br: DoubleArray, bi: DoubleArray): Int {
        val n = ar.size
        val cr = DoubleArray(n)
        val ci = DoubleArray(n)
        for (k in 0 until n) {
            // conj(A) · B: cross-correlation peak at the delay of b relative to a.
            cr[k] = ar[k] * br[k] + ai[k] * bi[k]
            ci[k] = ar[k] * bi[k] - ai[k] * br[k]
        }
        Fft.transform(cr, ci, inverse = true)
        var best = 0
        var bestV = Double.NEGATIVE_INFINITY
        for (lag in -8..8) {
            val v = cr[Math.floorMod(lag, n)]
            if (v > bestV) { bestV = v; best = lag }
        }
        return best
    }
}
