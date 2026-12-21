// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.correction

import io.github.mpastilles.justeson.devices.DeviceCategory
import io.github.mpastilles.justeson.dsp.DefaultHeadphoneEqDesign
import io.github.mpastilles.justeson.dsp.EqDesignConfig
import io.github.mpastilles.justeson.dsp.EqDesigner
import io.github.mpastilles.justeson.dsp.EqProfile
import io.github.mpastilles.justeson.dsp.FrequencyResponse
import io.github.mpastilles.justeson.dsp.HeadphoneEqSettings
import io.github.mpastilles.justeson.dsp.LogGrid
import io.github.mpastilles.justeson.dsp.RoomAnalysis
import io.github.mpastilles.justeson.dsp.Smoothing
import io.github.mpastilles.justeson.dsp.TargetCurve
import io.github.mpastilles.justeson.imports.ImportLogic
import io.github.mpastilles.justeson.measure.DefaultRoomAnalyzer
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.TargetKind
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Change of the target sound of a saved profile (D35), without a new measurement: pure calculation, without Android,
 * a few hundred ms (off the main thread).
 *
 * The calculation is redone as originally, from the saved input curve ([Correction.designInputDb]):
 * - room / car: [EqDesigner] with the settings of [DefaultRoomAnalyzer] (calibrated microphone or not, saved reliable
 *   band; old profiles: calibrated microphone deduced from the saved band), same smoothed average, same
 *   standard deviation between points, hence same detected low cutoff;
 * - import with a measurement: [DefaultHeadphoneEqDesign] on the unsmoothed measurement.
 * Profiles saved before sprint 7 (without input curve): the display curve (smoothed 1/6 octave)
 * serves as the source, re-smoothed as for the calculation; the result is close, not identical ([Result.exactInput]).
 */
object CorrectionRetarget {

    /** Top of the band beyond which the room measurement was made with a calibrated microphone (20 kHz, otherwise 5 kHz). */
    private const val UNCALIBRATED_HIGH_HZ = 5_000.0

    private val roomTargets = listOf(TargetKind.ROOM, TargetKind.CAR, TargetKind.FLAT)
    private val headphoneTargets = listOf(
        TargetKind.HARMAN_IN_EAR_2019, TargetKind.HARMAN_IN_EAR_2019_NO_BASS,
        TargetKind.HARMAN_OVER_EAR_2018, TargetKind.HARMAN_OVER_EAR_2018_NO_BASS,
        TargetKind.DIFFUSE_FIELD, TargetKind.FLAT,
    )

    sealed class Outcome
    /** New computed correction. */
    class Result(
        val correction: Correction,
        /** Deviation from the target (dB rms, band evaluated by the calculation) before and after correction. */
        val rmsBeforeDb: Double,
        val rmsAfterDb: Double,
        /** Expected curve: displayed measurement + filters (without preamp), on [Correction.freqsHz]. */
        val predictedDb: DoubleArray,
        /** True if the exact input curve of the original calculation was saved. */
        val exactInput: Boolean,
    ) : Outcome()
    /** Ready-made imported profile (ParametricEQ): no measurement, nothing to recalculate. */
    object NoMeasurement : Outcome()
    /** Target unrelated to the measurement (headphone target for a room, or the reverse). */
    object UnsupportedTarget : Outcome()

    /** True if the profile has a saved measurement (everything except an imported ParametricEQ). */
    fun canRetarget(c: Correction): Boolean = !ImportLogic.isProfileOnly(c)

    /** Possible targets for this profile, those matching the device type first; empty if not recalculable. */
    fun targetsFor(c: Correction, category: DeviceCategory?): List<TargetKind> {
        if (!canRetarget(c)) return emptyList()
        return if (c.mode == MeasureMode.IMPORT) {
            if (category == DeviceCategory.HEADPHONES) listOf(
                TargetKind.HARMAN_OVER_EAR_2018, TargetKind.HARMAN_OVER_EAR_2018_NO_BASS,
                TargetKind.HARMAN_IN_EAR_2019, TargetKind.HARMAN_IN_EAR_2019_NO_BASS,
                TargetKind.DIFFUSE_FIELD, TargetKind.FLAT,
            ) else headphoneTargets
        } else {
            if (category == DeviceCategory.CAR) listOf(TargetKind.CAR, TargetKind.ROOM, TargetKind.FLAT) else roomTargets
        }
    }

