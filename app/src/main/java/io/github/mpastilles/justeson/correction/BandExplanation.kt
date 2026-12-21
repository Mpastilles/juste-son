// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.correction

import io.github.mpastilles.justeson.dsp.EqDesignConfig

/**
 * Why the correction stops where it stops (D51): the margin of the measurement over the background noise and the
 * cause of each limit of the corrected band, for the "corrected band" chart of the result and profile screens.
 *
 * The margin is the per-frequency SNR of each point ([io.github.mpastilles.justeson.measure.PointResult.snrByFreqDb]:
 * smoothed 1/6 octave, average of the kept sweeps), and the curve kept is its minimum over the points used. The
 * reliable band of the measurement is exactly the continuous band around 1 kHz where this minimum reaches
 * [MIN_MARGIN_DB] (intersection of the reliable bands of the points, [io.github.mpastilles.justeson.dsp.ReliableBand]):
 * the chart shows the very rule the calculation applied.
 */
object BandExplanation {
    /** Threshold of the reliable band ([io.github.mpastilles.justeson.dsp.PointAnalysisConfig.minSnrDb]). */
    const val MIN_MARGIN_DB = 20.0

    /** Stored margins are bounded to this range (a frequency without noise gives an infinite SNR). */
    const val MARGIN_FLOOR_DB = -40.0
    const val MARGIN_CEIL_DB = 120.0

    /** What sets the low limit of the corrected band. */
    enum class LowCause { SPEAKER, NOISE, MICROPHONE }

    /** What sets the high limit of the corrected band. */
    enum class HighCause { NOISE, MICROPHONE }

    /**
     * Smallest margin over the points, per frequency, bounded to [MARGIN_FLOOR_DB]..[MARGIN_CEIL_DB]; points
     * without a margin of [size] values (old result, demo, tests) are ignored. null if no point has one.
     */
    fun worstMargin(curves: List<DoubleArray?>, size: Int): DoubleArray? {
        val known = curves.filterNotNull().filter { it.size == size && size > 0 }
        if (known.isEmpty()) return null
        return DoubleArray(size) { i ->
            var m = Double.POSITIVE_INFINITY
            for (c in known) if (!c[i].isNaN() && c[i] < m) m = c[i]
            if (m == Double.POSITIVE_INFINITY) MARGIN_CEIL_DB else m.coerceIn(MARGIN_FLOOR_DB, MARGIN_CEIL_DB)
        }
    }

    /** Background noise placed under the measured sound by the margin: [soundDb] − [marginDb]. */
    fun noiseDb(soundDb: DoubleArray, marginDb: DoubleArray): DoubleArray =
        DoubleArray(soundDb.size) { soundDb[it] - marginDb[it] }

    /** Base band of the EQ rules: 40 Hz–5 kHz for the phone's microphone, 20 Hz–20 kHz with a calibration. */
    fun baseBand(micCalibrated: Boolean): Pair<Double, Double> {
        val c = if (micCalibrated) EqDesignConfig() else EqDesignConfig.uncalibratedInternalMic()
        return c.correctionLowHz to c.correctionHighHz
    }

    /**
     * Cause of the low limit [lowHz]:
     * - SPEAKER: the limit is above the reliable band, so it was raised to the speaker's low cutoff;
     * - MICROPHONE: the limit is the base band (or, with a calibration, the range of the file);
     * - NOISE: the margin just below the limit is under [MIN_MARGIN_DB] (without a margin curve: the reliable band
     *   is narrower than the base band).
     */
    fun lowCause(
        lowHz: Double, reliableLowHz: Double?, micCalibrated: Boolean,
        freqsHz: DoubleArray, marginDb: DoubleArray?,
    ): LowCause {
        if (reliableLowHz != null && lowHz > reliableLowHz * 1.01) return LowCause.SPEAKER
        if (lowHz <= baseBand(micCalibrated).first * 1.01) return LowCause.MICROPHONE
        if (marginDb != null && marginDb.size == freqsHz.size) {
            val below = freqsHz.indexOfLast { it < lowHz / 1.001 }
            return if (below >= 0 && marginDb[below] < MIN_MARGIN_DB) LowCause.NOISE else LowCause.MICROPHONE
        }
        // Old file without the reliable band: before it, only the speaker's cutoff could raise the limit.
        return if (reliableLowHz != null) LowCause.NOISE else LowCause.SPEAKER
    }

