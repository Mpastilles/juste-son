// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.correction

import io.github.mpastilles.justeson.dsp.EqProfile
import io.github.mpastilles.justeson.dsp.FrequencyResponse
import io.github.mpastilles.justeson.dsp.HeadphoneEqResult
import io.github.mpastilles.justeson.dsp.HeadphoneTarget
import io.github.mpastilles.justeson.dsp.ImportResult
import io.github.mpastilles.justeson.dsp.LogGrid
import io.github.mpastilles.justeson.dsp.Smoothing
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.TargetKind

/**
 * Imported device profile (sprint 5): builds the [Correction] to save, without Android.
 * mode = [MeasureMode.IMPORT], corrected band 20 Hz–20 kHz, curves on the 1/48-octave grid.
 */
object ImportedCorrection {

    /** Target of the correction for a headphone target. */
    fun targetKind(t: HeadphoneTarget): TargetKind = when (t) {
        HeadphoneTarget.HARMAN_IN_EAR_2019 -> TargetKind.HARMAN_IN_EAR_2019
        HeadphoneTarget.HARMAN_IN_EAR_2019_NO_BASS -> TargetKind.HARMAN_IN_EAR_2019_NO_BASS
        HeadphoneTarget.HARMAN_OVER_EAR_2018 -> TargetKind.HARMAN_OVER_EAR_2018
        HeadphoneTarget.HARMAN_OVER_EAR_2018_NO_BASS -> TargetKind.HARMAN_OVER_EAR_2018_NO_BASS
        HeadphoneTarget.DIFFUSE_FIELD -> TargetKind.DIFFUSE_FIELD
        HeadphoneTarget.FLAT -> TargetKind.FLAT
    }

    /** Headphone target of a [TargetKind], or null for room / car targets. */
    fun headphoneTarget(k: TargetKind): HeadphoneTarget? = when (k) {
        TargetKind.HARMAN_IN_EAR_2019 -> HeadphoneTarget.HARMAN_IN_EAR_2019
        TargetKind.HARMAN_IN_EAR_2019_NO_BASS -> HeadphoneTarget.HARMAN_IN_EAR_2019_NO_BASS
        TargetKind.HARMAN_OVER_EAR_2018 -> HeadphoneTarget.HARMAN_OVER_EAR_2018
        TargetKind.HARMAN_OVER_EAR_2018_NO_BASS -> HeadphoneTarget.HARMAN_OVER_EAR_2018_NO_BASS
        TargetKind.DIFFUSE_FIELD -> HeadphoneTarget.DIFFUSE_FIELD
        TargetKind.FLAT -> HeadphoneTarget.FLAT
        TargetKind.ROOM, TargetKind.CAR -> null
    }

    /**
     * Correction computed from an imported measurement. The measured curve is smoothed at 1/6 octave
     * for display (like room measurements); the target is that of the calculation, aligned on the measurement.
     */
    fun fromDesign(result: HeadphoneEqResult, target: HeadphoneTarget, nowMs: Long, outputName: String? = null): Correction {
        val measured = Smoothing.forDisplay(FrequencyResponse(result.freqs, result.measuredDb)).db
        return Correction(
            profile = result.profile,
            target = targetKind(target),
            mode = MeasureMode.IMPORT,
            freqsHz = result.freqs.copyOf(),
            measuredDb = measured,
            targetDb = result.targetDb.copyOf(),
            // Range the imported measurement covers (whole grid for a complete file, as before).
            correctionLowHz = result.coveredLowHz,
            correctionHighHz = result.coveredHighHz,
            rmsErrorBeforeDb = result.rmsErrorBeforeDb,
            outputName = outputName,
            createdAtMs = nowMs,
            originalProfile = result.profile,
            pointCount = 0,
            // Unsmoothed measurement: exact input of the calculation, to change target later (D35).
            designInputDb = result.measuredDb.copyOf(),
        )
    }

    /**
     * Correction from an already computed profile (ParametricEQ.txt): no measurement, measurement and
     * target curves at zero, target [TargetKind.FLAT] by convention (the real target is not known).
     */
    fun fromProfile(imported: ImportResult.Profile, nowMs: Long, outputName: String? = null): Correction =
        fromProfile(imported.profile, nowMs, outputName)

    fun fromProfile(profile: EqProfile, nowMs: Long, outputName: String? = null): Correction {
        val grid = LogGrid.create()
        return Correction(
            profile = profile,
            target = TargetKind.FLAT,
            mode = MeasureMode.IMPORT,
            freqsHz = grid,
            measuredDb = DoubleArray(grid.size),
            targetDb = DoubleArray(grid.size),
            correctionLowHz = grid.first(),
            correctionHighHz = grid.last(),
            rmsErrorBeforeDb = 0.0,
            outputName = outputName,
            createdAtMs = nowMs,
            originalProfile = profile,
            pointCount = 0,
        )
    }
}
