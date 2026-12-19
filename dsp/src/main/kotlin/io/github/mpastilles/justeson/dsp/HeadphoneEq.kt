// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.sqrt

/**
 * EQ inverse d'écouteurs ou de casque à partir d'une mesure sur coupleur (sprint 5, US-14).
 *
 * Même calcul que pour une pièce ([EqDesigner]), avec des réglages inspirés d'AutoEq, l'outil de
 * référence pour ce cas (Jaakko Pasanen, MIT) :
 * - bande 20 Hz–20 kHz, aucune coupure basse cherchée (pas d'enceinte qui chute, pas de mode de pièce) ;
 * - un creux peut être rempli (pas de limitation à la tendance d'octave), boost total ≤ +6 dB
 *   (« max gain » d'AutoEq), cloches qui amplifient aussi fines que celles qui coupent (Q ≤ 6) ;
 * - plateau grave fixe à 105 Hz et plateau aigu fixe à 10 kHz (Q 0,7, gain seul optimisé), 8 cloches
 *   au plus, de Q 0,18 à 6 et centrées sous 10 kHz : 10 filtres en tout, comme AutoEq ;
 * - lissage de la mesure au 1/12 d'octave, élargi à 2 octaves au-dessus de 8 kHz (transition depuis
 *   6 kHz) : dans l'aigu, la mesure sur coupleur dépend du placement et des résonances du conduit ;
 *   au-dessus de 10 kHz l'écart compte moins (poids 0,3) et seul le plateau aigu y agit ;
 * - préampli négatif qui couvre le plus grand gain cumulé des filtres (pas d'écrêtage).
 */
data class HeadphoneEqSettings(
    val maxPeakingFilters: Int = 8,
    val maxBoostDb: Double = 6.0,
    val maxCutDb: Double = -15.0,
    val minQ: Double = 0.18,
    val maxQ: Double = 6.0,
    val lowShelfHz: Double = 105.0,
    val highShelfHz: Double = 10_000.0,
    val peakingMaxHz: Double = 10_000.0,
    /** Lissage normal (1/N d'octave). */
    val smoothingFraction: Double = 12.0,
    /** Lissage de l'aigu (1/N d'octave : 0,5 = 2 octaves), de [trebleLowHz] à [trebleHighHz] en fondu. */
    val trebleSmoothingFraction: Double = 0.5,
    val trebleLowHz: Double = 6_000.0,
    val trebleHighHz: Double = 8_000.0,
    /** Au-dessus, poids réduit de l'écart (fiabilité du coupleur). */
    val trebleWeightAboveHz: Double = 10_000.0,
    val trebleWeight: Double = 0.3,
    val cutPenalty: Double = 1.0,
    val boostPenalty: Double = 2.0,
    val toleranceDb: Double = 0.5,
    val sampleRate: Int = 48_000,
) {
    fun toDesignConfig() = EqDesignConfig(
        sampleRate = sampleRate,
        maxPeakingFilters = maxPeakingFilters,
        useShelves = true,
        maxCutDb = maxCutDb,
        maxBoostDb = maxBoostDb,
        minQ = minQ,
        maxQ = maxQ,
        broadOnlyAboveHz = null,
        maxBoostQ = maxQ,
        correctionLowHz = 20.0,
        correctionHighHz = 20_000.0,
        toleranceDb = toleranceDb,
        boostRampOctaves = 0.0,
        cutPenalty = cutPenalty,
        boostPenalty = boostPenalty,
        detectLowCutoff = false,
        boostFollowsBroadTrend = false,
        lowShelfHz = lowShelfHz,
        highShelfHz = highShelfHz,
        fixedShelves = true,
        shelfQ = 0.7,
        peakingMaxHz = peakingMaxHz,
        trebleWeightAboveHz = trebleWeightAboveHz,
        trebleWeight = trebleWeight,
    )
}

/** Implémentation de [HeadphoneEqDesign]. Pur calcul, quelques centaines de ms : hors du thread principal. */
class DefaultHeadphoneEqDesign(private val settings: HeadphoneEqSettings = HeadphoneEqSettings()) : HeadphoneEqDesign {

    override fun target(target: HeadphoneTarget, freqs: DoubleArray): DoubleArray = HeadphoneTargets.curve(target, freqs)

    override fun design(measured: FrequencyResponse, target: HeadphoneTarget): HeadphoneEqResult =
        designForCurve(measured, HeadphoneTargets.response(target, LogGrid.create()))

