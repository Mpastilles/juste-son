// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import io.github.mpastilles.justeson.dsp.HeadphoneTarget
import io.github.mpastilles.justeson.dsp.HeadphoneTargets
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * Motion of the intro illustrations (pure, testable). Everything is a function of a phase in [0, 1)
 * over a loop, so that a frozen frame (animations disabled in the system) is just a chosen phase.
 *
 * The curves are ILLUSTRATIVE (shape of a typical room, not a measurement): x in [0, 1] stands for
 * 20 Hz → 20 kHz on a log scale.
 */
object GuideMotion {
    /** Reliable band of the illustration (x): the correction only acts inside it (D42, D46). */
    const val BAND_LO = 0.12
    const val BAND_HI = 0.82
    /** Width (x) of the taper at the band edges, so that the corrected curve has no step. */
    private const val EDGE = 0.04

    /** Position in a loop of [periodMs], in [0, 1). */
    fun phase(tMs: Long, periodMs: Long): Float {
        require(periodMs > 0)
        return (((tMs % periodMs) + periodMs) % periodMs).toFloat() / periodMs
    }

    /** Smooth 0 → 1 (smoothstep), [x] clamped to [0, 1]. */
    fun smooth(x: Float): Float {
        val t = x.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /**
     * Expanding waves: for wave i of [count], its radius as a fraction of the travel ([0, 1)) and its
     * opacity (1 at the source, 0 at the end of the travel).
     */
    fun ripples(phase: Float, count: Int): List<Pair<Float, Float>> = (0 until count).map { i ->
        val r = (phase + i.toFloat() / count) % 1f
        r to (1f - r)
    }

    /** Smooth progress (0 → 1) of a step that runs from [start] to [end] within the loop. */
    fun segment(phase: Float, start: Float, end: Float): Float {
        require(end > start)
        return smooth((phase - start) / (end - start))
    }

    /**
     * Phone moved from point to point: at point [index], [dwell] (0 → 1) while it waits there (countdown and
     * sweeps), then [move] (0 → 1) on its way to the next point (back to the first after the last one).
     */
    data class TourStep(val index: Int, val dwell: Float, val move: Float)

    /** Share of each point's time spent waiting there (the rest is the move). */
    private const val DWELL = 0.7f

    fun tour(phase: Float, n: Int): TourStep {
        require(n > 0)
        val pos = phase.coerceIn(0f, 0.999_999f) * n
        val index = pos.toInt().coerceAtMost(n - 1)
        val local = pos - index
        return if (local < DWELL) TourStep(index, local / DWELL, 0f)
        else TourStep(index, 1f, (local - DWELL) / (1f - DWELL))
    }

    /** Measurement points shown at [phase]: one more per step, all of them during the last step. */
    fun visiblePoints(phase: Float, n: Int): Int = min(n, 1 + (phase * (n + 1)).toInt())

    /** Device highlighted at [phase] among [n], in turn. */
    fun activeIndex(phase: Float, n: Int): Int = min(n - 1, (phase * n).toInt())

    /**
     * Equaliser of each device of the "one profile per device" page (speaker, car, headphones): slider positions,
     * 0 (bottom) to 1 (top). Illustrative; shapes far enough apart to be told from each other without the colour.
     */
    val DEVICE_SLIDERS: List<FloatArray> = listOf(
        floatArrayOf(0.15f, 0.35f, 0.55f, 0.72f, 0.88f),
        floatArrayOf(0.9f, 0.5f, 0.15f, 0.5f, 0.9f),
        floatArrayOf(0.2f, 0.85f, 0.3f, 0.75f, 0.1f),
    )

    /** Positions between [from] (t = 0) and [to] (t = 1). */
    fun mix(from: FloatArray, to: FloatArray, t: Float): FloatArray = FloatArray(from.size) { from[it] + (to[it] - from[it]) * t }

    /**
     * Progress of the correction over a loop: measured curve alone (0) for the first 20 %, smooth rise
     * to the corrected curve (1) by 50 %, held until 85 %, back to 0 at the end of the loop.
     */
    fun correctionProgress(phase: Float): Float = when {
        phase < 0.2f -> 0f
        phase < 0.5f -> smooth((phase - 0.2f) / 0.3f)
        phase < 0.85f -> 1f
        else -> 1f - smooth((phase - 0.85f) / 0.15f)
    }

    /** Points of the headphone curves below: x = i / [HP_N]. */
    const val HP_N = 100

    /** The app's real Harman in-ear targets over 20 Hz – 20 kHz (dB, 0 at 1 kHz), with and without the added bass. */
    private val hpFreqs = DoubleArray(HP_N + 1) { 20.0 * Math.pow(1000.0, it.toDouble() / HP_N) }
    private val hpHarman by lazy { HeadphoneTargets.curve(HeadphoneTarget.HARMAN_IN_EAR_2019, hpFreqs) }
    private val hpNoBass by lazy { HeadphoneTargets.curve(HeadphoneTarget.HARMAN_IN_EAR_2019_NO_BASS, hpFreqs) }

    /** Headphone target at [x]: [bass] = 1 with the added bass, 0 without. */
    fun headphoneTargetDb(x: Double, bass: Float): Double {
        val i = Math.round(x * HP_N).toInt().coerceIn(0, HP_N)
        return hpNoBass[i] + (hpHarman[i] - hpNoBass[i]) * bass
    }

    /** ILLUSTRATIVE measurement of a pair of headphones (dB): weak bass, thick low mids, uneven treble. */
    fun headphoneMeasuredDb(x: Double): Double =
        headphoneTargetDb(x, 1f) - 7.0 * bump(x, 0.0, 0.2) + 4.5 * bump(x, 0.42, 0.09) - 5.0 * bump(x, 0.68, 0.05) + 4.0 * bump(x, 0.82, 0.04)

    private fun bump(x: Double, centre: Double, width: Double): Double {
        val u = (x - centre) / width
        return exp(-u * u)
    }

    /** Illustrative room response (dB): low cutoff, a room-mode peak, a dip, gentle top roll-off. */
    fun roomDb(x: Double): Double =
        7.0 * bump(x, 0.17, 0.05) - 6.0 * bump(x, 0.30, 0.04) + 3.0 * bump(x, 0.55, 0.06) -
            2.5 * bump(x, 0.70, 0.05) - 10.0 * max(0.0, x - 0.85) / 0.15 - 9.0 * max(0.0, 0.08 - x) / 0.08

    /** Weight of the correction at [x]: 1 inside the reliable band, 0 outside, smooth at the edges. */
    fun bandWeight(x: Double): Double = when {
        x <= BAND_LO - EDGE || x >= BAND_HI + EDGE -> 0.0
        x < BAND_LO + EDGE -> smooth(((x - (BAND_LO - EDGE)) / (2 * EDGE)).toFloat()).toDouble()
        x > BAND_HI - EDGE -> smooth((((BAND_HI + EDGE) - x) / (2 * EDGE)).toFloat()).toDouble()
        else -> 1.0
    }

    /** Corrected curve at [progress] (0 = measured, 1 = corrected): flat in the band, untouched outside. */
    fun correctedDb(x: Double, progress: Float): Double = roomDb(x) * (1.0 - progress * bandWeight(x))
}
