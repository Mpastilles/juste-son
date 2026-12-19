// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.max
import kotlin.math.min

/**
 * Conseil de réglage des commandes arrière d'une enceinte de monitoring, AVANT toute égalisation (spec V1.1,
 * « Conseils de réglage des enceintes ») : la plupart des moniteurs actifs ont une atténuation du grave par paliers
 * (0 / −2 / −4 dB sous ≈ 500 Hz, pour une enceinte près d'un mur ou dans un coin) et un réglage d'aigu (±2 dB
 * au-dessus de ≈ 2 kHz). Formulation générique, sans marque ni modèle.
 *
 * On ne connaît pas la position actuelle des commandes : le conseil est un CHANGEMENT relatif à la position
 * actuelle (« baissez le grave de 2 dB »), suivi d'une nouvelle mesure.
 */
data class SpeakerAdvice(
    /** Changement conseillé de l'atténuation du grave : −4, −2, 0, ou +2 (« remontez d'un cran si elle est enclenchée »). */
    val bassStepDb: Int,
    /** Changement conseillé du réglage d'aigu : −2, 0 ou +2. */
    val trebleStepDb: Int,
    /** Excès moyen du grave sur la cible (dB, mesuré − cible), NaN si non évalué (coupure trop haute). */
    val bassExcessDb: Double,
    /** Écart moyen de l'aigu à la cible (dB), NaN si non évalué. */
    val trebleExcessDb: Double,
) {
    /** Un réglage au moins est conseillé : il faudra remesurer avant d'égaliser. */
    val anyChange: Boolean get() = bassStepDb != 0 || trebleStepDb != 0
}

object SpeakerTrimAdvisor {
    /** Haut de la zone du grave évaluée : sous le coude de ≈ 500 Hz, là où l'atténuation agit pleinement. */
    const val BASS_HIGH_HZ = 250.0
    /** Bas de la zone du grave : au moins 60 Hz, et 1,5 × la coupure basse de l'enceinte (pas sa zone de chute). */
    const val BASS_LOW_HZ = 60.0
    const val TREBLE_LOW_HZ = 2_000.0

    /**
     * Seuils : le palier qui ramène le plus près de la cible, avec une marge de prudence (micro du téléphone,
     * moyenne de pièce) : grave ≥ 3 dB → −4, ≥ 1,5 dB → −2 ; grave à −2,5 dB ou moins → +2 (une atténuation
     * enclenchée est peut-être de trop ; un creux de pièce n'est jamais comblé par un réglage) ;
     * aigu ≥ +1,5 dB → −2, ≤ −1,5 dB → +2.
     */
    fun advise(
        freqs: DoubleArray,
        /** Réponse moyenne de l'enceinte, lissée, normalisée sur 500 Hz–2 kHz. */
        responseDb: DoubleArray,
        /** Cible normalisée, même grille. */
        targetDb: DoubleArray,
        /** Coupure basse détectée (−10 dB), ou null. */
        lowCutoffHz: Double?,
        /** Haut de la bande où le micro est fiable : 5 kHz sans calibration, 10 kHz avec. */
        trebleHighHz: Double,
    ): SpeakerAdvice {
        require(freqs.size == responseDb.size && freqs.size == targetDb.size)
        val bassLo = max(BASS_LOW_HZ, (lowCutoffHz ?: 0.0) * 1.5)
        val bass = meanDiff(freqs, responseDb, targetDb, bassLo, BASS_HIGH_HZ)
        val treble = meanDiff(freqs, responseDb, targetDb, TREBLE_LOW_HZ, min(trebleHighHz, 10_000.0))
        val bassStep = when {
            bass.isNaN() -> 0
            bass >= 3.0 -> -4
            bass >= 1.5 -> -2
            bass <= -2.5 -> 2
            else -> 0
        }
        val trebleStep = when {
            treble.isNaN() -> 0
            treble >= 1.5 -> -2
            treble <= -1.5 -> 2
            else -> 0
        }
        return SpeakerAdvice(bassStep, trebleStep, bass, treble)
    }

    /** Moyenne de (réponse − cible) sur [lo, hi] (au moins 1/2 octave), NaN sinon. */
    private fun meanDiff(f: DoubleArray, r: DoubleArray, t: DoubleArray, lo: Double, hi: Double): Double {
        if (hi < lo * 1.41) return Double.NaN
        var s = 0.0
        var c = 0
        for (i in f.indices) if (f[i] in lo..hi) { s += r[i] - t[i]; c++ }
        return if (c == 0) Double.NaN else s / c
    }
}
