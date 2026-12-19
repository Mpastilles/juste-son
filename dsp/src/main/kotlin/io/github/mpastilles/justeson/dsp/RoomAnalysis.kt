// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

/** Courbe cible (décision D13). */
enum class TargetCurve { ROOM, FLAT, CAR }

/** Résultat de l'analyse multipoint (US-05, US-07). Toutes les courbes sur [freqs]. */
class RoomAnalysisResult(
    val freqs: DoubleArray,
    /** Moyenne en énergie pondérée, lissée 1/6 d'octave, normalisée 500 Hz–2 kHz. */
    val averageDb: DoubleArray,
    /** Moyenne lissée pour le calcul (1/12 d'octave sous 300 Hz, 1/3 au-dessus), normalisée. */
    val averageForCorrectionDb: DoubleArray,
    /** Écart-type entre points (courbes lissées 1/6 d'octave), dB. */
    val stdDevDb: DoubleArray,
    val targetDb: DoubleArray,
    /** Réponse des filtres seuls, sans le préampli (un simple gain global). */
    val correctionDb: DoubleArray,
    /** Résultat attendu : moyenne + correction (sans préampli). */
    val predictedDb: DoubleArray,
    val design: EqDesignResult,
    val config: EqDesignConfig,
) {
    val profile: EqProfile get() = design.profile
}

/**
 * Analyse de plusieurs points (spec, chaîne de calcul étapes 4 à 7, et module correction EQ).
 * Mode voiture : conducteur et passager sont des points ordinaires, pondérés par l'appelant.
 */
object RoomAnalysis {

    fun target(kind: TargetCurve, grid: DoubleArray): FrequencyResponse = when (kind) {
        TargetCurve.ROOM -> TargetCurves.room(grid)
        TargetCurve.FLAT -> TargetCurves.flat(grid)
        TargetCurve.CAR -> TargetCurves.car(grid)
    }.normalized()

    /**
     * @param points réponses des points (non lissées, même grille), normalisées ou non.
     * @param weights poids de chaque point (2 pour la place principale, par exemple).
     * @param config règles de l'EQ ; par défaut micro interne sans calibration (40 Hz–5 kHz).
     */
    fun analyse(
        points: List<FrequencyResponse>,
        weights: List<Double> = List(points.size) { 1.0 },
        target: TargetCurve = TargetCurve.ROOM,
        config: EqDesignConfig = EqDesignConfig.uncalibratedInternalMic(),
    ): RoomAnalysisResult {
        require(points.isNotEmpty()) { "au moins un point de mesure" }
        // Chaque point ramené à 0 dB sur 500 Hz–2 kHz : la distance à l'enceinte ne compte pas.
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
