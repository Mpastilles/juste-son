// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Settings of the correction calculation, default values from the spec. */
data class EqDesignConfig(
    val sampleRate: Int = 48_000,
    val maxPeakingFilters: Int = 10,
    val useShelves: Boolean = true,
    /** Maximum cut (dB, negative). */
    val maxCutDb: Double = -12.0,
    /** Maximum boost (dB), adjustable by the user. */
    val maxBoostDb: Double = 6.0,
    val minQ: Double = 0.5,
    val maxQ: Double = 10.0,
    /** Above this frequency, only wide corrections (room mode). null to disable. */
    val broadOnlyAboveHz: Double? = 500.0,
    val maxQBroad: Double = 2.0,
    /**
     * Corrected band (reliable band of the measurement, D42). Built-in microphone without calibration: 40 Hz to
     * 5 kHz. Outside it the filters are held flat with full weight (D46): a bell placed at the edge of the band
     * no longer spills freely where nothing reliable was measured.
     */
    val correctionLowHz: Double = 20.0,
    val correctionHighHz: Double = 20_000.0,
    /**
     * Range where the measurement holds real data (imported file covering only part of the spectrum); null =
     * the corrected band. Outside it the filters are held flat (deviation 0, full weight), no bell is placed
     * there and the rms deviations ignore it: no correction where nothing was measured.
     */
    val dataLowHz: Double? = null,
    val dataHighHz: Double? = null,
    /**
     * Dips of the sound crossed by the reliable band (D54, [ReliableBand.pointBand]): treated like a range without
     * data, held flat, no bell placed there, left out of the rms deviations and of the broad trend.
     */
    val excludedHz: List<Pair<Double, Double>> = emptyList(),
    /** Beyond this standard deviation between points, the correction is disabled. */
    val stdDevLimitDb: Double = 6.0,
    /** Drop (dB below the 500 Hz–2 kHz reference) that defines the speaker's low cutoff. */
    val lowCutoffDropDb: Double = 10.0,
    /** Stop adding filters when the remaining deviation is below this threshold (dB). */
    val toleranceDb: Double = 1.0,
    /** Maximum Q of a boosting bell: a dip is only filled broadly. */
    val maxBoostQ: Double = 1.5,
    /**
     * Above the low cutoff, the allowed boost grows from 0 to [maxBoostDb] over this width
     * (octaves): a driver is not pushed in its roll-off region.
     */
    val boostRampOctaves: Double = 1.0,
    /**
     * Regularization: cost of a filter ≈ penalty × |gain| (dB² of deviation on the 1/48-octave grid
     * per dB of gain), higher for boosts. Prevents overfitting and filters fighting each
     * other; being linear, it does not encourage splitting a correction over identical filters.
     */
    val cutPenalty: Double = 3.0,
    val boostPenalty: Double = 10.0,
    /** Cost per dB of a filter that counteracts another of opposite sign and close in frequency. */
    val fightPenalty: Double = 30.0,
    /** Detection of a speaker's low cutoff (not applicable to earbuds or headphones). */
    val detectLowCutoff: Boolean = true,
    /** A boost does not exceed the deviation trend smoothed over one octave (room: no narrow dip filled). */
    val boostFollowsBroadTrend: Boolean = true,
    /** Start frequencies of the low and high shelves. */
    val lowShelfHz: Double = 105.0,
    val highShelfHz: Double = 8_000.0,
    /** Shelves with fixed frequency and Q ([shelfQ]): only their gain is optimized (as in AutoEq). */
    val fixedShelves: Boolean = false,
    val shelfQ: Double = 0.7,
    /** Maximum frequency of the bells' centre, or null (top of the corrected band). */
    val peakingMaxHz: Double? = null,
    /** Above this frequency, the deviation counts with weight [trebleWeight] and no bell targets it. */
    val trebleWeightAboveHz: Double? = null,
    val trebleWeight: Double = 0.3,
) {
    init {
        require(maxCutDb < 0 && maxBoostDb >= 0)
        require(minQ > 0 && maxQ >= minQ && maxQBroad >= minQ && maxBoostQ >= minQ)
        require(boostRampOctaves >= 0 && cutPenalty >= 0 && boostPenalty >= 0 && fightPenalty >= 0)
        require(correctionLowHz > 0 && correctionHighHz > correctionLowHz)
        require(correctionHighHz < sampleRate / 2.0)
        require(lowShelfHz > 0 && highShelfHz > lowShelfHz && shelfQ > 0 && trebleWeight in 0.0..1.0)
    }

    fun maxQAt(f: Double): Double = if (broadOnlyAboveHz != null && f > broadOnlyAboveHz) min(maxQ, maxQBroad) else maxQ

    companion object {
        /** Built-in microphone without calibration: correction limited to 40 Hz–5 kHz. */
        fun uncalibratedInternalMic() = EqDesignConfig(correctionLowHz = 40.0, correctionHighHz = 5_000.0)
    }
}

