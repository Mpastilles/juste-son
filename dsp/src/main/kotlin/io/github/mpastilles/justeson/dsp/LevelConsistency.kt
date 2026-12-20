// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.abs

/**
 * Check of the captured level from one point to the next (NON-blocking warning: never enters the calculation
 * of the correction).
 *
 * Each point is brought to 0 dB over 500 Hz–2 kHz before averaging ([RoomAnalysis]): a volume change
 * between two points therefore does not distort the level of the average. It can however change the SHAPE of the
 * response (speaker processing that depends on volume: loudness, limiter, compression; SNR), and nothing
 * else detects it. So the raw level of each point ([PointAnalysis.rawLevelDb], mean level
 * over 500 Hz–2 kHz of the deconvolved response, BEFORE normalization) is compared with that of the other points of the session.
 *
 * Rule: signed deviation = point level − reference level; warning if |deviation| > [MAX_DEVIATION_DB].
 * Reference: with at least 3 valid points (this point included), the MEDIAN OF ALL, which a faulty point cannot
 * move (validated on the phone: 2 points at the same volume, 1 point +6.9 dB → only that point warns; with
 * the median of the others only, the 2 normal points warned too). With 2 points, the other point (the
 * median of both would fall in the middle and halve the deviation). A single point: no check (NaN).
 *
 * Threshold [MAX_DEVIATION_DB] 3 dB: beyond the variation due only to moving the phone between
 * spots (≈ 1 to 2 dB; measured on the test phone: ±1 dB from one point to the next at the same volume,
 * a 12 dB jump when the volume changed). The deconvolved response does not depend on the level of the played sweep (the
 * inverse filter is computed on the sweep actually played): only the downstream volume (speaker, phone, EQ)
 * moves this level.
 */
object LevelConsistency {
    /** Tolerated deviation between the level of a point and that of the other points (dB). */
    const val MAX_DEVIATION_DB = 3.0

    /** Band of the raw level: that of the normalization (step 7 of the calculation chain). */
    const val LEVEL_LO_HZ = 500.0
    const val LEVEL_HI_HZ = 2_000.0

    /** Median of the finite values of [values]; NaN if there are none. */
    fun median(values: List<Double>): Double {
        val v = values.filter { it.isFinite() }.sorted()
        if (v.isEmpty()) return Double.NaN
        val m = v.size / 2
        return if (v.size % 2 == 1) v[m] else (v[m - 1] + v[m]) / 2
    }

    /** Signed deviation (dB) of [level] from the reference (see the rule); [others] = levels of the other points (non-finite ignored). */
    fun deviationDb(level: Double, others: List<Double>): Double {
        if (!level.isFinite()) return Double.NaN
        val known = others.filter { it.isFinite() }
        val ref = if (known.size >= 2) median(known + level) else median(known)
        return if (ref.isNaN()) Double.NaN else level - ref
    }

    /** True if the deviation [deviationDb] (NaN = no check) exceeds the threshold. */
    fun warns(deviationDb: Double, limitDb: Double = MAX_DEVIATION_DB): Boolean =
        deviationDb.isFinite() && abs(deviationDb) > limitDb

    /** Deviation of each level of [levels] from its reference (same order; NaN if no check). */
    fun deviations(levels: List<Double>): List<Double> =
        levels.indices.map { i -> deviationDb(levels[i], levels.filterIndexed { j, _ -> j != i }) }

    /** Largest deviation in absolute value (with its sign) among [deviations]; NaN if none is finite. */
    fun maxDeviation(deviations: List<Double>): Double =
        deviations.filter { it.isFinite() }.maxByOrNull { abs(it) } ?: Double.NaN
}
