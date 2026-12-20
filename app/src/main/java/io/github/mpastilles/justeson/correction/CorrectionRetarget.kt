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
 * Changement du son visé d'un profil enregistré (D35), sans nouvelle mesure : pur calcul, sans Android,
 * quelques centaines de ms (hors du thread principal).
 *
 * Le calcul est refait comme à l'origine, depuis la courbe d'entrée enregistrée ([Correction.designInputDb]) :
 * - pièce / voiture : [EqDesigner] avec les réglages de [DefaultRoomAnalyzer] (micro calibré ou non, bande fiable
 *   enregistrée ; anciens profils : micro calibré déduit de la bande enregistrée), même moyenne lissée, même
 *   écart-type entre points, donc même coupure basse détectée ;
 * - import avec mesure : [DefaultHeadphoneEqDesign] sur la mesure non lissée.
 * Profils enregistrés avant le sprint 7 (sans courbe d'entrée) : la courbe d'affichage (lissée 1/6 d'octave)
 * sert de source, relissée comme pour le calcul ; le résultat est proche, pas identique ([Result.exactInput]).
 */
object CorrectionRetarget {

    /** Haut de bande au-delà duquel la mesure de pièce était faite micro calibré (20 kHz, sinon 5 kHz). */
    private const val UNCALIBRATED_HIGH_HZ = 5_000.0

    private val roomTargets = listOf(TargetKind.ROOM, TargetKind.CAR, TargetKind.FLAT)
    private val headphoneTargets = listOf(
        TargetKind.HARMAN_IN_EAR_2019, TargetKind.HARMAN_IN_EAR_2019_NO_BASS,
        TargetKind.HARMAN_OVER_EAR_2018, TargetKind.HARMAN_OVER_EAR_2018_NO_BASS,
        TargetKind.DIFFUSE_FIELD, TargetKind.FLAT,
    )

    sealed class Outcome
    /** Nouvelle correction calculée. */
    class Result(
        val correction: Correction,
        /** Écart à la cible (dB rms, bande évaluée par le calcul) avant et après correction. */
        val rmsBeforeDb: Double,
        val rmsAfterDb: Double,
        /** Courbe attendue : mesure affichée + filtres (sans préampli), sur [Correction.freqsHz]. */
        val predictedDb: DoubleArray,
        /** Vrai si la courbe d'entrée exacte du calcul d'origine était enregistrée. */
        val exactInput: Boolean,
    ) : Outcome()
    /** Profil importé tout fait (ParametricEQ) : pas de mesure, rien à recalculer. */
    object NoMeasurement : Outcome()
    /** Cible sans rapport avec la mesure (cible casque pour une pièce, ou l'inverse). */
    object UnsupportedTarget : Outcome()

    /** Vrai si le profil a une mesure enregistrée (tout sauf un ParametricEQ importé). */
    fun canRetarget(c: Correction): Boolean = !ImportLogic.isProfileOnly(c)

    /** Cibles possibles pour ce profil, celles qui correspondent au type d'appareil en tête ; vide si non recalculable. */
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

    /** Recalcule [c] vers [target]. Garde intensité, activation, date, nombre de points et sortie ; edited = false. */
    fun retarget(c: Correction, target: TargetKind): Outcome {
        if (!canRetarget(c)) return NoMeasurement
        return if (c.mode == MeasureMode.IMPORT) headphone(c, target) else room(c, target)
    }

    /** Entrée du calcul de pièce : exacte si enregistrée, sinon la courbe d'affichage relissée comme pour le calcul. */
    private fun roomInput(c: Correction): Pair<DoubleArray, Boolean> =
        c.designInputDb?.takeIf { it.size == c.freqsHz.size }?.let { it to true }
            ?: (Smoothing.forCorrection(FrequencyResponse(c.freqsHz, c.measuredDb)).normalized().db to false)

    private fun headphoneInput(c: Correction): Pair<DoubleArray, Boolean> =
        c.designInputDb?.takeIf { it.size == c.freqsHz.size }?.let { it to true } ?: (c.measuredDb to false)

    /**
     * Mesure faite micro calibré : mémorisé depuis le sprint 7 ([Correction.micCalibrated]). Ancien fichier : déduit
     * de la bande enregistrée (sans restriction de bande fiable à l'époque, elle montait à 20 kHz si calibré).
     */
    private fun calibrated(c: Correction) = c.micCalibrated ?: (c.correctionHighHz > UNCALIBRATED_HIGH_HZ + 1.0)

    /**
     * Règles du calcul d'origine : bande de base (micro calibré ou non) réduite à la bande fiable enregistrée, pour
     * ne pas rouvrir une bande où la mesure était noyée dans le bruit. Sans bande enregistrée (ancien fichier) ou
     * bande incohérente : bande de base, comme avant.
     */
    internal fun roomConfig(c: Correction): EqDesignConfig {
        val base = DefaultRoomAnalyzer.designConfig(calibrated(c))
        val lo = c.reliableLowHz ?: return base
        val hi = c.reliableHighHz ?: return base
        if (!(lo > 0 && hi > lo && hi < base.sampleRate / 2.0)) return base
        return base.copy(correctionLowHz = lo, correctionHighHz = hi)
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
        val r = DefaultHeadphoneEqDesign().design(FrequencyResponse(c.freqsHz, input), ht)
        // Courbes sur la grille 1/48 d'octave du calcul (celle des profils importés).
        val sameGrid = r.freqs.size == c.freqsHz.size
        val filters = r.profile.filtersResponseDb(c.freqsHz)
        val n = c.copy(
            profile = r.profile, originalProfile = r.profile, edited = false, target = target,
            targetDb = if (sameGrid) r.targetDb.copyOf() else FrequencyResponse(r.freqs, r.targetDb).resample(c.freqsHz).db,
            correctionLowHz = r.freqs.first(), correctionHighHz = r.freqs.last(),
            rmsErrorBeforeDb = r.rmsErrorBeforeDb,
        )
        return Result(n, r.rmsErrorBeforeDb, r.rmsErrorAfterDb,
            DoubleArray(c.freqsHz.size) { c.measuredDb[it] + filters[it] }, exact)
    }

    /**
     * Écart à la cible (dB rms après retrait de l'écart moyen) avant et après le profil [profile] — par défaut celui
     * de [c] à son intensité —, évalué comme le calcul : même courbe d'entrée, même bande, mêmes fréquences
     * écartées (écart-type entre points > 6 dB ; aigu au-dessus de 10 kHz pour un casque). Pour un profil tout
     * juste calculé à 100 %, égal aux chiffres du calcul. null si le profil n'a pas de mesure.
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
            mask = BooleanArray(freqs.size) { freqs[it] in 20.0..20_000.0 && freqs[it] <= s.trebleWeightAboveHz }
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

    /** Écart rms entre deux profils sur une grille (outil de test et de journal). */
    fun profileDistanceDb(a: EqProfile, b: EqProfile, freqs: DoubleArray, loHz: Double, hiHz: Double): Double {
        val idx = freqs.indices.filter { freqs[it] in loHz..hiHz }
        if (idx.isEmpty()) return 0.0
        return sqrt(idx.sumOf { val d = a.filtersResponseDb(freqs[it]) - b.filtersResponseDb(freqs[it]); d * d } / idx.size)
            .let { if (abs(it) < 1e-12) 0.0 else it }
    }
}