/** EQ profile: negative preamp and minimum-phase biquad filters. */
data class EqProfile(val preampDb: Double, val filters: List<EqFilter>, val sampleRate: Int = 48_000) {

    /** Response of the filters alone (without preamp), in dB. */
    fun filtersResponseDb(f: Double): Double = filters.sumOf { it.magnitudeDb(f, sampleRate) }

    fun filtersResponseDb(freqs: DoubleArray): DoubleArray = DoubleArray(freqs.size) { filtersResponseDb(freqs[it]) }

    /** Profile applied at an intensity from 0 to 1 (0–100 % slider): gains and preamp scaled. */
    fun withIntensity(intensity: Double): EqProfile {
        require(intensity in 0.0..1.0)
        return copy(preampDb = preampDb * intensity, filters = filters.map { it.copy(gainDb = it.gainDb * intensity) })
    }

    /** Equalizer APO / AutoEq text export (ParametricEQ.txt). */
    fun toEqualizerApo(): String = buildString {
        append("Preamp: ").append(fmt(preampDb, 1)).append(" dB\n")
        filters.forEachIndexed { i, f ->
            append("Filter ").append(i + 1).append(": ON ").append(f.type.apoCode)
                .append(" Fc ").append(fmt(f.freqHz, 0)).append(" Hz")
                .append(" Gain ").append(fmt(f.gainDb, 1)).append(" dB")
                .append(" Q ").append(fmt(f.q, 2)).append('\n')
        }
    }

    private fun fmt(v: Double, decimals: Int): String {
        val s = String.format(java.util.Locale.ROOT, "%.${decimals}f", v)
        // Avoids "-0.0".
        return if (s.trimStart('-').all { it == '0' || it == '.' }) s.trimStart('-') else s
    }
}

class EqDesignResult(
    val profile: EqProfile,
    /** Correction aimed at each frequency, after applying the rules (dB). */
    val desiredDb: DoubleArray,
    val weights: DoubleArray,
    /** −10 dB point of the speaker, if detected. */
    val lowCutoffHz: Double?,
    /**
     * Root mean square deviation from the target over the useful band [evalLowHz]–[evalHighHz], before and after
     * (dB), after removing the mean deviation: a simple level offset is not an error.
     */
    val rmsErrorBeforeDb: Double,
    val rmsErrorAfterDb: Double,
    /** Useful band: from max(bottom of the corrected band, speaker's low cutoff) to the top of the corrected band. */
    val evalLowHz: Double,
    val evalHighHz: Double,
)

/**
 * Corrective EQ calculation: greedy placement of filters on the largest deviations,
 * then regularized least-squares optimization (Levenberg–Marquardt) on the logarithmic grid.
 *
 * Rules (philosophy of the spec):
 * - cut peaks rather than fill dips: a boost does not exceed the deviation trend
 *   smoothed over one octave, stays wide (Q ≤ [EqDesignConfig.maxBoostQ]) and costs more
 *   than a cut in the regularization;
 * - nothing is targeted below the speaker's low cutoff, and the correction never boosts there
 *   (strong one-sided constraint, low shelf limited to cuts, final check);
 * - above the cutoff, the allowed boost grows gradually over [EqDesignConfig.boostRampOctaves]
 *   octave(s), and a boosting bell is centred beyond this ramp;
 * - each filter has a cost proportional to its gain and keeps the sign chosen when placed; a
 *   boosting bell is only placed where a boost is wanted: no pairs of opposite filters that
 *   compensate each other to follow a detail.
 */
class EqDesigner(private val config: EqDesignConfig = EqDesignConfig()) {

