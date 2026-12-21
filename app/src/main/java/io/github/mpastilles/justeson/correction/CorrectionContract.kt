// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.correction

import io.github.mpastilles.justeson.dsp.DpEqSettings
import io.github.mpastilles.justeson.dsp.EqProfile
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.TargetKind
import io.github.mpastilles.justeson.measure.WeightedPoint

/*
 * Sprint 3 contract (applying and tuning the correction), shared between the interface and the engine.
 * A single correction saved in sprint 3; profiles per device come in sprint 4.
 */

/** The saved correction: profile (computed or edited), settings and curves for display. */
data class Correction(
    /** Filters and preamp. After manual editing, it is the edited profile. */
    val profile: EqProfile,
    /** Intensity 0..1 (0–100 % slider). */
    val intensity: Double = 1.0,
    /** Correction applied to all the phone's sound. */
    val active: Boolean = true,
    val target: TargetKind,
    val mode: MeasureMode,
    /** Curves of the original measurement, on the same grid (1/48 octave). */
    val freqsHz: DoubleArray,
    /** Average measured without correction, smoothed 1/6 octave, normalized. */
    val measuredDb: DoubleArray,
    val targetDb: DoubleArray,
    val correctionLowHz: Double,
    val correctionHighHz: Double,
    /** Deviation from the target before correction (dB rms in the corrected band), original measurement. */
    val rmsErrorBeforeDb: Double,
    /** Profile modified by hand after the calculation. */
    val edited: Boolean = false,
    /** Measured audio output (Bluetooth name), or null. */
    val outputName: String?,
    val createdAtMs: Long,
    /** Added in sprint 3 (interface): profile from the calculation, for "Restore the original calculation". null = old file. */
    val originalProfile: EqProfile? = null,
    /** Added in sprint 3 (interface): number of points of the original measurement (0 = unknown), reused by the verification. */
    val pointCount: Int = 0,
    /**
     * Added in sprint 7 (D35): exact input curve of the calculation, on [freqsHz], to recalculate towards another
     * target ([CorrectionRetarget]). Room / car: average smoothed for the correction (1/12 octave below
     * 300 Hz, 1/3 above), normalized. Import: unsmoothed measurement (0 dB at 1 kHz). null = old file.
     */
    val designInputDb: DoubleArray? = null,
    /** Added in sprint 7 (D35): standard deviation between points (room / car), on [freqsHz]; null = unknown. */
    val stdDevDb: DoubleArray? = null,
    /**
     * Added in sprint 7: band given to the calculation (room / car), before the low cutoff: base band ∩ reliable
     * bands of the points ([io.github.mpastilles.justeson.measure.RoomResult.reliableLowHz]). Reused by
     * [CorrectionRetarget] so that a change of target does not reopen a band where the measurement was buried in
     * noise. null = unknown (old file, import, demo): base band, as before.
     */
    val reliableLowHz: Double? = null,
    val reliableHighHz: Double? = null,
    /** Added in sprint 7: measurement made with a calibrated microphone (room / car). null = old file (deduced from the band). */
    val micCalibrated: Boolean? = null,
    /**
     * Added in sprint 7: reference level of the original measurement, median of the raw levels of the points
     * ([io.github.mpastilles.justeson.measure.RoomResult.referenceLevelDb], dB, before normalization). Used for the
     * volume check of the verification ([VolumeCheck]). null = unknown (old file, import, demo):
     * no check.
     */
    val referenceLevelDb: Double? = null,
    /**
     * Added in sprint 7 (D51): smallest margin of the points over the background noise, on [freqsHz], dB
     * ([BandExplanation.worstMargin]): "corrected band" chart only. null = old file, import, demo: no chart.
     */
    val marginDb: DoubleArray? = null,
    /**
     * Added in sprint 7 (D52): weight of each point of the original measurement, by position name
     * ([io.github.mpastilles.justeson.flow.PointWeights]); taken back by the verification measurement. null = old file,
     * import, demo: default weights.
     */
    val pointWeights: Map<String, Double>? = null,
    /**
     * Added in sprint 7 (D53): margin of each point over the noise, by position name, on [freqsHz]: shows which point
     * limits the band. null = old file, import, demo.
     */
    val pointMarginsDb: Map<String, DoubleArray>? = null,
    /**
     * Added in sprint 7 (D54): dips of the sound crossed by the corrected band, Hz: held flat by the EQ, also when the
     * target changes ([CorrectionRetarget]). null = none, or old file.
     */
    val gapsHz: List<Pair<Double, Double>>? = null,
    /** Added in sprint 7 (D54): dips crossed by each point, by position name. null = none, or old file. */
    val pointGapsHz: Map<String, List<Pair<Double, Double>>>? = null,
)

/** Saving of the correction (private file of the app). Implementation: interface. */
interface CorrectionStore {
    fun load(): Correction?
    fun save(correction: Correction)
    fun clear()
}

/**
 * Application of the correction to all sound (DynamicsProcessing on session 0).
 * Implementation: acoustic engine, in `eq/EqEngine` (replaces the test EQ of sprint 1).
 * To be called on the main thread.
 */
interface CorrectionPlayer {
    /** Applies [settings] (null = no correction). Updates the effect in place, without interruption. */
    fun apply(settings: DpEqSettings?)

    /**
     * Bypasses the correction without losing it: before / after button, and during every calibration
     * measurement (the measurement must see the speaker without correction). The verification
     * measurement, for its part, is made with the correction active.
     */
    fun setBypass(bypass: Boolean)

    val bypassed: Boolean
}

/** Result of the verification measurement (correction active) compared with the original measurement. */
data class VerificationResult(
    val freqsHz: DoubleArray,
    /** Average measured with the correction active, smoothed 1/6 octave, normalized. */
    val correctedDb: DoubleArray,
    /** Curves of the original measurement, to overlay before / target / after. */
    val originalDb: DoubleArray,
    val targetDb: DoubleArray,
    /** Deviation from the target in the corrected band (dB rms): original measurement, expected, measured corrected. */
    val rmsErrorBeforeDb: Double,
    val rmsErrorPredictedDb: Double,
    val rmsErrorAfterDb: Double,
    /** True if the verification is closer to the target than the original measurement. */
    val improved: Boolean,
    /** Explanation in French, ready to display. */
    val message: String,
    /**
     * Added in sprint 7: volume deviation of the verification from the original measurement, correction removed (dB, signed:
     * > 0 louder), see [VolumeCheck]. NaN = no check (reference or levels unknown).
     * [volumeWarning]: |deviation| > 3 dB. Influences no other field.
     */
    val volumeDeviationDb: Double = Double.NaN,
    val volumeWarning: Boolean = false,
)

/** Analysis of the verification measurement. Implementation: acoustic engine. */
interface VerificationAnalyzer {
    fun verify(correction: Correction, points: List<WeightedPoint>): VerificationResult
}
