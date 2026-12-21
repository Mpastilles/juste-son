// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.measure

import android.util.Log
import io.github.mpastilles.justeson.dsp.EqDesignConfig
import io.github.mpastilles.justeson.dsp.FilterType
import io.github.mpastilles.justeson.dsp.FrequencyResponse
import io.github.mpastilles.justeson.dsp.LevelConsistency
import io.github.mpastilles.justeson.dsp.ReliableBand
import io.github.mpastilles.justeson.dsp.RoomAnalysis
import io.github.mpastilles.justeson.dsp.TargetCurve
import kotlin.math.roundToInt

/**
 * Multi-point analysis and EQ calculation: a simple conversion to the dsp module ([RoomAnalysis],
 * tested on the JVM). Car mode: driver and passenger are ordinary points, weighted by
 * the interface. Calculation of a few hundred ms: to be called off the main thread.
 *
 * Sprint 5 (US-16): if all points were corrected by the microphone calibration, the corrected band
 * widens to 20 Hz–20 kHz; a single uncalibrated point brings it back to 40 Hz–5 kHz.
 *
 * Sprint 7: this base band is reduced to the intersection of the reliable bands of the points used
 * (SNR ≥ 20 dB, [PointResult.reliableLowHz]): the EQ does not correct where the measurement is buried in noise
 * (rule and edge cases: [ReliableBand]). The speaker's low cutoff is then applied on top.
 */
class DefaultRoomAnalyzer : RoomAnalyzer {

    override fun analyse(points: List<WeightedPoint>, target: TargetKind, mode: MeasureMode): RoomResult {
        // A point without a detected sweep has no curve; the others remain the user's choice.
        val usable = points.filter { PointIssue.NO_SIGNAL !in it.result.issues && it.weight > 0.0 }
        if (usable.isEmpty()) throw io.github.mpastilles.justeson.AppError(io.github.mpastilles.justeson.AppError.Reason.NO_USABLE_POINT)
        val calibrated = usable.all { it.result.micCalibrated }
        val base = baseConfig(calibrated, usable)
        val band = reliableBand(base, usable)
        val config = ReliableBand.apply(base, band)
        val r = RoomAnalysis.analyse(
            points = usable.map { FrequencyResponse(it.result.freqsHz, it.result.levelDb) },
            weights = usable.map { it.weight },
            // Headphone targets (sprint 5) do not concern a room: default room target.
            target = runCatching { TargetCurve.valueOf(target.name) }.getOrDefault(TargetCurve.ROOM),
            config = config,
        )
        runCatching { Log.i(TAG, bandLog(base, usable, band, r.design.lowCutoffHz, r.design.evalLowHz, r.design.evalHighHz)) }
        // Volume check between points (warning only, does not influence the calculation above).
        val levels = levelCheck(usable)
        runCatching { Log.i(TAG, levelLog(usable, levels)) }
        val profile = r.profile
        return RoomResult(
            freqsHz = r.freqs,
            averageDb = r.averageDb,
            stdDevDb = r.stdDevDb,
            targetDb = r.targetDb,
            correctionDb = r.correctionDb,
            predictedDb = r.predictedDb,
            preampDb = profile.preampDb,
            filters = profile.filters.map {
                FilterInfo(type = typeName(it.type), freqHz = it.freqHz, gainDb = it.gainDb, q = it.q)
            },
            // Useful band: the before/after deviation and the verification are evaluated from the cutoff.
            correctionLowHz = r.design.evalLowHz,
            correctionHighHz = r.design.evalHighHz,
            speakerLowCutoffHz = r.design.lowCutoffHz,
            rmsErrorBeforeDb = r.design.rmsErrorBeforeDb,
            rmsErrorAfterDb = r.design.rmsErrorAfterDb,
            equalizerApoText = profile.toEqualizerApo(),
            micCalibrated = calibrated,
            averageForCorrectionDb = r.averageForCorrectionDb,
            reliableLowHz = config.correctionLowHz,
            reliableHighHz = config.correctionHighHz,
            reliableBandRestricted = noiseLimits(base, band, r.design.lowCutoffHz),
            reliableBandFallback = band.fallback,
            levelWarning = levels.warning,
            maxLevelDeviationDb = levels.maxDeviationDb,
            referenceLevelDb = levels.referenceDb,
            marginDb = io.github.mpastilles.justeson.correction.BandExplanation.worstMargin(usable.map { it.result.snrByFreqDb }, r.freqs.size),
            pointMarginsDb = io.github.mpastilles.justeson.correction.BandExplanation.pointMargins(usable.associate { it.label to it.result.snrByFreqDb }, r.freqs.size),
            // Dips actually inside the corrected band (above the speaker's cutoff), D54.
            gapsHz = band.gaps.filter { it.second >= r.design.evalLowHz && it.first <= r.design.evalHighHz },
            pointGapsHz = usable.filter { it.result.reliableGapsHz.isNotEmpty() }.associate { it.label to it.result.reliableGapsHz },
        )
    }

    /**
     * Volume check of the points used ([LevelConsistency]): [deviationsDb] in the order of the points (NaN if
     * no check), [referenceDb] median of the raw levels (reference of the verification).
     */
    class LevelCheck(val deviationsDb: List<Double>, val maxDeviationDb: Double, val warning: Boolean, val referenceDb: Double)