    /**
     * @param measured average response, smoothed for the correction (see [Smoothing.forCorrection]).
     * @param target target curve (see [TargetCurves]).
     * @param stdDevDb standard deviation between measurement points, on the same grid, or null.
     */
    fun design(measured: FrequencyResponse, target: FrequencyResponse, stdDevDb: DoubleArray? = null): EqDesignResult {
        val freqs = measured.freqs
        if (stdDevDb != null) require(stdDevDb.size == freqs.size)
        // Normalization over 500 Hz–2 kHz: the region below the cutoff is not included.
        val m = measured.normalized()
        val t = target.resample(freqs).normalized()
        val cutoff = if (config.detectLowCutoff) detectLowCutoff(m) else null
        val evalLow = max(config.correctionLowHz, cutoff ?: 0.0)
        val evalHigh = config.correctionHighHz
        val dip = BooleanArray(freqs.size) { i -> config.excludedHz.any { freqs[i] >= it.first && freqs[i] <= it.second } }
        val inBand = BooleanArray(freqs.size) { freqs[it] in evalLow..evalHigh && !dip[it] }
        // Held flat outside the corrected band (D46), outside the data of an imported file and in a dip (D54).
        val covered = BooleanArray(freqs.size) {
            freqs[it] >= (config.dataLowHz ?: config.correctionLowHz) && freqs[it] <= (config.dataHighHz ?: config.correctionHighHz) &&
                !dip[it]
        }

        val e = DoubleArray(freqs.size) { t.db[it] - m.db[it] }
        // Broad trend of the deviation, computed in the useful band only (the drop below the
        // cutoff, several tens of dB, would distort it).
        val eBroad = bandDbAverage(freqs, e, inBand, 1.0)
        val desired = DoubleArray(freqs.size)
        val weights = DoubleArray(freqs.size)
        // Below the speaker's low cutoff: no target, and boosting is forbidden.
        val noBoost = BooleanArray(freqs.size) { cutoff != null && freqs[it] <= cutoff }
        for (i in freqs.indices) {
            val f = freqs[i]
            when {
                !covered[i] -> { desired[i] = 0.0; weights[i] = 1.0 }
                !inBand[i] -> { desired[i] = 0.0; weights[i] = 0.05 }
                stdDevDb != null && stdDevDb[i] > config.stdDevLimitDb -> { desired[i] = 0.0; weights[i] = 0.3 }
                config.trebleWeightAboveHz != null && f > config.trebleWeightAboveHz -> {
                    desired[i] = e[i].coerceIn(config.maxCutDb, config.maxBoostDb); weights[i] = config.trebleWeight
                }
                e[i] > 0.0 -> {
                    // No boost on a narrow dip (broad trend only), nor in the speaker's roll-off.
                    val broad = if (config.boostFollowsBroadTrend) max(eBroad[i], 0.0) else Double.MAX_VALUE
                    desired[i] = minOf(e[i], broad, boostCapAt(f, cutoff))
                    weights[i] = 1.0
                }
                else -> { desired[i] = max(e[i], config.maxCutDb); weights[i] = 1.0 }
            }
        }

        // Low shelf: as a cut only if the speaker has a detected low cutoff (a rising
        // shelf would also boost everything below it).
        val lowShelfCutOnly = cutoff != null
        val boostMinHz = cutoff?.let { it * 2.0.pow(config.boostRampOctaves) } ?: evalLow
        val model = Model(freqs, desired, weights, noBoost, evalLow, boostMinHz)
        val filters = mutableListOf<EqFilter>()
        // Sign imposed on each filter (+1 boosts only, −1 cuts only, 0 free): a
        // bell placed to cut a peak does not turn into a boost during optimization.
        val signs = mutableListOf<Int>()
        if (config.useShelves) {
            filters += EqFilter(FilterType.LOW_SHELF, clampFreq(FilterType.LOW_SHELF, cutoff ?: config.lowShelfHz), 0.0, config.shelfQ)
            signs += if (lowShelfCutOnly) -1 else 0
            if (config.correctionHighHz > 2_000.0) {
                filters += EqFilter(FilterType.HIGH_SHELF, clampFreq(FilterType.HIGH_SHELF, config.highShelfHz), 0.0, config.shelfQ)
                signs += 0
            }
            optimize(model, filters, signs)
        }

        // Regions where a bell was already tried without benefit: move on to the next largest deviation.
        val excluded = BooleanArray(freqs.size)
        val (pkLo, pkHi) = freqBounds(FilterType.PEAKING, evalLow)
        var peaking = 0
        var attempts = 0
        while (peaking < config.maxPeakingFilters && attempts < 3 * config.maxPeakingFilters) {
            attempts++
            val current = model.response(filters)
            var best = -1
            var bestAbs = 0.0
            for (i in freqs.indices) {
                if (weights[i] < 1.0 || excluded[i] || !covered[i]) continue
                val r = desired[i] - current[i]
                // A boost is only placed where a boost is wanted (not to fill the dip dug by
                // neighbouring cuts), and above the ramp of the low cutoff.
                if (r > 0 && (desired[i] <= 0.0 || freqs[i] < boostMinHz)) continue
                if (abs(r) > bestAbs) { bestAbs = abs(r); best = i }
            }
            if (best < 0 || bestAbs < config.toleranceDb) break
            val r0 = desired[best] - current[best]
            var lo = best
            while (lo > 0 && sameLobe(desired[lo - 1] - current[lo - 1], r0)) lo--
            var hi = best
            while (hi < freqs.size - 1 && sameLobe(desired[hi + 1] - current[hi + 1], r0)) hi++
            val f0 = freqs[best].coerceIn(pkLo, pkHi)
            val sign = if (r0 > 0) 1 else -1
            // No duplicate: a bell of the same sign already within 1/24 octave.
            if (filters.indices.any { k ->
                    filters[k].type == FilterType.PEAKING && signs[k] == sign && abs(log2(filters[k].freqHz / f0)) < 1.0 / 24
                }) {
                for (i in lo..hi) excluded[i] = true
                continue
            }
            val bw = freqs[hi] - freqs[lo]
            val (qLo, qHi) = qBounds(FilterType.PEAKING, f0, r0)
            // A boost starts at its maximum Q (already wide): starting too wide, it would spill below the
            // cutoff and the optimization would pull it towards zero instead of narrowing it.
            val q = if (bw <= 0.0 || r0 > 0) qHi else (f0 / bw).coerceIn(qLo, qHi)
            val before = model.cost(filters)
            val trial = filters.toMutableList()
            val trialSigns = signs.toMutableList()
            trial += EqFilter(FilterType.PEAKING, f0, r0.coerceIn(config.maxCutDb, config.maxBoostDb), q)
            trialSigns += sign
            optimize(model, trial, trialSigns)
            // A filter that brings almost nothing (regularization included) is not kept.
            if (model.cost(trial) > before * 0.99) {
                for (i in lo..hi) excluded[i] = true
                continue
            }
            filters.clear(); filters.addAll(trial)
            signs.clear(); signs.addAll(trialSigns)
            peaking++
        }
        prune(model, filters, signs)
        if (enforceNoBoostBelow(model, filters, signs, cutoff)) {
            prune(model, filters, signs)
            enforceNoBoostBelow(model, filters, signs, cutoff)
        }

        val kept = filters.filter { abs(it.gainDb) >= 0.1 }
            .sortedWith(compareBy({ it.type.ordinal != FilterType.LOW_SHELF.ordinal }, { it.type == FilterType.HIGH_SHELF }, { it.freqHz }))
        val finalResponse = model.response(kept)
        val maxGain = finalResponse.maxOrNull() ?: 0.0
        val preamp = -ceil(max(maxGain, 0.0) * 10.0) / 10.0
        val profile = EqProfile(preamp, kept, config.sampleRate)

        val evaluated = BooleanArray(freqs.size) { inBand[it] && covered[it] && weights[it] >= 1.0 }
        return EqDesignResult(
            profile = profile,
            desiredDb = desired,
            weights = weights,
            lowCutoffHz = cutoff,
            rmsErrorBeforeDb = rmsInBand(evaluated) { e[it] },
            rmsErrorAfterDb = rmsInBand(evaluated) { e[it] - finalResponse[it] },
            evalLowHz = evalLow,
            evalHighHz = evalHigh,
        )
    }

