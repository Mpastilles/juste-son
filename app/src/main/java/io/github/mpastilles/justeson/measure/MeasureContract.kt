// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.measure

/*
 * Sprint 2 contract (measuring a speaker), shared between the interface and the acoustic engine.
 * All Listener callbacks arrive on the main thread.
 */

/** Measurement mode: room (5 to 9 points around the head) or car (driver + passenger). */
/** IMPORT: response imported from a file (earbuds, headphones), not measured by the app (sprint 5). */
enum class MeasureMode { ROOM, CAR, IMPORT }

/** Target curve of the correction. */
enum class TargetKind {
    ROOM, FLAT, CAR,
    // Targets for earbuds and headphones (sprint 5), on a coupler measurement with pinna.
    HARMAN_IN_EAR_2019, HARMAN_IN_EAR_2019_NO_BASS, HARMAN_OVER_EAR_2018, HARMAN_OVER_EAR_2018_NO_BASS, DIFFUSE_FIELD,
}

/**
 * Settings of a one-point measurement. Default level −18 dBFS peak (sprint 1 review). [sweepsPerPoint]: 3 by default,
 * 4 after a point with little SNR margin ([io.github.mpastilles.justeson.dsp.SweepCount], D47).
 */
data class PointConfig(
    val sweepPeakDbfs: Double = -18.0,
    val sweepDurationS: Double = 6.0,
    val sweepsPerPoint: Int = io.github.mpastilles.justeson.dsp.SweepCount.NORMAL,
)

/** Measurement of one point: 2 s of background noise, then the sweeps, then analysis (US-04). */
interface PointMeasurer {
    /** Starts the measurement. Does nothing if a measurement is already running. */
    fun start(config: PointConfig, listener: Listener)

    /** Cuts the sound immediately and gives up (Stop button). No callback follows. */
    fun stop()

    interface Listener {
        /** [progress] from 0 to 1 within the current step. */
        fun onStep(step: Step, progress: Float)
        fun onResult(result: PointResult)
        fun onError(message: String)
    }

    enum class Step { PREPARING, NOISE_FLOOR, SWEEP, ANALYSING }
}

/** Reason why a point must be measured again. */
enum class PointIssue {
    /** Peak captured above −3 dBFS: lower the volume. */
    CLIPPING,
    /** Response not far enough above the noise: per-frequency SNR < 20 dB somewhere over 100 Hz–5 kHz. */
    LOW_SNR,
    /** The sweeps of a single point differ too much: stray noise or movement. */
    SWEEPS_MISMATCH,
    /** The background noise changed between before and after: moving microphone gain or outside noise. */
    GAIN_MOVED,
    /** No sweep detected in the recording: speaker off or volume at zero. */
    NO_SIGNAL,
}