    /** Cause of the high limit [highHz], same rules as [lowCause] without the speaker. */
    fun highCause(
        highHz: Double, reliableHighHz: Double?, micCalibrated: Boolean,
        freqsHz: DoubleArray, marginDb: DoubleArray?,
    ): HighCause {
        if (highHz >= baseBand(micCalibrated).second / 1.01) return HighCause.MICROPHONE
        if (marginDb != null && marginDb.size == freqsHz.size) {
            val above = freqsHz.indexOfFirst { it > highHz * 1.001 }
            return if (above >= 0 && marginDb[above] < MIN_MARGIN_DB) HighCause.NOISE else HighCause.MICROPHONE
        }
        return if (reliableHighHz != null) HighCause.NOISE else HighCause.MICROPHONE
    }

    /** Microphone calibrated or not; old files without the information: deduced from the band (20 Hz–20 kHz base). */
    fun calibrated(c: Correction): Boolean =
        c.micCalibrated ?: (c.correctionLowHz < 39.0 || c.correctionHighHz > 5_100.0)

    /**
     * Point that sets a limit of the band through its noise ([name]), and where the noise alone would put that limit
     * without it ([withoutHz]): null if it would no longer limit the band within the base band; equal to the current
     * limit if other points are just as noisy there ([alone] false).
     */
    class Limiter(val name: String, val withoutHz: Double?, val alone: Boolean)

    /** Point limiting the low end of the band at [lowHz] (the margin just below it is under the threshold). */
    fun lowLimiter(
        freqsHz: DoubleArray, points: Map<String, DoubleArray>?, lowHz: Double, baseLowHz: Double,
        gaps: Map<String, List<Pair<Double, Double>>> = emptyMap(),
    ): Limiter? =
        limiter(freqsHz, points, gaps, freqsHz.indexOfLast { it < lowHz / 1.001 }, -1) { f -> f <= baseLowHz * 1.01 }

    /** Point limiting the high end of the band at [highHz]. */
    fun highLimiter(
        freqsHz: DoubleArray, points: Map<String, DoubleArray>?, highHz: Double, baseHighHz: Double,
        gaps: Map<String, List<Pair<Double, Double>>> = emptyMap(),
    ): Limiter? =
        limiter(freqsHz, points, gaps, freqsHz.indexOfFirst { it > highHz * 1.001 }, 1) { f -> f >= baseHighHz / 1.01 }

    private fun limiter(
        freqs: DoubleArray, points: Map<String, DoubleArray>?, gaps: Map<String, List<Pair<Double, Double>>>,
        outside: Int, step: Int, pastBase: (Double) -> Boolean,
    ): Limiter? {
        val known = points?.filterValues { it.size == freqs.size } ?: return null
        if (outside < 0 || known.size < 2) return null
        // A dip of the sound crossed by a point (D54) does not limit the band: there the point counts as reliable.
        fun reliable(name: String, m: DoubleArray, i: Int) =
            m[i] >= MIN_MARGIN_DB || gaps[name].orEmpty().any { freqs[i] >= it.first && freqs[i] <= it.second }
        val noisy = known.filter { (k, m) -> !reliable(k, m, outside) }
        val worst = noisy.minByOrNull { it.value[outside] } ?: return null
        val others = known.filterKeys { it != worst.key }
        // Band of the other points: continuous from 1 kHz outwards where all of them reach the threshold.
        val centre = freqs.indices.minByOrNull { kotlin.math.abs(kotlin.math.ln(freqs[it] / 1_000.0)) } ?: return null
        fun ok(i: Int) = others.all { (k, m) -> reliable(k, m, i) }
        if (!ok(centre)) return null
        var i = centre
        while (i + step in freqs.indices && ok(i + step)) i += step
        val edge = freqs[i]
        return Limiter(worst.key, if (pastBase(edge) || i + step !in freqs.indices) null else edge, alone = noisy.size == 1)
    }

    /** Margins of the points, bounded like [worstMargin]; points without a margin of [size] values are left out. */
    fun pointMargins(curves: Map<String, DoubleArray?>, size: Int): Map<String, DoubleArray>? =
        curves.mapNotNull { (k, v) -> worstMargin(listOf(v), size)?.let { k to it } }.toMap().takeIf { it.isNotEmpty() }
}