    /**
     * Pruning: a filter placed early can become useless once the following ones are in place (for example
     * a cut that compensated a boost since reduced). Bells whose absence costs less than 1 %
     * (regularization included) are removed one by one, re-optimizing the others.
     */
    private fun prune(model: Model, filters: MutableList<EqFilter>, signs: MutableList<Int>) {
        var changed = true
        while (changed) {
            changed = false
            val cost = model.cost(filters)
            val order = filters.indices.filter { filters[it].type == FilterType.PEAKING }.sortedBy { abs(filters[it].gainDb) }
            for (k in order) {
                val trial = filters.toMutableList().also { it.removeAt(k) }
                val trialSigns = signs.toMutableList().also { it.removeAt(k) }
                optimize(model, trial, trialSigns)
                if (model.cost(trial) <= cost * 1.01) {
                    filters.clear(); filters.addAll(trial)
                    signs.clear(); signs.addAll(trialSigns)
                    changed = true
                    break
                }
            }
        }
    }

    /** Boost allowed at [f]
 : zero at the low cutoff, full [EqDesignConfig.boostRampOctaves] octaves above. */
    private fun boostCapAt(f: Double, cutoff: Double?): Double {
        if (cutoff == null || config.boostRampOctaves == 0.0) return config.maxBoostDb
        val x = (log2(f / cutoff) / config.boostRampOctaves).coerceIn(0.0, 1.0)
        return config.maxBoostDb * x
    }