data class PointResult(
    /** The point is usable (no [issues]). */
    val ok: Boolean,
    val issues: List<PointIssue>,
    /** Explanation in French, ready to display (empty if ok). */
    val message: String,
    /** Frequency grid (Hz), 1/48 octave from 20 Hz to 20 kHz. */
    val freqsHz: DoubleArray,
    /** Response of the point in dB, unsmoothed, normalized to 0 dB over 500 Hz–2 kHz. */
    val levelDb: DoubleArray,
    /** Minimum per-frequency SNR over 100 Hz–5 kHz, after deconvolution, smoothed 1/6 octave, dB. */
    val snrDb: Double,
    /** Captured sample peak, dBFS. */
    val peakDbfs: Double,
    /**
     * Largest deviation between the sweeps (dB) over 100 Hz–5 kHz where the SNR is enough, curves smoothed as for
     * the EQ calculation (1/12 octave below 300 Hz, 1/3 above).
     */
    val sweepMismatchDb: Double,
    /** Latency of the chain (Bluetooth included), ms. */
    val latencyMs: Double,
    /** Estimated clock drift between playback and capture, ppm. */
    val clockDriftPpm: Double,
    /** Added in sprint 5 (engine): response corrected by the imported microphone calibration (US-16). */
    val micCalibrated: Boolean = false,
    /**
     * Added in sprint 7: reliable band of the point, continuous band around 1 kHz where the per-frequency SNR (smoothed
     * 1/6 octave) reaches 20 dB, Hz. The correction only applies in the intersection of the reliable bands
     * of the points ([io.github.mpastilles.justeson.dsp.ReliableBand]). If the SNR is lacking even at 1 kHz, the measurement
     * fills the core 100 Hz–5 kHz (only band guaranteed by LOW_SNR). NaN = unknown (demo data,
     * tests): no restriction.
     */
    val reliableLowHz: Double = Double.NaN,
    val reliableHighHz: Double = Double.NaN,
    /**
     * Band allowed by this point's microphone calibration ([io.github.mpastilles.justeson.dsp.MicCalibrationBand],
     * limited to the file's range), Hz; NaN = no calibration or unknown. Serves as the base band of
     * the room analysis, so as not to present a limit due to the calibration as "too noisy".
     */
    val calibrationLowHz: Double = Double.NaN,
    val calibrationHighHz: Double = Double.NaN,
    /**
     * Added for translation: the figures behind [message], to write it in the app's language
     * ([io.github.mpastilles.justeson.UiMessages.point]). null = no data (demo, tests): [message] is shown.
     */
    val messageArgs: io.github.mpastilles.justeson.dsp.PointMessageArgs? = null,
    /**
     * Added in sprint 7: captured raw level, 500 Hz–2 kHz average of the response BEFORE normalization and BEFORE the
     * microphone calibration (dB, [io.github.mpastilles.justeson.dsp.PointAnalysis.rawLevelDb]). Only used for
     * the volume change warning ([io.github.mpastilles.justeson.dsp.LevelConsistency]), never for the
     * calculation. NaN = unknown (demo, tests, no signal): no check.
     */
    val rawLevelDb: Double = Double.NaN,
    /**
     * Added in sprint 7 (D47): minimum SNR of ONE sweep over 100 Hz–5 kHz ([io.github.mpastilles.justeson.dsp.PointAnalysis.sweepSnrDb]),
     * chooses the number of sweeps of the next point. NaN = unknown (no signal, demo, tests).
     */
    val sweepSnrDb: Double = Double.NaN,
    /**
     * Added in sprint 7 (D51): margin over the background noise per frequency, on [freqsHz] (SNR smoothed 1/6 octave,
     * [io.github.mpastilles.justeson.dsp.PointAnalysis.snrByFreqDb]): the reliable band is where it reaches 20 dB.
     * Shown on the "corrected band" chart, never used by the calculation. null = unknown (no signal, demo, tests).
     */
    val snrByFreqDb: DoubleArray? = null,
    /**
     * Added in sprint 7 (D54): dips of the sound crossed by the reliable band
     * ([io.github.mpastilles.justeson.dsp.PointAnalysis.reliableGapsHz]), Hz: room cancellation at this seat, not
     * corrected. Empty = none or unknown.
     */
    val reliableGapsHz: List<Pair<Double, Double>> = emptyList(),
)

/** A measured point and its weight (2 for the main seat, for example). */
data class WeightedPoint(val label: String, val result: PointResult, val weight: Double = 1.0)

/** A filter of the computed EQ, for display and editing. */
data class FilterInfo(val type: String, val freqHz: Double, val gainDb: Double, val q: Double)

