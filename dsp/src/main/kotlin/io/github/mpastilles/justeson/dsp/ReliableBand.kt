// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.max
import kotlin.math.min

/**
 * Correction band actually allowed by the measurement: the EQ's base band (calibrated microphone:
 * 20 Hz–20 kHz; built-in microphone: 40 Hz–5 kHz) restricted to the frequencies where EVERY point used has a sufficient
 * SNR ([PointAnalysis.reliableLowHz]–[PointAnalysis.reliableHighHz], SNR smoothed 1/6 octave ≥ 20 dB).
 *
 * Why all points: the energy average of a point buried in noise is overestimated there (the
 * noise adds to the response); the EQ would then cut a peak that does not exist. The narrowest wins.
 *
 * Rule:
 * - low = max(base low, reliable low of each point), high = min(base high, reliable high of each point);
 * - a point with an unknown band (NaN: SNR < 20 dB even at 1 kHz) counts as the core [coreLowHz]–[coreHighHz],
 *   the only band that the LOW_SNR check guarantees;
 * - if the result is empty or too narrow (high ≤ 2 × low, less than one octave), fall back to the core limited to the
 *   base band, flagged by [Result.fallback].
 * The speaker's low cutoff ([EqDesigner]) then applies on top.
 */
object ReliableBand {
    /** Core of the correction band, where the LOW_SNR check already requires 20 dB (see [PointAnalysisConfig]). */
    const val CORE_LOW_HZ = 100.0
    const val CORE_HIGH_HZ = 5_000.0

    /** Minimum width (high / low ratio) of a kept band. */
    const val MIN_RATIO = 2.0

    data class Result(
        val lowHz: Double,
        val highHz: Double,
        /** Empty or degenerate intersection: fallback to the core. */
        val fallback: Boolean,
        /** True if the kept band is narrower than the base band. */
        val restricted: Boolean,
    )

    /**
     * @param bands reliable band (low, high) of each point used; NaN = unknown (counts as the core).
     */
    fun intersect(
        baseLowHz: Double,
        baseHighHz: Double,
        bands: List<Pair<Double, Double>>,
        coreLowHz: Double = CORE_LOW_HZ,
        coreHighHz: Double = CORE_HIGH_HZ,
    ): Result {
        require(baseLowHz > 0 && baseHighHz > baseLowHz)
        var lo = baseLowHz
        var hi = baseHighHz
        for ((l, h) in bands) {
            val known = l.isFinite() && h.isFinite() && l > 0 && h > l
            lo = max(lo, if (known) l else coreLowHz)
            hi = min(hi, if (known) h else coreHighHz)
        }
        if (hi <= lo * MIN_RATIO) {
            val fl = max(baseLowHz, coreLowHz)
            val fh = min(baseHighHz, coreHighHz)
            return Result(fl, fh, fallback = true, restricted = fl > baseLowHz || fh < baseHighHz)
        }
        return Result(lo, hi, fallback = false, restricted = lo > baseLowHz || hi < baseHighHz)
    }

    /** EQ rules [base] limited to the kept band [r]. */
    fun apply(base: EqDesignConfig, r: Result): EqDesignConfig =
        if (!r.restricted) base else base.copy(correctionLowHz = r.lowHz, correctionHighHz = r.highHz)
}