    /**
     * Final guarantee: the correction does not boost below the low cutoff (at most
     * [NO_BOOST_TOLERANCE_DB]). A wide bell boosting above the cutoff spills a little
     * below it: a low shelf cut is then placed at the cutoff (driver
     * protection) and the profile re-optimized; if an excess remains, that shelf is deepened, then, as a
     * last resort, the positive gains are reduced. True if the profile was modified.
     */
    private fun enforceNoBoostBelow(model: Model, filters: MutableList<EqFilter>, signs: MutableList<Int>, cutoff: Double?): Boolean {
        if (cutoff == null || model.maxBoostBelow(filters) <= NO_BOOST_TOLERANCE_DB) return false
        val ls = filters.indexOfFirst { it.type == FilterType.LOW_SHELF }
        val protection = EqFilter(FilterType.LOW_SHELF, clampFreq(FilterType.LOW_SHELF, cutoff), -model.maxBoostBelow(filters), 0.7)
        if (ls < 0 && config.useShelves) {
            filters.add(0, protection); signs.add(0, -1)
        } else if (ls >= 0 && abs(filters[ls].gainDb) < 0.1) {
            filters[ls] = protection; signs[ls] = -1
        }
        optimize(model, filters, signs)
        val k = filters.indexOfFirst { it.type == FilterType.LOW_SHELF && it.freqHz <= 2 * cutoff }
        repeat(40) {
            val over = model.maxBoostBelow(filters)
            if (over <= NO_BOOST_TOLERANCE_DB) return true
            if (k >= 0 && filters[k].gainDb > config.maxCutDb) {
                filters[k] = filters[k].copy(gainDb = max(config.maxCutDb, filters[k].gainDb - over))
            } else {
                for (j in filters.indices) {
                    val f = filters[j]
                    if (f.gainDb > 0) filters[j] = f.copy(gainDb = f.gainDb * 0.9)
                }
            }
        }
        return true
    }

    /**
     * −[EqDesignConfig.lowCutoffDropDb] dB point: going up from the bottom of the grid, first
     * frequency that goes back above the threshold (a room dip in the upper bass does not count
     * as a cutoff). null if the response is above the threshold from the bottom of the band.
     * Searched from the bottom of the corrected band (D46): below it the curve may be noise.
     * If the level is still above the threshold there, the cutoff may be just below ([cutoffBelow], D66).
     */
    fun detectLowCutoff(normalized: FrequencyResponse): Double? {
        val f = normalized.freqs
        val limit = f.indexOfLast { it <= 200.0 }
        val start = f.indexOfFirst { it >= max(config.correctionLowHz, config.dataLowHz ?: 0.0) * (1 - 1e-9) }
        if (limit < 0 || start < 0 || start > limit) return null
        if (normalized.db[start] >= -config.lowCutoffDropDb) return cutoffBelow(normalized, start)
        for (i in start + 1..limit) {
            if (normalized.db[i] >= -config.lowCutoffDropDb) return f[i - 1]
        }
        return f[limit]
    }

    /**
     * Cutoff below the bottom of the band (index [start], above the threshold), down to [EqDesignConfig.boostRampOctaves]
     * below: further down it no longer changes the boost allowed in the band. The level must stay under the threshold
     * over [CUTOFF_HOLD_OCTAVES], which a narrow room dip does not do. Noise cannot invent it: it only adds level (D66).
     */
    private fun cutoffBelow(normalized: FrequencyResponse, start: Int): Double? {
        val f = normalized.freqs
        val floor = max(f[start] * 2.0.pow(-config.boostRampOctaves), config.dataLowHz ?: 0.0) * (1 - 1e-9)
        var i = start - 1
        while (i >= 0 && f[i] >= floor) {
            if (normalized.db[i] < -config.lowCutoffDropDb) {
                val holdHz = f[i] * 2.0.pow(-CUTOFF_HOLD_OCTAVES)
                var j = i
                while (j > 0 && f[j] > holdHz && normalized.db[j] < -config.lowCutoffDropDb) j--
                if (f[j] <= holdHz) return f[i]
                i = j
            }
            i--
        }
        return null
    }

    private fun sameLobe(r: Double, r0: Double) = r * r0 > 0 && abs(r) > abs(r0) / 2

    /** Rms deviation after removing the mean deviation, on the points [mask]. */
    private fun rmsInBand(mask: BooleanArray, err: (Int) -> Double): Double {
        val idx = mask.indices.filter { mask[it] }
        if (idx.isEmpty()) return 0.0
        val mean = idx.sumOf { err(it) } / idx.size
        return sqrt(idx.sumOf { val v = err(it) - mean; v * v } / idx.size)
    }

    /** Moving average in dB over 1/[fraction] octave, limited to the points [mask] (0 if none). */
    private fun bandDbAverage(freqs: DoubleArray, values: DoubleArray, mask: BooleanArray, fraction: Double): DoubleArray {
        val halfWidth = 0.5 / fraction
        return DoubleArray(freqs.size) { i ->
            var s = 0.0
            var c = 0
            for (j in freqs.indices) {
                if (mask[j] && abs(log2(freqs[j] / freqs[i])) <= halfWidth) { s += values[j]; c++ }
            }
            if (c == 0) 0.0 else s / c
        }
    }

    /** Frequency bounds; bells stay in the useful band (from [peakingLowHz]). */
    private fun freqBounds(type: FilterType, peakingLowHz: Double = config.correctionLowHz): Pair<Double, Double> {
        val nyquistSafe = 0.45 * config.sampleRate
        val lo = config.correctionLowHz
        val hi = min(config.correctionHighHz, nyquistSafe)
        val pkHi = config.peakingMaxHz?.let { min(it, hi) } ?: hi
        return when (type) {
            FilterType.PEAKING -> max(lo, peakingLowHz).coerceAtMost(pkHi) to pkHi
            FilterType.LOW_SHELF -> max(lo, 20.0) to max(lo, 300.0).coerceAtMost(hi)
            FilterType.HIGH_SHELF -> min(2_000.0, hi) to min(16_000.0, hi)
        }
    }

