// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.measure

import io.github.mpastilles.justeson.dsp.FilterType
import io.github.mpastilles.justeson.dsp.FrequencyResponse
import io.github.mpastilles.justeson.dsp.RoomAnalysis
import io.github.mpastilles.justeson.dsp.TargetCurve

/**
 * Analyse multipoint et calcul de l'EQ : simple conversion vers le module dsp ([RoomAnalysis],
 * testé sur JVM). Mode voiture : conducteur et passager sont des points ordinaires, pondérés par
 * l'interface. Calcul de quelques centaines de ms : à appeler hors du thread principal.
 */
class DefaultRoomAnalyzer : RoomAnalyzer {

    override fun analyse(points: List<WeightedPoint>, target: TargetKind, mode: MeasureMode): RoomResult {
        // Un point sans sweep détecté n'a pas de courbe ; les autres restent au choix de l'utilisateur.
        val usable = points.filter { PointIssue.NO_SIGNAL !in it.result.issues && it.weight > 0.0 }
        require(usable.isNotEmpty()) { "Aucun point exploitable" }
        val r = RoomAnalysis.analyse(
            points = usable.map { FrequencyResponse(it.result.freqsHz, it.result.levelDb) },
            weights = usable.map { it.weight },
            target = TargetCurve.valueOf(target.name),
        )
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
            // Bande utile : l'écart avant/après et la vérification sont évalués à partir de la coupure.
            correctionLowHz = r.design.evalLowHz,
            correctionHighHz = r.design.evalHighHz,
            speakerLowCutoffHz = r.design.lowCutoffHz,
            rmsErrorBeforeDb = r.design.rmsErrorBeforeDb,
            rmsErrorAfterDb = r.design.rmsErrorAfterDb,
            equalizerApoText = profile.toEqualizerApo(),
        )
    }

    private fun typeName(t: FilterType) = when (t) {
        FilterType.PEAKING -> "PK"
        FilterType.LOW_SHELF -> "LS"
        FilterType.HIGH_SHELF -> "HS"
    }
}
