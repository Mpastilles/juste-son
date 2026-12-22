// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.abs
import kotlin.math.log2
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
 *
 * Dips of the sound (D54): a point's band crosses a narrow gap under the threshold ([pointBand]) when the
 * sound dips there (room cancellation at that seat) without the noise rising. Such a gap is not
 * corrected ([Result.gaps], [EqDesignConfig.excludedHz]): the EQ never fills a cancellation, and the
 * band no longer stops at the first one.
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
        /** Dips of the sound crossed by the band (D54), merged over the points, within [lowHz]–[highHz]. */
        val gaps: List<Pair<Double, Double>> = emptyList(),
    )

    /**
     * @param bands reliable band (low, high) of each point used; NaN = unknown (counts as the core).
     * @param gaps dips crossed by the bands of the points ([PointBand.gaps]), all points together.
     */
    fun intersect(
        baseLowHz: Double,
        baseHighHz: Double,
        bands: List<Pair<Double, Double>>,
        coreLowHz: Double = CORE_LOW_HZ,
        coreHighHz: Double = CORE_HIGH_HZ,
        gaps: List<Pair<Double, Double>> = emptyList(),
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
            return Result(fl, fh, fallback = true, restricted = fl > baseLowHz || fh < baseHighHz, gaps = mergeGaps(gaps, fl, fh))
        }
        return Result(lo, hi, fallback = false, restricted = lo > baseLowHz || hi < baseHighHz, gaps = mergeGaps(gaps, lo, hi))
    }


    /** EQ rules [base] limited to the kept band [r], its dips excluded (D54). */
    fun apply(base: EqDesignConfig, r: Result): EqDesignConfig = when {
        !r.restricted && r.gaps.isEmpty() -> base
        !r.restricted -> base.copy(excludedHz = r.gaps)
        else -> base.copy(correctionLowHz = r.lowHz, correctionHighHz = r.highHz, excludedHz = r.gaps)
    }

    /**
     * Widest dip crossed (octaves between the reliable frequencies on each side). 5/12 since D65 (1/3 before): the same
     * room dip measures 0.29 to 0.40 octave from one recording to the next, and was refused or accepted by chance.
     */
    const val MAX_GAP_OCTAVES = 5.0 / 12.0

    /** Largest rise of the noise (1/3 octave) in a dip over its edges: beyond, the noise is the cause. */
    const val MAX_NOISE_RISE_DB = 3.0

    /** Largest number of dips crossed on each side of 1 kHz. */
    const val MAX_GAPS_PER_SIDE = 2

    /** Reliable band of one point (D54): limits, and the dips of the sound crossed, not corrected. */
    class PointBand(val lowHz: Double, val highHz: Double, val gaps: List<Pair<Double, Double>>)

    /**
     * Band of one point: continuous band around 1 kHz where [snrDb] (margin smoothed 1/6 octave) reaches [minSnrDb],
     * crossing at most [MAX_GAPS_PER_SIDE] gaps on each side, each no wider than [MAX_GAP_OCTAVES], where the noise
     * [noiseDb] (smoothed 1/3 octave, any reference) does not rise more than [MAX_NOISE_RISE_DB] above its level at
     * the edges: there the margin falls because the sound dips (room cancellation at that seat), not because of the
     * noise. Without [noiseDb], no gap is crossed (band of sprint 7, D42). NaN limits if 1 kHz itself is unreliable.
     */
    fun pointBand(freqs: DoubleArray, snrDb: DoubleArray, noiseDb: DoubleArray?, minSnrDb: Double): PointBand {
        require(snrDb.size == freqs.size && (noiseDb == null || noiseDb.size == freqs.size))
        val none = PointBand(Double.NaN, Double.NaN, emptyList())
        val c = freqs.indices.minByOrNull { abs(log2(freqs[it] / 1_000.0)) } ?: return none
        if (!(snrDb[c] >= minSnrDb)) return none
        val gaps = mutableListOf<Pair<Double, Double>>()
        fun walk(step: Int): Int {
            var i = c
            var crossed = 0
            while (i + step in freqs.indices) {
                if (snrDb[i + step] >= minSnrDb) { i += step; continue }
                var j = i + step
                while (j in freqs.indices && !(snrDb[j] >= minSnrDb)) j += step
                if (j !in freqs.indices || noiseDb == null || crossed >= MAX_GAPS_PER_SIDE) break
                if (abs(log2(freqs[j] / freqs[i])) > MAX_GAP_OCTAVES + 1e-9) break
                val edge = max(noiseDb[i], noiseDb[j])
                val inside = (min(i, j) + 1 until max(i, j)).maxOf { noiseDb[it] }
                if (inside > edge + MAX_NOISE_RISE_DB) break
                gaps += min(freqs[i + step], freqs[j - step]) to max(freqs[i + step], freqs[j - step])
                crossed++
                i = j
            }
            return i
        }
        val lo = walk(-1)
        val hi = walk(1)
        return PointBand(freqs[lo], freqs[hi], gaps.sortedBy { it.first })
    }

    /** Union of [gaps], clipped to [lo]–[hi], overlapping ones merged. */
    fun mergeGaps(gaps: List<Pair<Double, Double>>, lo: Double, hi: Double): List<Pair<Double, Double>> {
        val out = mutableListOf<Pair<Double, Double>>()
        for ((a, b) in gaps.map { max(it.first, lo) to min(it.second, hi) }.filter { it.second >= it.first }.sortedBy { it.first }) {
            val last = out.lastOrNull()
            if (last != null && a <= last.second * 1.001) out[out.size - 1] = last.first to max(last.second, b) else out += a to b
        }
        return out
    }
}