    companion object {
        private const val TAG = "JusteSon/Measure"

        /** EQ rules: calibrated microphone → 20 Hz–20 kHz, otherwise built-in microphone → 40 Hz–5 kHz. */
        fun designConfig(micCalibrated: Boolean): EqDesignConfig =
            if (micCalibrated) EqDesignConfig() else EqDesignConfig.uncalibratedInternalMic()

        /**
         * True if noise really limits the corrected band: the reliable band is narrower than the base AND,
         * on the bass side, above the speaker's cutoff (otherwise the cutoff sets the limit, and a
         * low SNR below a speaker that does not go that low is not a "too noisy" measurement).
         */
        fun noiseLimits(base: EqDesignConfig, band: ReliableBand.Result, cutoffHz: Double?): Boolean {
            if (band.fallback) return true
            val low = band.lowHz > base.correctionLowHz * 1.01 && (cutoffHz == null || cutoffHz < band.lowHz)
            val high = band.highHz < base.correctionHighHz / 1.01
            return low || high
        }

        /**
         * Base band of the analysis: [designConfig], and with calibration the band allowed by the file of
         * each point ([PointResult.calibrationLowHz], covered range, never narrower than 40 Hz–5 kHz).
         * That way the reliable band only reduces the base because of noise, and the screen only talks about a
         * "too noisy" measurement in that case. Points without a known calibration band: no limit.
         */
        fun baseConfig(micCalibrated: Boolean, usable: List<WeightedPoint>): EqDesignConfig {
            val base = designConfig(micCalibrated)
            if (!micCalibrated) return base
            val known = usable.filter { it.result.calibrationLowHz.isFinite() && it.result.calibrationHighHz.isFinite() }
            if (known.isEmpty()) return base
            val lo = maxOf(base.correctionLowHz, known.maxOf { it.result.calibrationLowHz })
            val hi = minOf(base.correctionHighHz, known.minOf { it.result.calibrationHighHz })
            return if (hi > lo) base.copy(correctionLowHz = lo, correctionHighHz = hi) else base
        }

        /**
         * Band kept for [usable] on the base band of [base]. A point with an unknown band (NaN on both
         * sides: demo, tests, tools) brings no restriction; the real measurement always fills the band
         * (the core 100 Hz–5 kHz if the SNR is lacking at 1 kHz, see [PointResult.reliableLowHz]).
         */
        fun reliableBand(base: EqDesignConfig, usable: List<WeightedPoint>): ReliableBand.Result =
            ReliableBand.intersect(
                base.correctionLowHz, base.correctionHighHz,
                usable.filter { !(it.result.reliableLowHz.isNaN() && it.result.reliableHighHz.isNaN()) }
                    .map { it.result.reliableLowHz to it.result.reliableHighHz },
                gaps = usable.flatMap { it.result.reliableGapsHz },
            )

        /**
         * Deviation of the raw level of each point used from the median of the OTHER points used (same rule as
         * during the measurement, [LevelConsistency]): with only two points, the median of all would halve
         * the deviation. Unknown levels (NaN: demo, tests) ignored.
         */
        fun levelCheck(usable: List<WeightedPoint>): LevelCheck {
            val levels = usable.map { it.result.rawLevelDb }
            val dev = LevelConsistency.deviations(levels)
            return LevelCheck(
                deviationsDb = dev,
                maxDeviationDb = LevelConsistency.maxDeviation(dev),
                warning = dev.any { LevelConsistency.warns(it) },
                referenceDb = LevelConsistency.median(levels),
            )
        }

        /** Log line: raw level and deviation from the median of the others, per point. */
        fun levelLog(usable: List<WeightedPoint>, check: LevelCheck): String {
            fun f(v: Double) = if (v.isNaN()) "?" else String.format(java.util.Locale.ROOT, "%+.1f", v)
            val points = usable.indices.joinToString(" ") { i ->
                "${usable[i].label}=${f(usable[i].result.rawLevelDb)}(écart ${f(check.deviationsDb[i])})"
            }
            return "analyse : niveauxBruts dB [$points] médiane=${f(check.referenceDb)} dB écartMax=${f(check.maxDeviationDb)} dB" +
                (if (check.warning) " AVERTISSEMENT volume (> ${LevelConsistency.MAX_DEVIATION_DB} dB)" else "")
        }

        /** Log line: base band, reliable bands per point, kept band, low cutoff. */
        fun bandLog(
            base: EqDesignConfig, usable: List<WeightedPoint>, band: ReliableBand.Result,
            cutoffHz: Double?, evalLowHz: Double, evalHighHz: Double,
        ): String {
            fun hz(v: Double) = if (v.isNaN()) "?" else v.roundToInt().toString()
            val points = usable.joinToString(" ") { "${it.label}=${hz(it.result.reliableLowHz)}–${hz(it.result.reliableHighHz)}" }
            return "analyse : bandeBase=${hz(base.correctionLowHz)}–${hz(base.correctionHighHz)} Hz " +
                "bandesFiables[$points] bandeRetenue=${hz(band.lowHz)}–${hz(band.highHz)} Hz" +
                (if (noiseLimits(base, band, cutoffHz)) " (limitée par le bruit)" else if (band.restricted) " (bruit sous la coupure : sans effet)" else "") +
                (if (band.fallback) " REPLI 100 Hz–5 kHz (bandes fiables incompatibles)" else "") +
                " coupureBasse=${cutoffHz?.let { hz(it) } ?: "aucune"} bandeCorrigée=${hz(evalLowHz)}–${hz(evalHighHz)} Hz" +
                " creuxEnjambés=${band.gaps.joinToString(",", "[", "]") { "${hz(it.first)}–${hz(it.second)}" }}"
        }
    }

    private fun typeName(t: FilterType) = when (t) {
        FilterType.PEAKING -> "PK"
        FilterType.LOW_SHELF -> "LS"
        FilterType.HIGH_SHELF -> "HS"
    }
}
