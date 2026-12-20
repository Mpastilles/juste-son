// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.measure

import java.util.Locale
import kotlin.math.abs

/**
 * Actual rate of an audio stream from its timestamps (position in frames, monotonic clock in
 * ns), for the clock probe of [SweepPointMeasurer]. Pure Kotlin, testable on the JVM.
 */
internal object ClockRate {

    /** Standard rates: an output's position may be counted at the hardware rate (44.1 kHz over A2DP). */
    val STANDARD_RATES = intArrayOf(8_000, 11_025, 16_000, 22_050, 24_000, 32_000, 44_100, 48_000, 88_200, 96_000)

    /** Readings (position, time); a reading at the same time as the previous one (timestamp not renewed) is ignored. */
    class Series {
        val frames = ArrayList<Long>()
        val nanos = ArrayList<Long>()

        fun add(frame: Long, nanoTime: Long) {
            if (nanos.isNotEmpty() && (nanoTime <= nanos.last() || frame <= frames.last())) return
            frames += frame
            nanos += nanoTime
        }
    }

    /** Rate (frames/s) by least squares over all readings; null if fewer than 3 readings or 2 s. */
    fun framesPerSecond(s: Series): Double? {
        val n = s.frames.size
        if (n < 3) return null
        val t0 = s.nanos[0]
        val f0 = s.frames[0]
        val span = (s.nanos[n - 1] - t0) * 1e-9
        if (span < 2.0) return null
        var mt = 0.0
        var mf = 0.0
        for (i in 0 until n) { mt += (s.nanos[i] - t0) * 1e-9; mf += (s.frames[i] - f0).toDouble() }
        mt /= n
        mf /= n
        var stf = 0.0
        var stt = 0.0
        for (i in 0 until n) {
            val dt = (s.nanos[i] - t0) * 1e-9 - mt
            stf += dt * ((s.frames[i] - f0) - mf)
            stt += dt * dt
        }
        return if (stt > 0) stf / stt else null
    }

    /** Standard rate closest to [rate] (in relative deviation). */
    fun nearestStandard(rate: Double): Int = STANDARD_RATES.minByOrNull { abs(rate / it - 1) }!!

    /**
     * Rate deviation in ppm, with the analysis's sign (> 0: the recording looks longer than
     * expected, i.e. slower playback or faster capture), relative to the standard rate
     * closest to the measured rate, and that rate if it differs from [nominal].
     */
    fun ppm(rate: Double, playback: Boolean): Pair<Double, Int> {
        val ref = nearestStandard(rate)
        val r = if (playback) ref / rate - 1.0 else rate / ref - 1.0
        return r * 1e6 to ref
    }

    fun describe(s: Series, nominal: Int, playback: Boolean): String {
        val rate = framesPerSecond(s) ?: return "?"
        val (ppm, ref) = ppm(rate, playback)
        val span = (s.nanos.last() - s.nanos.first()) * 1e-9
        val counted = if (ref != nominal) " (positions comptées à $ref Hz)" else ""
        return String.format(Locale.ROOT, "%.0f ppm sur %.1f s, %d relevés%s", ppm, span, s.frames.size, counted)
    }
}
