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
 * Analyse multipoint et calcul de l'EQ : simple conversion vers le module dsp ([RoomAnalysis],
 * testé sur JVM). Mode voiture : conducteur et passager sont des points ordinaires, pondérés par
 * l'interface. Calcul de quelques centaines de ms : à appeler hors du thread principal.
 *
 * Sprint 5 (US-16) : si tous les points ont été corrigés par la calibration du micro, la bande corrigée
 * s'élargit à 20 Hz–20 kHz ; un seul point non calibré ramène à 40 Hz–5 kHz.
 *
 * Sprint 7 : cette bande de base est réduite à l'intersection des bandes fiables des points utilisés
 * (RSB ≥ 20 dB, [PointResult.reliableLowHz]) : l'EQ ne corrige pas là où la mesure est noyée dans le bruit
 * (règle et cas limites : [ReliableBand]). La coupure basse de l'enceinte s'applique ensuite par-dessus.
 */
class DefaultRoomAnalyzer : RoomAnalyzer {

    override fun analyse(points: List<WeightedPoint>, target: TargetKind, mode: MeasureMode): RoomResult {
        // Un point sans sweep détecté n'a pas de courbe ; les autres restent au choix de l'utilisateur.
        val usable = points.filter { PointIssue.NO_SIGNAL !in it.result.issues && it.weight > 0.0 }
        require(usable.isNotEmpty()) { "Aucun point exploitable" }
        val calibrated = usable.all { it.result.micCalibrated }
        val base = baseConfig(calibrated, usable)
        val band = reliableBand(base, usable)
        val config = ReliableBand.apply(base, band)
        val r = RoomAnalysis.analyse(
            points = usable.map { FrequencyResponse(it.result.freqsHz, it.result.levelDb) },
            weights = usable.map { it.weight },
            // Les cibles casque (sprint 5) ne concernent pas une pièce : cible pièce par défaut.
            target = runCatching { TargetCurve.valueOf(target.name) }.getOrDefault(TargetCurve.ROOM),
            config = config,
        )
        runCatching { Log.i(TAG, bandLog(base, usable, band, r.design.lowCutoffHz, r.design.evalLowHz, r.design.evalHighHz)) }
        // Contrôle de volume entre points (avertissement seulement, n'influence pas le calcul ci-dessus).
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
            // Bande utile : l'écart avant/après et la vérification sont évalués à partir de la coupure.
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
        )
    }

    /**
     * Contrôle de volume des points utilisés ([LevelConsistency]) : [deviationsDb] dans l'ordre des points (NaN si
     * pas de contrôle), [referenceDb] médiane des niveaux bruts (référence de la vérification).
     */
    class LevelCheck(val deviationsDb: List<Double>, val maxDeviationDb: Double, val warning: Boolean, val referenceDb: Double)

    companion object {
        private const val TAG = "JusteSon/Measure"

        /** Règles de l'EQ : micro calibré → 20 Hz–20 kHz, sinon micro interne → 40 Hz–5 kHz. */
        fun designConfig(micCalibrated: Boolean): EqDesignConfig =
            if (micCalibrated) EqDesignConfig() else EqDesignConfig.uncalibratedInternalMic()

        /**
         * Vrai si le bruit limite réellement la bande corrigée : la bande fiable est plus étroite que la base ET,
         * côté grave, au-dessus de la coupure de l'enceinte (sinon c'est la coupure qui fixe la limite, et un
         * RSB faible sous une enceinte qui ne descend pas n'est pas une mesure « trop bruitée »).
         */
        fun noiseLimits(base: EqDesignConfig, band: ReliableBand.Result, cutoffHz: Double?): Boolean {
            if (band.fallback) return true
            val low = band.lowHz > base.correctionLowHz * 1.01 && (cutoffHz == null || cutoffHz < band.lowHz)
            val high = band.highHz < base.correctionHighHz / 1.01
            return low || high
        }

        /**
         * Bande de base de l'analyse : [designConfig], et avec calibration la bande que permet le fichier de
         * chaque point ([PointResult.calibrationLowHz], plage couverte, jamais plus étroite que 40 Hz–5 kHz).
         * Ainsi la bande fiable ne réduit la base que pour cause de bruit, et l'écran ne parle de mesure
         * « trop bruitée » que dans ce cas. Points sans bande de calibration connue : pas de limite.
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
         * Bande retenue pour [usable] sur la bande de base de [base]. Un point à bande inconnue (NaN des deux
         * côtés : démo, tests, outils) n'apporte aucune restriction ; la mesure réelle remplit toujours la bande
         * (le cœur 100 Hz–5 kHz si le RSB manque à 1 kHz, voir [PointResult.reliableLowHz]).
         */
        fun reliableBand(base: EqDesignConfig, usable: List<WeightedPoint>): ReliableBand.Result =
            ReliableBand.intersect(
                base.correctionLowHz, base.correctionHighHz,
                usable.filter { !(it.result.reliableLowHz.isNaN() && it.result.reliableHighHz.isNaN()) }
                    .map { it.result.reliableLowHz to it.result.reliableHighHz },
            )

        /**
         * Écart du niveau brut de chaque point utilisé à la médiane des AUTRES points utilisés (même règle que
         * pendant la mesure, [LevelConsistency]) : avec deux points seulement, la médiane de tous diviserait
         * l'écart par deux. Niveaux inconnus (NaN : démo, tests) ignorés.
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

        /** Ligne de journal : niveau brut et écart à la médiane des autres, par point. */
        fun levelLog(usable: List<WeightedPoint>, check: LevelCheck): String {
            fun f(v: Double) = if (v.isNaN()) "?" else String.format(java.util.Locale.ROOT, "%+.1f", v)
            val points = usable.indices.joinToString(" ") { i ->
                "${usable[i].label}=${f(usable[i].result.rawLevelDb)}(écart ${f(check.deviationsDb[i])})"
            }
            return "analyse : niveauxBruts dB [$points] médiane=${f(check.referenceDb)} dB écartMax=${f(check.maxDeviationDb)} dB" +
                (if (check.warning) " AVERTISSEMENT volume (> ${LevelConsistency.MAX_DEVIATION_DB} dB)" else "")
        }

        /** Ligne de journal : bande de base, bandes fiables par point, bande retenue, coupure basse. */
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
                " coupureBasse=${cutoffHz?.let { hz(it) } ?: "aucune"} bandeCorrigée=${hz(evalLowHz)}–${hz(evalHighHz)} Hz"
        }
    }

    private fun typeName(t: FilterType) = when (t) {
        FilterType.PEAKING -> "PK"
        FilterType.LOW_SHELF -> "LS"
        FilterType.HIGH_SHELF -> "HS"
    }
}
