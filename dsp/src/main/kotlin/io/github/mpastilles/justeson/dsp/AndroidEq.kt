// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

/*
 * Contrat du sprint 3 (côté calcul) : traduction d'un profil paramétrique (biquads + préampli) en
 * réglages de l'égaliseur DynamicsProcessing d'Android, qui ne connaît que des bandes
 * (fréquence de coupure haute + gain). Implémentation : moteur acoustique.
 */

/** Une bande de l'EQ DynamicsProcessing : s'applique jusqu'à [cutoffHz] (bord haut), gain en dB. */
data class DpBand(val cutoffHz: Float, val gainDb: Float)

/** Réglages complets à envoyer à DynamicsProcessing (pré-EQ identique sur tous les canaux). */
data class DpEqSettings(
    /** Gain d'entrée (dB, ≤ 0) : marge contre l'écrêtage, issue du préampli du profil. */
    val inputGainDb: Float,
    val bands: List<DpBand>,
)

/** Traduction profil → DynamicsProcessing et modèle de la réponse réellement obtenue. */
interface AndroidEqMapper {
    /** Réglages pour [profile] à l'[intensity] donnée (0..1). Bandes triées par coupure croissante. */
    fun map(profile: EqProfile, intensity: Double = 1.0): DpEqSettings

    /** Réponse (dB, gain d'entrée compris) que DynamicsProcessing produit avec [settings], sur [freqsHz]. */
    fun realizedDb(settings: DpEqSettings, freqsHz: DoubleArray): DoubleArray
}
