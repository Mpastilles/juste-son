// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

/** Target curve (decision D13). */
enum class TargetCurve { ROOM, FLAT, CAR }

/** Result of the multi-point analysis (US-05, US-07). All curves on [freqs]. */
class RoomAnalysisResult(
    val freqs: DoubleArray,
    /** Weighted energy average, smoothed 1/6 octave, normalized 500 Hz–2 kHz. */
    val averageDb: DoubleArray,
    /** Average smoothed for the calculation (1/12 octave below 300 Hz, 1/3 above), normalized. */
    val averageForCorrectionDb: DoubleArray,
    /** Standard deviation between points (curves smoothed 1/6 octave), dB. */
    val stdDevDb: DoubleArray,
    val targetDb: DoubleArray,
    /** Response of the filters alone, without the preamp (a simple overall gain). */
    val correctionDb: DoubleArray,
    /** Expected result: average + correction (without preamp). */
    val predictedDb: DoubleArray,
    val design: EqDesignResult,
    val config: EqDesignConfig,
) {
    val profile: EqProfile get() = design.profile
}

/**
 * Analysis of several points (spec, calculation chain steps 4 to 7, and EQ correction module).
 * Car mode: driver and passenger are ordinary points, weighted by the caller.
 */
object RoomAnalysis {

    fun target(kind: TargetCurve, grid: DoubleArray): FrequencyResponse = when (kind) {
        TargetCurve.ROOM -> TargetCurves.room(grid)
        TargetCurve.FLAT -> TargetCurves.flat(grid)
        TargetCurve.CAR -> TargetCurves.car(grid)
    }.normalized()

    /**
     * @param points responses of the points (unsmoothed, same grid), normalized or not.
     * @param weights weight of each point (2 for the main seat, for example).
     * @param config EQ rules; by default built-in microphone without calibration (40 Hz–5 kHz).
     */
    fun analyse(
        points: List<FrequencyResponse>,
        weights: List<Double> = List(points.size) { 1.0 },
        target: TargetCurve = TargetCurve.ROOM,
        config: EqDesignConfig = EqDesignConfig.uncalibratedInternalMic(),
    ): RoomAnalysisResult {
        require(points.isNotEmpty()) { "au moins un point de mesure" }
        // Each point brought to 0 dB over 500 Hz–2 kHz: the distance to the speaker does not count.
        val normalized = points.map { it.normalized() }
        val freqs = normalized[0].freqs
        val mean = SpatialAverage.average(normalized, weights).mean
        val display = Smoothing.forDisplay(mean).normalized()
        val forCorrection = Smoothing.forCorrection(mean).normalized()
        val std = SpatialAverage.average(normalized.map { Smoothing.forDisplay(it) }, weights).stdDevDb
        val tgt = target(target, freqs)
        val design = EqDesigner(config).design(forCorrection, tgt, std)
        val correction = design.profile.filtersResponseDb(freqs)
        val predicted = DoubleArray(freqs.size) { display.db[it] + correction[it] }
        return RoomAnalysisResult(
            freqs = freqs,
            averageDb = display.db,
            averageForCorrectionDb = forCorrection.db,
            stdDevDb = std,
            targetDb = tgt.db,
            correctionDb = correction,
            predictedDb = predicted,
            design = design,
            config = config,
        )
    }
}