    /**
     * Calcul vers une courbe cible quelconque [target] (dB, toute grille). La mesure est ramenée sur
     * la grille 1/48 d'octave 20 Hz–20 kHz si besoin.
     *
     * Courbes du résultat : [HeadphoneEqResult.measuredDb] = mesure (0 dB à 1 kHz), non lissée ;
     * [HeadphoneEqResult.targetDb] = cible décalée pour coïncider en moyenne avec la mesure sur
     * 500 Hz–2 kHz (comme dans le calcul) ; [HeadphoneEqResult.predictedDb] = mesure + filtres.
     * Écarts rms (après retrait de l'écart moyen) sur 20 Hz–10 kHz, sur l'écart lissé du calcul.
     */
    fun designForCurve(measured: FrequencyResponse, target: FrequencyResponse): HeadphoneEqResult {
        val grid = LogGrid.create()
        val m = if (sameGrid(measured.freqs, grid)) measured else measured.resample(grid)
        val t = target.resample(grid)
        // Mesure et cible lissées de la même façon : c'est l'écart qui est lissé (comme AutoEq), une
        // mesure déjà sur la cible ne demande aucune correction, même dans l'aigu très lissé.
        val config = settings.toDesignConfig()
        val design = EqDesigner(config).design(smooth(m), smooth(t))
        val filters = design.profile.filtersResponseDb(grid)
        // Même alignement que dans EqDesigner : cible et mesure ramenées l'une sur l'autre sur 500 Hz–2 kHz.
        val shift = m.meanDb(500.0, 2_000.0) - t.meanDb(500.0, 2_000.0)
        val targetDb = DoubleArray(grid.size) { t.db[it] + shift }
        return HeadphoneEqResult(
            profile = design.profile,
            freqs = grid,
            measuredDb = m.db.copyOf(),
            targetDb = targetDb,
            predictedDb = DoubleArray(grid.size) { m.db[it] + filters[it] },
            rmsErrorBeforeDb = design.rmsErrorBeforeDb,
            rmsErrorAfterDb = design.rmsErrorAfterDb,
        )
    }

    /** Lissage de la mesure pour le calcul (moyenne des dB, fenêtre variable). */
    fun smooth(response: FrequencyResponse): FrequencyResponse {
        val s = settings
        return FrequencyResponse(response.freqs, smoothDb(response.freqs, response.db) { f ->
            // Fondu en log-fréquence entre le lissage normal et celui de l'aigu (en largeur d'octave).
            val x = (log2(f / s.trebleLowHz) / log2(s.trebleHighHz / s.trebleLowHz)).coerceIn(0.0, 1.0)
            val width = (1 - x) / s.smoothingFraction + x / s.trebleSmoothingFraction
            1.0 / width
        })
    }

    companion object {
        /**
         * Moyenne glissante des dB sur 1/N d'octave centré, N = [fractionAt] (f). Grille logarithmique
         * régulière. Aux bords, la fenêtre reste centrée : les points manquants prennent la valeur du
         * bord (comme AutoEq), sinon la chute de l'extrême aigu serait noyée par le haut médium.
         */
        fun smoothDb(freqs: DoubleArray, values: DoubleArray, fractionAt: (Double) -> Double): DoubleArray {
            if (freqs.size < 2) return values.copyOf()
            val step = log2(freqs[1] / freqs[0])
            return DoubleArray(freqs.size) { i ->
                val halfSteps = (0.5 / fractionAt(freqs[i]) / step + 1e-9).toInt()
                var s = 0.0
                for (k in -halfSteps..halfSteps) s += values[(i + k).coerceIn(0, freqs.size - 1)]
                s / (2 * halfSteps + 1)
            }
        }

        private fun sameGrid(a: DoubleArray, b: DoubleArray) =
            a.size == b.size && a.indices.all { abs(a[it] / b[it] - 1.0) < 1e-9 }

        /** Écart rms entre deux courbes sur [loHz]–[hiHz], après retrait de l'écart moyen. Outil de comparaison. */
        fun rmsDiff(freqs: DoubleArray, a: DoubleArray, b: DoubleArray, loHz: Double, hiHz: Double, removeMean: Boolean = true): Double {
            val idx = freqs.indices.filter { freqs[it] in loHz..hiHz }
            if (idx.isEmpty()) return 0.0
            val mean = if (removeMean) idx.sumOf { a[it] - b[it] } / idx.size else 0.0
            return sqrt(idx.sumOf { val d = a[it] - b[it] - mean; d * d } / idx.size)
        }

        fun maxDiff(freqs: DoubleArray, a: DoubleArray, b: DoubleArray, loHz: Double, hiHz: Double, removeMean: Boolean = true): Double {
            val idx = freqs.indices.filter { freqs[it] in loHz..hiHz }
            if (idx.isEmpty()) return 0.0
            val mean = if (removeMean) idx.sumOf { a[it] - b[it] } / idx.size else 0.0
            return idx.maxOf { abs(a[it] - b[it] - mean) }
        }
    }
}