/** Result of the analysis of all points (US-05, US-07). All curves on [freqsHz]. */
data class RoomResult(
    val freqsHz: DoubleArray,
    /** Weighted energy average of the points, smoothed 1/6 octave, normalized. */
    val averageDb: DoubleArray,
    /** Standard deviation between points at each frequency (deviation area), dB. */
    val stdDevDb: DoubleArray,
    val targetDb: DoubleArray,
    /** Response of the computed EQ's filters, WITHOUT the preamp (global gain given separately in [preampDb]). */
    val correctionDb: DoubleArray,
    /** Expected result: average + correction (without preamp, to compare with the target). */
    val predictedDb: DoubleArray,
    val preampDb: Double,
    val filters: List<FilterInfo>,
    /**
     * Useful band, where the correction applies and where the deviation is evaluated: 40 Hz–5 kHz without microphone
     * calibration (20 Hz–20 kHz with), reduced to the reliable band of the measurement ([reliableLowHz]–[reliableHighHz]),
     * then raised to the speaker's low cutoff if it is above.
     */
    val correctionLowHz: Double,
    val correctionHighHz: Double,
    /** Detected low cutoff of the speaker (−10 dB), or null. */
    val speakerLowCutoffHz: Double?,
    val rmsErrorBeforeDb: Double,
    val rmsErrorAfterDb: Double,
    /** Profile in Equalizer APO format. */
    val equalizerApoText: String,
    /**
     * Added in sprint 5 (engine): all points were corrected by a microphone calibration; the corrected
     * band is then 20 Hz–20 kHz. False: uncalibrated microphone, limited band (40 Hz–5 kHz).
     */
    val micCalibrated: Boolean = false,
    /**
     * Added in sprint 7 (D35): average smoothed for the calculation (1/12 octave below 300 Hz, 1/3 above), normalized,
     * exact input of the EQ; saved with the profile to be able to change target without a new measurement.
     */
    val averageForCorrectionDb: DoubleArray? = null,
    /**
     * Added in sprint 7: band given to the EQ calculation, BEFORE the speaker's low cutoff: base band
     * (calibrated microphone or not) ∩ reliable bands of the points ([io.github.mpastilles.justeson.dsp.ReliableBand]).
     * NaN = unknown (demo). [correctionLowHz] is its maximum with the low cutoff.
     */
    val reliableLowHz: Double = Double.NaN,
    val reliableHighHz: Double = Double.NaN,
    /** Added in sprint 7: the band was reduced by a too noisy measurement (narrower than the base band). */
    val reliableBandRestricted: Boolean = false,
    /** Added in sprint 7: incompatible reliable bands (intersection < 1 octave): fallback to 100 Hz–5 kHz. */
    val reliableBandFallback: Boolean = false,
    /**
     * Added in sprint 7: volume check between the points used ([io.github.mpastilles.justeson.dsp.LevelConsistency],
     * deviation of each point from the median of the others). [levelWarning]: at least one point deviates by more than 3 dB;
     * [maxLevelDeviationDb]: largest signed deviation (NaN if no check). Does not influence the calculation.
     */
    val levelWarning: Boolean = false,
    val maxLevelDeviationDb: Double = Double.NaN,
    /**
     * Added in sprint 7: reference level of the measurement, median of the raw levels of the points used (dB);
     * saved with the correction to check the volume of the verification. NaN = unknown (demo, tests).
     */
    val referenceLevelDb: Double = Double.NaN,
    /**
     * Added in sprint 7 (D51): smallest margin over the background noise of the points used, per frequency
     * ([io.github.mpastilles.justeson.correction.BandExplanation.worstMargin]), for the "corrected band" chart.
     * null = unknown (demo, tests).
     */
    val marginDb: DoubleArray? = null,
    /** Added in sprint 7 (D53): margin of each point used, by position name, bounded like [marginDb]; null = unknown. */
    val pointMarginsDb: Map<String, DoubleArray>? = null,
    /** Added in sprint 7 (D54): dips of the sound crossed by the corrected band, all points together, Hz; not corrected. */
    val gapsHz: List<Pair<Double, Double>> = emptyList(),
    /** Added in sprint 7 (D54): dips crossed by each point, by position name (which seat has the cancellation). */
    val pointGapsHz: Map<String, List<Pair<Double, Double>>> = emptyMap(),
)

/** Multi-point analysis and EQ calculation. Implementation: acoustic engine. */
interface RoomAnalyzer {
    fun analyse(points: List<WeightedPoint>, target: TargetKind, mode: MeasureMode): RoomResult
}