    private fun clampFreq(type: FilterType, f: Double): Double {
        val (lo, hi) = freqBounds(type)
        return f.coerceIn(lo, hi)
    }

    /** Q bounds; a boosting bell stays wide. */
    private fun qBounds(type: FilterType, f: Double, gain: Double): Pair<Double, Double> = when (type) {
        FilterType.PEAKING -> config.minQ to (if (gain > 0) min(config.maxQAt(f), config.maxBoostQ) else config.maxQAt(f))
        else -> 0.5 to 1.0
    }

    private fun clamp(model: Model, type: FilterType, sign: Int, logF: Double, gain: Double, logQ: Double): EqFilter {
        val (fLo, fHi) = freqBounds(type, model.evalLowHz)
        val g = gain.coerceIn(if (sign > 0) 0.0 else config.maxCutDb, if (sign < 0) 0.0 else config.maxBoostDb)
        if (config.fixedShelves && type != FilterType.PEAKING) {
            val f0 = clampFreq(type, if (type == FilterType.LOW_SHELF) config.lowShelfHz else config.highShelfHz)
            return EqFilter(type, f0, g, config.shelfQ)
        }
        // A boosting bell is centred above the ramp of the low cutoff.
        val fMin = if (type == FilterType.PEAKING && g > 0) max(fLo, model.boostMinHz).coerceAtMost(fHi) else fLo
        val f = exp(logF).coerceIn(fMin, fHi)
        val (qLo, qHi) = qBounds(type, f, g)
        return EqFilter(type, f, g, exp(logQ).coerceIn(qLo, qHi))
    }

    /**
     * Levenberg–Marquardt with numerical Jacobian; parameters (ln f, gain, ln Q), clamped after each step.
     * Run dozens of times per calculation: works in the arrays of [Work], shared by all the runs of a [Model].
     */
    private fun optimize(model: Model, filters: MutableList<EqFilter>, signs: List<Int>, maxIterations: Int = 80) {
        val nF = filters.size
        val nP = nF * 3
        val nR = model.residualSize(nF)
        val nX = model.freqs.size
        val w = model.work(nF)
        val jac = w.jac
        val a = w.a
        val g = w.g
        val rk = w.filter
        val resp2 = w.response
        val r2 = w.shifted
        fun toParams(fs: List<EqFilter>, out: DoubleArray) {
            for (k in 0 until nF) {
                out[3 * k] = ln(fs[k].freqHz); out[3 * k + 1] = fs[k].gainDb; out[3 * k + 2] = ln(fs[k].q)
            }
        }
        fun filterOf(p: DoubleArray, k: Int) = clamp(model, filters[k].type, signs[k], p[3 * k], p[3 * k + 1], p[3 * k + 2])

        // Accepted state, and the one being tried: exchanged when a step is accepted.
        var current = filters.toMutableList()
        var trialFilters = filters.toMutableList()
        val params = w.params
        val trial = w.trial
        var perFilter = w.perFilter
        var trialPer = w.trialPerFilter
        var total = w.total
        var trialTotal = w.trialTotal
        var residual = w.residual
        var trialResidual = w.trialResidual
        toParams(current, params)
        for (k in 0 until nF) model.filterDb(current[k], perFilter[k])
        sum(perFilter, nF, total)
        model.residual(current, total, residual)
        var cost = sumOfSquares(residual, nR)
        var lambda = 1e-2

        repeat(maxIterations) {
            for (j in 0 until nP) {
                val h = if (j % 3 == 1) 1e-3 else 1e-4
                val k = j / 3
                val p = params[j]
                params[j] = p + h
                val fk = filterOf(params, k)
                params[j] = p
                model.filterDb(fk, rk)
                val old = perFilter[k]
                for (i in 0 until nX) resp2[i] = total[i] - old[i] + rk[i]
                val before = current[k]
                current[k] = fk
                model.residual(current, resp2, r2)
                current[k] = before
                val row = jac[j]
                for (i in 0 until nR) row[i] = (r2[i] - residual[i]) / h
            }
            for (j in 0 until nP) {
                val row = jac[j]
                for (k in j until nP) {
                    val other = jac[k]
                    var s = 0.0
                    for (i in 0 until nR) s += row[i] * other[i]
                    a[j][k] = s; a[k][j] = s
                }
                var s = 0.0
                for (i in 0 until nR) s += row[i] * residual[i]
                g[j] = -s
            }
            var accepted = false
            while (!accepted && lambda < 1e8) {
                for (j in 0 until nP) for (k in 0 until nP) w.damped[j][k] = a[j][k] + if (j == k) lambda * a[j][j] + 1e-9 else 0.0
                g.copyInto(w.rhs, 0, 0, nP)
                if (!solve(w.damped, w.rhs, nP, w.step)) { lambda *= 10; continue }
                for (i in 0 until nP) trial[i] = params[i] + w.step[i]
                for (k in 0 until nF) {
                    trialFilters[k] = filterOf(trial, k)
                    model.filterDb(trialFilters[k], trialPer[k])
                }
                sum(trialPer, nF, trialTotal)
                model.residual(trialFilters, trialTotal, trialResidual)
                val trialCost = sumOfSquares(trialResidual, nR)
                if (trialCost < cost) {
                    val improvement = (cost - trialCost) / max(cost, 1e-12)
                    current = trialFilters.also { trialFilters = current }
                    perFilter = trialPer.also { trialPer = perFilter }
                    total = trialTotal.also { trialTotal = total }
                    residual = trialResidual.also { trialResidual = residual }
                    toParams(current, params)
                    cost = trialCost
                    lambda = max(lambda / 3, 1e-7)
                    accepted = true
                    if (improvement < 1e-6) { lambda = 1e9 }
                } else {
                    lambda *= 4
                }
            }
            if (!accepted || lambda >= 1e8) {
                filters.clear(); filters.addAll(current)
                return
            }
        }
        filters.clear(); filters.addAll(current)
    }