    /** Recalculates [c] towards [target]. Keeps intensity, enabling, date, number of points and output; edited = false. */
    fun retarget(c: Correction, target: TargetKind): Outcome {
        if (!canRetarget(c)) return NoMeasurement
        return if (c.mode == MeasureMode.IMPORT) headphone(c, target) else room(c, target)
    }

    /** Input of the room calculation: exact if saved, otherwise the display curve re-smoothed as for the calculation. */
    private fun roomInput(c: Correction): Pair<DoubleArray, Boolean> =
        c.designInputDb?.takeIf { it.size == c.freqsHz.size }?.let { it to true }
            ?: (Smoothing.forCorrection(FrequencyResponse(c.freqsHz, c.measuredDb)).normalized().db to false)

    private fun headphoneInput(c: Correction): Pair<DoubleArray, Boolean> =
        c.designInputDb?.takeIf { it.size == c.freqsHz.size }?.let { it to true } ?: (c.measuredDb to false)

    /**
     * Measurement made with a calibrated microphone: stored since sprint 7 ([Correction.micCalibrated]). Old file: deduced
     * from the saved band (without reliable band restriction at the time, it went up to 20 kHz if calibrated).
     */
    private fun calibrated(c: Correction) = c.micCalibrated ?: (c.correctionHighHz > UNCALIBRATED_HIGH_HZ + 1.0)

    /**
     * Rules of the original calculation: base band (calibrated microphone or not) reduced to the saved reliable band, so as
     * not to reopen a band where the measurement was buried in noise. Without a saved band (old file) or
     * with an inconsistent band: base band, as before.
     */
    internal fun roomConfig(c: Correction): EqDesignConfig {
        val base = DefaultRoomAnalyzer.designConfig(calibrated(c))
        val lo = c.reliableLowHz ?: return base
        val hi = c.reliableHighHz ?: return base
        if (!(lo > 0 && hi > lo && hi < base.sampleRate / 2.0)) return base
        // Dips crossed (D54) stay held flat whatever the target.
        return base.copy(correctionLowHz = lo, correctionHighHz = hi, excludedHz = c.gapsHz.orEmpty())
    }

    private fun room(c: Correction, target: TargetKind): Outcome {
        if (target !in roomTargets) return UnsupportedTarget
        val freqs = c.freqsHz
        val (input, exact) = roomInput(c)
        val std = c.stdDevDb?.takeIf { it.size == freqs.size }
        val tgt = RoomAnalysis.target(TargetCurve.valueOf(target.name), freqs)
        val design = EqDesigner(roomConfig(c)).design(FrequencyResponse(freqs, input), tgt, std)
        val profile = design.profile
        val filters = profile.filtersResponseDb(freqs)
        val n = c.copy(
            profile = profile, originalProfile = profile, edited = false, target = target,
            targetDb = tgt.db,
            correctionLowHz = design.evalLowHz, correctionHighHz = design.evalHighHz, micCalibrated = calibrated(c),
            rmsErrorBeforeDb = design.rmsErrorBeforeDb,
        )
        return Result(n, design.rmsErrorBeforeDb, design.rmsErrorAfterDb,
            DoubleArray(freqs.size) { c.measuredDb[it] + filters[it] }, exact)
    }

