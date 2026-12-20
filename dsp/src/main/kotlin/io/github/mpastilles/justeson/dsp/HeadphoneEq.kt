// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Inverse EQ for earbuds or headphones from a coupler measurement (sprint 5, US-14).
 *
 * Same calculation as for a room ([EqDesigner]), with settings inspired by AutoEq, the reference
 * tool for this case (Jaakko Pasanen, MIT):
 * - band 20 Hz–20 kHz, no low cutoff searched (no rolling-off speaker, no room mode);
 * - a dip can be filled (no limit to the octave trend), total boost ≤ +6 dB
 *   (AutoEq's "max gain"), boosting bells as narrow as cutting ones (Q ≤ 6);
 * - low shelf fixed at 105 Hz and high shelf fixed at 10 kHz (Q 0.7, gain only optimized), at most 8 bells,
 *   Q from 0.18 to 6 and centred below 10 kHz: 10 filters in all, like AutoEq;
 * - measurement smoothed to 1/12 octave, widened to 2 octaves above 8 kHz (transition from
 *   6 kHz): in the treble, the coupler measurement depends on placement and ear-canal resonances;
 *   above 10 kHz the deviation counts less (weight 0.3) and only the high shelf acts there;
 * - negative preamp covering the largest cumulative gain of the filters (no clipping).
 */
data class HeadphoneEqSettings(
    val maxPeakingFilters: Int = 8,
    val maxBoostDb: Double = 6.0,
    val maxCutDb: Double = -15.0,
    val minQ: Double = 0.18,
    val maxQ: Double = 6.0,
    val lowShelfHz: Double = 105.0,
    val highShelfHz: Double = 10_000.0,
    val peakingMaxHz: Double = 10_000.0,
    /** Normal smoothing (1/N octave). */
    val smoothingFraction: Double = 12.0,
    /** Treble smoothing (1/N octave: 0.5 = 2 octaves), faded in from [trebleLowHz] to [trebleHighHz]. */
    val trebleSmoothingFraction: Double = 0.5,
    val trebleLowHz: Double = 6_000.0,
    val trebleHighHz: Double = 8_000.0,
    /** Above this, reduced weight of the deviation (coupler reliability). */
    val trebleWeightAboveHz: Double = 10_000.0,
    val trebleWeight: Double = 0.3,
    val cutPenalty: Double = 1.0,
    val boostPenalty: Double = 2.0,
    val toleranceDb: Double = 0.5,
    val sampleRate: Int = 48_000,
) {
    fun toDesignConfig(dataLowHz: Double? = null, dataHighHz: Double? = null) = EqDesignConfig(
        sampleRate = sampleRate,
        maxPeakingFilters = maxPeakingFilters,
        useShelves = true,
        maxCutDb = maxCutDb,
        maxBoostDb = maxBoostDb,
        minQ = minQ,
        maxQ = maxQ,
        broadOnlyAboveHz = null,
        maxBoostQ = maxQ,
        correctionLowHz = 20.0,
        correctionHighHz = 20_000.0,
        toleranceDb = toleranceDb,
        boostRampOctaves = 0.0,
        cutPenalty = cutPenalty,
        boostPenalty = boostPenalty,
        detectLowCutoff = false,
        boostFollowsBroadTrend = false,
        lowShelfHz = lowShelfHz,
        highShelfHz = highShelfHz,
        fixedShelves = true,
        shelfQ = 0.7,
        peakingMaxHz = peakingMaxHz,
        trebleWeightAboveHz = trebleWeightAboveHz,
        trebleWeight = trebleWeight,
        dataLowHz = dataLowHz,
        dataHighHz = dataHighHz,
    )
}

/** Implementation of [HeadphoneEqDesign]. Pure calculation, a few hundred ms: off the main thread. */
class DefaultHeadphoneEqDesign(private val settings: HeadphoneEqSettings = HeadphoneEqSettings()) : HeadphoneEqDesign {

    override fun target(target: HeadphoneTarget, freqs: DoubleArray): DoubleArray = HeadphoneTargets.curve(target, freqs)

    override fun design(measured: FrequencyResponse, target: HeadphoneTarget, coveredLowHz: Double, coveredHighHz: Double): HeadphoneEqResult =
        designForCurve(measured, HeadphoneTargets.response(target, LogGrid.create()), coveredLowHz, coveredHighHz)

    /**
     * Calculation towards any target curve [target] (dB, any grid). The measurement is brought onto
     * the 1/48-octave 20 Hz–20 kHz grid if needed.
     *
     * Result curves: [HeadphoneEqResult.measuredDb] = measurement (0 dB at 1 kHz), unsmoothed;
     * [HeadphoneEqResult.targetDb] = target shifted to match the measurement on average over
     * 500 Hz–2 kHz (as in the calculation); [HeadphoneEqResult.predictedDb] = measurement + filters.
     * Rms deviations (after removing the mean deviation) over 20 Hz–10 kHz, on the smoothed deviation of the calculation.
     * [coveredLowHz]–[coveredHighHz]: range the measurement really covers (imported file); outside it, no correction
     * and no deviation counted ([EqDesignConfig.dataLowHz]).
     */
    fun designForCurve(
        measured: FrequencyResponse,
        target: FrequencyResponse,
        coveredLowHz: Double = FULL_LOW_HZ,
        coveredHighHz: Double = FULL_HIGH_HZ,
    ): HeadphoneEqResult {
        val grid = LogGrid.create()
        val m = if (sameGrid(measured.freqs, grid)) measured else measured.resample(grid)
        val t = target.resample(grid)
        // Measurement and target smoothed the same way: it is the deviation that is smoothed (as in AutoEq), a
        // measurement already on target needs no correction, even in the heavily smoothed treble.
        val partial = coveredLowHz > FULL_LOW_HZ || coveredHighHz < FULL_HIGH_HZ
        val config = if (partial) settings.toDesignConfig(coveredLowHz, coveredHighHz) else settings.toDesignConfig()
        val design = EqDesigner(config).design(smooth(m), smooth(t))
        val filters = design.profile.filtersResponseDb(grid)
        // Same alignment as in EqDesigner: target and measurement brought onto each other over 500 Hz–2 kHz.
        val shift = m.meanDb(500.0, 2_000.0) - t.meanDb(500.0, 2_000.0)
        val targetDb = DoubleArray(grid.size) { t.db[it] + shift }
        return HeadphoneEqResult(
            profile = design.profile,
            freqs = grid,
            measuredDb = m.db.copyOf(),
            targetDb = targetDb,
            predictedDb = DoubleArray(grid.size) { m.db[it] + filters[it] },
            rmsErrorBeforeDb = design.rmsErrorBeforeDb,
            rmsErrorAfterDb = design.rmsErrorAfterDb,
            coveredLowHz = max(coveredLowHz, grid.first()),
            coveredHighHz = min(coveredHighHz, grid.last()),
        )
    }

    /** Smoothing of the measurement for the calculation (mean of the dB values, variable window). */
    fun smooth(response: FrequencyResponse): FrequencyResponse {
        val s = settings
        return FrequencyResponse(response.freqs, smoothDb(response.freqs, response.db) { f ->
            // Fade in log-frequency between the normal smoothing and the treble one (in octave width).
            val x = (log2(f / s.trebleLowHz) / log2(s.trebleHighHz / s.trebleLowHz)).coerceIn(0.0, 1.0)
            val width = (1 - x) / s.smoothingFraction + x / s.trebleSmoothingFraction
            1.0 / width
        })
    }

    companion object {
        /** Grid ends: a measurement covering them is complete. */
        const val FULL_LOW_HZ = 20.0
        const val FULL_HIGH_HZ = 20_000.0

        /**
         * Moving average of the dB values over a centred 1/N octave, N = [fractionAt] (f). Regular logarithmic
         * grid. At the edges, the window stays centred: missing points take the edge
         * value (as in AutoEq), otherwise the extreme treble roll-off would be drowned by the upper midrange.
         */
        fun smoothDb(freqs: DoubleArray, values: DoubleArray, fractionAt: (Double) -> Double): DoubleArray {
            if (freqs.size < 2) return values.copyOf()
            val step = log2(freqs[1] / freqs[0])
            return DoubleArray(freqs.size) { i ->
                val halfSteps = (0.5 / fractionAt(freqs[i]) / step + 1e-9).toInt()
                var s = 0.0
                for (k in -halfSteps..halfSteps) s += values[(i + k).coerceIn(0, freqs.size - 1)]
                s / (2 * halfSteps + 1)
            }
        }

        private fun sameGrid(a: DoubleArray, b: DoubleArray) =
            a.size == b.size && a.indices.all { abs(a[it] / b[it] - 1.0) < 1e-9 }

        /** Rms deviation between two curves over [loHz]–[hiHz], after removing the mean deviation. Comparison tool. */
        fun rmsDiff(freqs: DoubleArray, a: DoubleArray, b: DoubleArray, loHz: Double, hiHz: Double, removeMean: Boolean = true): Double {
            val idx = freqs.indices.filter { freqs[it] in loHz..hiHz }
            if (idx.isEmpty()) return 0.0
            val mean = if (removeMean) idx.sumOf { a[it] - b[it] } / idx.size else 0.0
            return sqrt(idx.sumOf { val d = a[it] - b[it] - mean; d * d } / idx.size)
        }

        fun maxDiff(freqs: DoubleArray, a: DoubleArray, b: DoubleArray, loHz: Double, hiHz: Double, removeMean: Boolean = true): Double {
            val idx = freqs.indices.filter { freqs[it] in loHz..hiHz }
            if (idx.isEmpty()) return 0.0
            val mean = if (removeMean) idx.sumOf { a[it] - b[it] } / idx.size else 0.0
            return idx.maxOf { abs(a[it] - b[it] - mean) }
        }
    }
}