    /** Sum of the first [count] arrays of [parts] into [out]. */
    private fun sum(parts: Array<DoubleArray>, count: Int, out: DoubleArray) {
        out.fill(0.0)
        for (k in 0 until count) { val r = parts[k]; for (i in out.indices) out[i] += r[i] }
    }

    private fun sumOfSquares(x: DoubleArray, n: Int): Double {
        var s = 0.0
        for (i in 0 until n) s += x[i] * x[i]
        return s
    }

    /** Arrays of [optimize] for up to [maxFilters] filters on [nX] frequencies; larger than needed with fewer filters. */
    private class Work(val maxFilters: Int, nX: Int) {
        private val nP = 3 * maxFilters
        private val nR = nX + maxFilters + maxFilters * (maxFilters - 1) / 2
        val jac = Array(nP) { DoubleArray(nR) }
        val a = Array(nP) { DoubleArray(nP) }
        val damped = Array(nP) { DoubleArray(nP) }
        val g = DoubleArray(nP)
        val rhs = DoubleArray(nP)
        val step = DoubleArray(nP)
        val params = DoubleArray(nP)
        val trial = DoubleArray(nP)
        val filter = DoubleArray(nX)
        val response = DoubleArray(nX)
        val shifted = DoubleArray(nR)
        val perFilter = Array(maxFilters) { DoubleArray(nX) }
        val trialPerFilter = Array(maxFilters) { DoubleArray(nX) }
        val total = DoubleArray(nX)
        val trialTotal = DoubleArray(nX)
        val residual = DoubleArray(nR)
        val trialResidual = DoubleArray(nR)
    }

    /**
     * Gaussian elimination with partial pivoting of the first [n] rows and columns of [a] (modified, like [b]) into [x];
     * false if the matrix is singular.
     */
    private fun solve(a: Array<DoubleArray>, b: DoubleArray, n: Int, x: DoubleArray): Boolean {
        for (col in 0 until n) {
            var piv = col
            for (r in col + 1 until n) if (abs(a[r][col]) > abs(a[piv][col])) piv = r
            if (abs(a[piv][col]) < 1e-14) return false
            if (piv != col) {
                val tr = a[piv]; a[piv] = a[col]; a[col] = tr
                val tb = b[piv]; b[piv] = b[col]; b[col] = tb
            }
            for (r in col + 1 until n) {
                val factor = a[r][col] / a[col][col]
                if (factor == 0.0) continue
                for (c in col until n) a[r][c] -= factor * a[col][c]
                b[r] -= factor * b[col]
            }
        }
        for (r in n - 1 downTo 0) {
            var s = b[r]
            for (c in r + 1 until n) s -= a[r][c] * x[c]
            x[r] = s / a[r][r]
        }
        return true
    }