    private fun headphone(c: Correction, target: TargetKind): Outcome {
        val ht = ImportedCorrection.headphoneTarget(target)
        if (ht == null || target !in headphoneTargets) return UnsupportedTarget
        val (input, exact) = headphoneInput(c)
        // Same covered range as the import (older profiles: the whole grid).
        val r = DefaultHeadphoneEqDesign().design(FrequencyResponse(c.freqsHz, input), ht, c.correctionLowHz, c.correctionHighHz)
        // Curves on the 1/48-octave grid of the calculation (that of imported profiles).
        val sameGrid = r.freqs.size == c.freqsHz.size
        val filters = r.profile.filtersResponseDb(c.freqsHz)
        val n = c.copy(
            profile = r.profile, originalProfile = r.profile, edited = false, target = target,
            targetDb = if (sameGrid) r.targetDb.copyOf() else FrequencyResponse(r.freqs, r.targetDb).resample(c.freqsHz).db,
            correctionLowHz = r.coveredLowHz, correctionHighHz = r.coveredHighHz,
            rmsErrorBeforeDb = r.rmsErrorBeforeDb,
        )
        return Result(n, r.rmsErrorBeforeDb, r.rmsErrorAfterDb,
            DoubleArray(c.freqsHz.size) { c.measuredDb[it] + filters[it] }, exact)
    }

    /**
     * Deviation from the target (dB rms after removing the mean deviation) before and after the profile [profile] — by default that
     * of [c] at its intensity —, evaluated like the calculation: same input curve, same band, same frequencies
     * excluded (standard deviation between points > 6 dB; treble above 10 kHz for headphones). For a profile just
     * computed at 100 %, equal to the figures of the calculation. null if the profile has no measurement.
     */
    fun rmsErrors(c: Correction, profile: EqProfile = c.profile.withIntensity(c.intensity)): Pair<Double, Double>? {
        if (!canRetarget(c)) return null
        val freqs = c.freqsHz
        val err: DoubleArray
        val mask: BooleanArray
        if (c.mode == MeasureMode.IMPORT) {
            val hp = DefaultHeadphoneEqDesign()
            val s = HeadphoneEqSettings()
            val ht = ImportedCorrection.headphoneTarget(c.target) ?: return null
            val grid = LogGrid.create()
            if (grid.size != freqs.size) return null
            val m = hp.smooth(FrequencyResponse(freqs, headphoneInput(c).first))
            val t = hp.smooth(io.github.mpastilles.justeson.dsp.HeadphoneTargets.response(ht, grid))
            err = DoubleArray(freqs.size) { t.db[it] - m.db[it] }
            mask = BooleanArray(freqs.size) { freqs[it] in c.correctionLowHz..c.correctionHighHz && freqs[it] <= s.trebleWeightAboveHz }
        } else {
            val tgt = RoomAnalysis.target(runCatching { TargetCurve.valueOf(c.target.name) }.getOrDefault(TargetCurve.ROOM), freqs)
            val input = roomInput(c).first
            val std = c.stdDevDb?.takeIf { it.size == freqs.size }
            val limit = DefaultRoomAnalyzer.designConfig(calibrated(c)).stdDevLimitDb
            err = DoubleArray(freqs.size) { tgt.db[it] - input[it] }
            mask = BooleanArray(freqs.size) {
                freqs[it] in c.correctionLowHz..c.correctionHighHz && (std == null || std[it] <= limit)
            }
        }
        val fr = profile.filtersResponseDb(freqs)
        return rms(mask) { err[it] } to rms(mask) { err[it] - fr[it] }
    }

    private fun rms(mask: BooleanArray, e: (Int) -> Double): Double {
        val idx = mask.indices.filter { mask[it] }
        if (idx.isEmpty()) return 0.0
        val mean = idx.sumOf { e(it) } / idx.size
        return sqrt(idx.sumOf { val v = e(it) - mean; v * v } / idx.size)
    }

    /** Rms deviation between two profiles on a grid (test and log tool). */
    fun profileDistanceDb(a: EqProfile, b: EqProfile, freqs: DoubleArray, loHz: Double, hiHz: Double): Double {
        val idx = freqs.indices.filter { freqs[it] in loHz..hiHz }
        if (idx.isEmpty()) return 0.0
        return sqrt(idx.sumOf { val d = a.filtersResponseDb(freqs[it]) - b.filtersResponseDb(freqs[it]); d * d } / idx.size)
            .let { if (abs(it) < 1e-12) 0.0 else it }
    }
}
