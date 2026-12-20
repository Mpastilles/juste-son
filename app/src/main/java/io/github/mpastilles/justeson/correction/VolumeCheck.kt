// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.correction

import io.github.mpastilles.justeson.dsp.AndroidEqMapper
import io.github.mpastilles.justeson.dsp.DpEqSettings
import io.github.mpastilles.justeson.dsp.LevelConsistency
import io.github.mpastilles.justeson.measure.WeightedPoint

/**
 * Contrôle de volume de la mesure de vérification face à la mesure d'origine (avertissement seulement : aucun
 * effet sur les écarts calculés ni sur la correction).
 *
 * La vérification se fait correction ACTIVE : le niveau capté sur 500 Hz–2 kHz est décalé par la correction
 * elle-même (gain d'entrée négatif, gains des filtres dans cette bande). Le sweep, lui, est joué plus fort
 * ([io.github.mpastilles.justeson.flow.MeasureSession.pointConfig]) mais sans effet sur ce niveau : la réponse
 * est déconvoluée par le sweep réellement joué. On compare donc :
 *
 *   écart = médiane(niveaux bruts des points de vérification) − (référence + C)
 *
 * où référence = [Correction.referenceLevelDb] (médiane des niveaux bruts de la mesure d'origine) et C la
 * moyenne en dB, sur la grille entre 500 Hz et 2 kHz (même moyenne que la normalisation), de la réponse que
 * DynamicsProcessing produit réellement avec la correction à l'intensité appliquée, gain d'entrée compris
 * ([AndroidEqMapper.realizedDb] de [AndroidEqMapper.map] (profil, intensité)). Avertissement si |écart| >
 * [LevelConsistency.MAX_DEVIATION_DB].
 */
object VolumeCheck {

    /** Décalage C (dB) du niveau 500 Hz–2 kHz dû à la correction appliquée ([settings]), sur la grille [freqsHz]. */
    fun correctionOffsetDb(mapper: AndroidEqMapper, settings: DpEqSettings, freqsHz: DoubleArray): Double {
        val realized = mapper.realizedDb(settings, freqsHz)
        val idx = freqsHz.indices.filter { freqsHz[it] in LevelConsistency.LEVEL_LO_HZ..LevelConsistency.LEVEL_HI_HZ }
        if (idx.isEmpty()) return 0.0
        return idx.sumOf { realized[it] } / idx.size
    }

    /**
     * Écart signé (dB) de la vérification [points] à la référence de [correction], décalage [correctionOffsetDb]
     * déduit ; NaN si la référence ou les niveaux des points sont inconnus.
     */
    fun deviationDb(correction: Correction, points: List<WeightedPoint>, correctionOffsetDb: Double): Double {
        val ref = correction.referenceLevelDb ?: return Double.NaN
        if (!ref.isFinite()) return Double.NaN
        val measured = LevelConsistency.median(points.map { it.result.rawLevelDb })
        return if (measured.isNaN()) Double.NaN else measured - (ref + correctionOffsetDb)
    }
}