    private inner class Model(
        val freqs: DoubleArray,
        val desired: DoubleArray,
        val weights: DoubleArray,
        /** Points where the correction must not boost (below the low cutoff). */
        val noBoost: BooleanArray,
        val evalLowHz: Double,
        /** Minimum centre frequency of boosting bells. */
        val boostMinHz: Double,
    ) {
        private val sqrtW = DoubleArray(weights.size) { sqrt(weights[it]) }

        // cos/sin of ω and 2ω on the grid, computed once (same calculation as BiquadCoefficients.magnitudeDb).
        private val cos1 = DoubleArray(freqs.size) { cos(2.0 * PI * freqs[it] / config.sampleRate) }
        private val sin1 = DoubleArray(freqs.size) { sin(2.0 * PI * freqs[it] / config.sampleRate) }
        private val cos2 = DoubleArray(freqs.size) { cos(4.0 * PI * freqs[it] / config.sampleRate) }
        private val sin2 = DoubleArray(freqs.size) { sin(4.0 * PI * freqs[it] / config.sampleRate) }

        private var work: Work? = null

        /** Work arrays for [filterCount] filters: made once for the largest usual number (bells, shelves). */
        fun work(filterCount: Int): Work = work?.takeIf { it.maxFilters >= filterCount }
            ?: Work(max(filterCount, config.maxPeakingFilters + 2), freqs.size).also { work = it }

        /** Response of one filter on the grid (dB), into [out]. */
        fun filterDb(filter: EqFilter, out: DoubleArray) {
            val c = filter.coefficients(config.sampleRate)
            for (i in freqs.indices) {
                val nr = c.b0 + c.b1 * cos1[i] + c.b2 * cos2[i]
                val ni = -(c.b1 * sin1[i] + c.b2 * sin2[i])
                val dr = 1 + c.a1 * cos1[i] + c.a2 * cos2[i]
                val di = -(c.a1 * sin1[i] + c.a2 * sin2[i])
                out[i] = 10.0 * log10((nr * nr + ni * ni) / (dr * dr + di * di))
            }
        }

        fun response(filters: List<EqFilter>): DoubleArray {
            val out = DoubleArray(freqs.size)
            val r = DoubleArray(freqs.size)
            for (f in filters) {
                filterDb(f, r)
                for (i in out.indices) out[i] += r[i]
            }
            return out
        }

        fun residualSize(filterCount: Int) = freqs.size + filterCount + filterCount * (filterCount - 1) / 2

        /**
         * Weighted deviations from the aimed correction, then one regularization term per filter.
         * Below the low cutoff, any boost is strongly penalized ([NO_BOOST_WEIGHT]), as is
         * everywhere a sum of boosts beyond [EqDesignConfig.maxBoostDb].
         */
        fun residual(filters: List<EqFilter>): DoubleArray =
            DoubleArray(residualSize(filters.size)).also { residual(filters, response(filters), it) }

        /** Like [residual], the total response [resp] of the filters being already known, into the start of [r]. */
        fun residual(filters: List<EqFilter>, resp: DoubleArray, r: DoubleArray) {
            for (i in resp.indices) {
                val d = desired[i] - resp[i]
                val forbidden = (noBoost[i] && resp[i] > 0.0) || resp[i] > config.maxBoostDb
                r[i] = if (forbidden) SQRT_NO_BOOST * d else sqrtW[i] * d
            }
            for ((k, f) in filters.withIndex()) {
                // Cost ≈ penalty × |gain| (softened near 0): being linear, it does not favour sharing
                // a correction between several identical filters.
                val pen = if (f.gainDb > 0) config.boostPenalty else config.cutPenalty
                r[freqs.size + k] = sqrt(pen * sqrt(f.gainDb * f.gainDb + PENALTY_SOFTENING_DB2))
            }
            // Close filters of opposite signs (less than about half an octave): they fight each other.
            // Cost ∝ the smaller of the two gains × overlap; the optimization separates or cancels them.
            var p = freqs.size + filters.size
            for (a in filters.indices) for (b in a + 1 until filters.size) {
                val ga = filters[a].gainDb
                val gb = filters[b].gainDb
                r[p] = if (ga * gb < 0) {
                    val oct = log2(filters[a].freqHz / filters[b].freqHz) / FIGHT_WIDTH_OCTAVES
                    sqrt(config.fightPenalty * min(abs(ga), abs(gb)) * exp(-oct * oct))
                } else 0.0
                p++
            }
        }

        fun cost(filters: List<EqFilter>): Double = residual(filters).sumOf { it * it }

        fun maxBoostBelow(filters: List<EqFilter>): Double {
            val resp = response(filters)
            var m = 0.0
            for (i in resp.indices) if (noBoost[i]) m = max(m, resp[i])
            return m
        }
    }

    private companion object {
        const val NO_BOOST_WEIGHT = 30.0
        const val FIGHT_WIDTH_OCTAVES = 0.5
        /** Width over which the level stays low under a speaker's cutoff (octaves); a room dip is narrower. */
        private const val CUTOFF_HOLD_OCTAVES = 0.5

        /** Boost tolerated below the low cutoff (dB): rounding only. */
        const val NO_BOOST_TOLERANCE_DB = 0.05
        const val PENALTY_SOFTENING_DB2 = 0.25
        val SQRT_NO_BOOST = sqrt(NO_BOOST_WEIGHT)
    }
}
