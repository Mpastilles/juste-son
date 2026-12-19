// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.abs
import kotlin.math.max

/** Son visé d'une écoute studio (spec V1.1, « Cibles studio »). */
enum class StudioTarget {
    /** Réponse plate (défaut) : le mixage tel qu'il est. */
    FLAT,
    /** Légère pente, la cible pièce de la V1 (−0,8 dB par octave). */
    ROOM_SLOPE,
    /** Ne corriger que le grave, sous [StudioAnalysis.DEFAULT_BASS_ONLY_HZ] (réglable 200–500 Hz), cible plate. */
    BASS_ONLY,
}

/** Un point de la mesure studio, tel que l'analyse multipoint l'utilise. */
class StudioPointData(
    /** Réponses des deux canaux (non lissées, normalisées ou non : chacune est ramenée à 0 dB sur 500 Hz–2 kHz). */
    val left: FrequencyResponse,
    val right: FrequencyResponse,
    val weight: Double = 1.0,
    /** Position latérale sur le schéma (−1 gauche … 1 droite), pour la détection d'enceintes permutées. */
    val lateral: Double = 0.0,
    /** Place d'écoute principale (le délai G/D y est mesuré). */
    val main: Boolean = false,
    /** Retard de la droite sur la gauche (ms) et niveau G − D (dB, 500 Hz–2 kHz) mesurés à ce point. */
    val delayMs: Double,
    val levelDiffDb: Double,
)

/**
 * Alignement gauche / droite, jamais de gain positif ni d'avance : l'enceinte la plus forte est atténuée, la plus
 * proche est retardée. Les atténuations [trimLeftDb] / [trimRightDb] s'ajoutent au préampli de chaque canal ; à
 * l'export, le préampli commun est le plus bas des deux, pour garder l'équilibre.
 */
data class StereoAlignment(
    /** Niveau G − D mesuré (dB, 500 Hz–2 kHz, moyenne des points). */
    val measuredLevelDiffDb: Double,
    /** Retard de la droite sur la gauche mesuré à la place d'écoute (ms). */
    val measuredDelayMs: Double,
    val trimLeftDb: Double,
    val trimRightDb: Double,
    val delayLeftMs: Double,
    val delayRightMs: Double,
) {
    companion object {
        /** Vitesse du son (m/s, 20 °C) pour traduire un délai en distance. */
        const val SPEED_OF_SOUND = 343.0

        /**
         * [levelDiffDb] = G − D mesuré ; [eqGainLeftDb] / [eqGainRightDb] = effet des filtres de chaque canal sur
         * 500 Hz–2 kHz (l'équilibre visé est celui APRÈS correction) ; [delayMs] = D − G à la place d'écoute.
         */
        fun of(levelDiffDb: Double, eqGainLeftDb: Double, eqGainRightDb: Double, delayMs: Double): StereoAlignment {
            val d = if (levelDiffDb.isNaN()) 0.0 else levelDiffDb + eqGainLeftDb - eqGainRightDb
            val t = if (delayMs.isNaN()) 0.0 else delayMs
            return StereoAlignment(
                measuredLevelDiffDb = levelDiffDb, measuredDelayMs = delayMs,
                trimLeftDb = if (d > 0) -d else 0.0, trimRightDb = if (d < 0) d else 0.0,
                // La droite arrive plus tard (t > 0) : on retarde la gauche d'autant, et inversement.
                delayLeftMs = if (t > 0) t else 0.0, delayRightMs = if (t < 0) -t else 0.0,
            )
        }

        /** Distance (cm) correspondant à un délai (ms). */
        fun cm(delayMs: Double): Double = abs(delayMs) * SPEED_OF_SOUND / 10.0
    }
}

/** Correction d'un canal : analyse multipoint et EQ (mêmes règles que la V1). */
class StudioChannelResult(val analysis: RoomAnalysisResult, val advice: SpeakerAdvice) {
    /** Effet moyen des filtres sur 500 Hz–2 kHz (dB). */
    val eqGain500to2kDb: Double get() = eqGain(analysis.profile, analysis.freqs)

    companion object {
        fun eqGain(profile: EqProfile, freqs: DoubleArray): Double {
            var s = 0.0
            var c = 0
            for (f in freqs) if (f in 500.0..2_000.0) { s += profile.filtersResponseDb(f); c++ }
            return if (c == 0) 0.0 else s / c
        }
    }
}

class StudioResult(
    val left: StudioChannelResult,
    val right: StudioChannelResult,
    val alignment: StereoAlignment,
    /** Enceintes vraisemblablement permutées (gauche du fichier sur l'enceinte de droite). */
    val swapSuspected: Boolean,
    val target: StudioTarget,
    val bassOnlyHz: Double,
    val micCalibrated: Boolean,
)

/**
 * Analyse multipoint d'une écoute studio : chaque canal est traité comme une mesure de pièce de la V1
 * ([RoomAnalysis] : normalisation de chaque point, moyenne spatiale en énergie pondérée, lissage, EQ avec coupure
 * basse détectée par enceinte, creux non comblés, renfort limité, filtres larges), puis l'alignement G/D.
 */
