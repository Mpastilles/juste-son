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
 * Profil d'appareil importé (sprint 5) : construit la [Correction] à enregistrer, sans Android.
 * mode = [MeasureMode.IMPORT], bande corrigée 20 Hz–20 kHz, courbes sur la grille 1/48 d'octave.
 */
object ImportedCorrection {

    /** Cible de la correction pour une cible casque. */
    fun targetKind(t: HeadphoneTarget): TargetKind = when (t) {
        HeadphoneTarget.HARMAN_IN_EAR_2019 -> TargetKind.HARMAN_IN_EAR_2019
        HeadphoneTarget.HARMAN_IN_EAR_2019_NO_BASS -> TargetKind.HARMAN_IN_EAR_2019_NO_BASS
        HeadphoneTarget.HARMAN_OVER_EAR_2018 -> TargetKind.HARMAN_OVER_EAR_2018
        HeadphoneTarget.HARMAN_OVER_EAR_2018_NO_BASS -> TargetKind.HARMAN_OVER_EAR_2018_NO_BASS
        HeadphoneTarget.DIFFUSE_FIELD -> TargetKind.DIFFUSE_FIELD
        HeadphoneTarget.FLAT -> TargetKind.FLAT
    }

    /** Cible casque d'une [TargetKind], ou null pour les cibles de pièce / voiture. */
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
     * Correction calculée depuis une mesure importée. La courbe mesurée est lissée au 1/6 d'octave
     * pour l'affichage (comme les mesures de pièce) ; la cible est celle du calcul, alignée sur la mesure.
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
            correctionLowHz = result.freqs.first(),
            correctionHighHz = result.freqs.last(),
            rmsErrorBeforeDb = result.rmsErrorBeforeDb,
            outputName = outputName,
            createdAtMs = nowMs,
            originalProfile = result.profile,
            pointCount = 0,
            // Mesure non lissée : entrée exacte du calcul, pour changer de cible plus tard (D35).
            designInputDb = result.measuredDb.copyOf(),
        )
    }

    /**
     * Correction depuis un profil déjà calculé (ParametricEQ.txt) : aucune mesure, courbes de mesure
     * et de cible à zéro, cible [TargetKind.FLAT] par convention (la vraie cible n'est pas connue).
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