object StudioAnalysis {
    const val DEFAULT_BASS_ONLY_HZ = 300.0
    const val MIN_BASS_ONLY_HZ = 200.0
    const val MAX_BASS_ONLY_HZ = 500.0

    /** Règles de l'EQ : micro calibré → 20 Hz–20 kHz, sinon 40 Hz–5 kHz ; « grave seul » → jusqu'à [bassOnlyHz]. */
    fun designConfig(target: StudioTarget, micCalibrated: Boolean, bassOnlyHz: Double = DEFAULT_BASS_ONLY_HZ): EqDesignConfig {
        val base = if (micCalibrated) EqDesignConfig() else EqDesignConfig.uncalibratedInternalMic()
        return if (target == StudioTarget.BASS_ONLY)
            base.copy(correctionHighHz = bassOnlyHz.coerceIn(MIN_BASS_ONLY_HZ, MAX_BASS_ONLY_HZ))
        else base
    }

    fun targetCurve(target: StudioTarget): TargetCurve = if (target == StudioTarget.ROOM_SLOPE) TargetCurve.ROOM else TargetCurve.FLAT

    fun analyse(
        points: List<StudioPointData>,
        target: StudioTarget = StudioTarget.FLAT,
        micCalibrated: Boolean = false,
        bassOnlyHz: Double = DEFAULT_BASS_ONLY_HZ,
    ): StudioResult {
        require(points.isNotEmpty()) { "au moins un point de mesure" }
        val cfg = designConfig(target, micCalibrated, bassOnlyHz)
        val weights = points.map { it.weight }
        val l = RoomAnalysis.analyse(points.map { it.left }, weights, targetCurve(target), cfg)
        val r = RoomAnalysis.analyse(points.map { it.right }, weights, targetCurve(target), cfg)
        val trebleHigh = if (micCalibrated) 10_000.0 else 5_000.0
        val left = StudioChannelResult(l, advise(l, trebleHigh))
        val right = StudioChannelResult(r, advise(r, trebleHigh))
        val level = weightedMean(points.map { it.levelDiffDb }, weights)
        val delay = listeningDelay(points)
        return StudioResult(
            left, right,
            StereoAlignment.of(level, left.eqGain500to2kDb, right.eqGain500to2kDb, delay),
            detectSwap(points), target, bassOnlyHz.coerceIn(MIN_BASS_ONLY_HZ, MAX_BASS_ONLY_HZ), micCalibrated,
        )
    }

    /** Conseil de réglage d'une enceinte, d'après sa moyenne et la cible (toujours sur la cible pleine bande). */
    fun advise(r: RoomAnalysisResult, trebleHighHz: Double): SpeakerAdvice =
        SpeakerTrimAdvisor.advise(r.freqs, r.averageDb, r.targetDb, r.design.lowCutoffHz, trebleHighHz)

    /** Délai G/D à la place d'écoute : point principal s'il est mesuré, sinon médiane des points. NaN si aucun. */
    fun listeningDelay(points: List<StudioPointData>): Double {
        points.firstOrNull { it.main && !it.delayMs.isNaN() }?.let { return it.delayMs }
        val d = points.map { it.delayMs }.filter { !it.isNaN() }.sorted()
        return if (d.isEmpty()) Double.NaN else d[d.size / 2]
    }

    /**
     * Enceintes permutées : un téléphone posé à gauche de la place d'écoute est plus près de l'enceinte de gauche,
     * donc le retard D − G y AUGMENTE par rapport au centre (et diminue à droite). À 50 cm sur le côté, l'écart
     * dépasse 0,5 ms pour toute disposition d'écoute courante. Si les points latéraux (|x| ≥ 0,3) qui montrent un
     * écart net (≥ 0,15 ms) vont TOUS dans le mauvais sens, pour 0,3 ms au moins en tout, les canaux sont
     * vraisemblablement permutés (câbles, ou réglage de la carte son). Faux s'il n'y a pas de point latéral.
     */
    fun detectSwap(points: List<StudioPointData>): Boolean {
        val center = points.firstOrNull { it.main && !it.delayMs.isNaN() }?.delayMs
            ?: points.filter { abs(it.lateral) < 0.2 && !it.delayMs.isNaN() }.map { it.delayMs }.takeIf { it.isNotEmpty() }?.average()
            ?: return false
        var wrong = 0
        var right = 0
        var wrongSum = 0.0
        for (p in points) {
            if (abs(p.lateral) < 0.3 || p.delayMs.isNaN()) continue
            val r = p.delayMs - center
            if (abs(r) < 0.15) continue
            // Attendu : r > 0 à gauche (x < 0), r < 0 à droite.
            if (r * p.lateral < 0) right++ else { wrong++; wrongSum += abs(r) }
        }
        return wrong > 0 && right == 0 && wrongSum >= 0.3
    }

    private fun weightedMean(v: List<Double>, w: List<Double>): Double {
        var s = 0.0
        var ws = 0.0
        for (i in v.indices) if (!v[i].isNaN()) { s += v[i] * w[i]; ws += w[i] }
        return if (ws > 0) s / max(ws, 1e-12) else Double.NaN
    }
}
