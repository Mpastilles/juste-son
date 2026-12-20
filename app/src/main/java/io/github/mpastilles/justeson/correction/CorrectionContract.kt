// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.correction

import io.github.mpastilles.justeson.dsp.DpEqSettings
import io.github.mpastilles.justeson.dsp.EqProfile
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.TargetKind
import io.github.mpastilles.justeson.measure.WeightedPoint

/*
 * Contrat du sprint 3 (appliquer et régler la correction), partagé entre l'interface et le moteur.
 * Une seule correction enregistrée au sprint 3 ; les profils par appareil viennent au sprint 4.
 */

/** La correction enregistrée : profil (calculé ou édité), réglages et courbes pour l'affichage. */
data class Correction(
    /** Filtres et préampli. Après édition manuelle, c'est le profil édité. */
    val profile: EqProfile,
    /** Intensité 0..1 (curseur 0–100 %). */
    val intensity: Double = 1.0,
    /** Correction appliquée à tout le son du téléphone. */
    val active: Boolean = true,
    val target: TargetKind,
    val mode: MeasureMode,
    /** Courbes de la mesure d'origine, sur la même grille (1/48 d'octave). */
    val freqsHz: DoubleArray,
    /** Moyenne mesurée sans correction, lissée 1/6 d'octave, normalisée. */
    val measuredDb: DoubleArray,
    val targetDb: DoubleArray,
    val correctionLowHz: Double,
    val correctionHighHz: Double,
    /** Écart à la cible avant correction (dB rms dans la bande corrigée), mesure d'origine. */
    val rmsErrorBeforeDb: Double,
    /** Profil modifié à la main après le calcul. */
    val edited: Boolean = false,
    /** Sortie audio mesurée (nom Bluetooth), ou null. */
    val outputName: String?,
    val createdAtMs: Long,
    /** Ajout sprint 3 (interface) : profil issu du calcul, pour « Rétablir le calcul d'origine ». null = ancien fichier. */
    val originalProfile: EqProfile? = null,
    /** Ajout sprint 3 (interface) : nombre de points de la mesure d'origine (0 = inconnu), repris par la vérification. */
    val pointCount: Int = 0,
    /**
     * Ajout sprint 7 (D35) : courbe d'entrée exacte du calcul, sur [freqsHz], pour recalculer vers une autre
     * cible ([CorrectionRetarget]). Pièce / voiture : moyenne lissée pour la correction (1/12 d'octave sous
     * 300 Hz, 1/3 au-dessus), normalisée. Import : mesure non lissée (0 dB à 1 kHz). null = ancien fichier.
     */
    val designInputDb: DoubleArray? = null,
    /** Ajout sprint 7 (D35) : écart-type entre points (pièce / voiture), sur [freqsHz] ; null = inconnu. */
    val stdDevDb: DoubleArray? = null,
    /**
     * Ajout sprint 7 : bande donnée au calcul (pièce / voiture), avant la coupure basse : bande de base ∩ bandes
     * fiables des points ([io.github.mpastilles.justeson.measure.RoomResult.reliableLowHz]). Reprise par
     * [CorrectionRetarget] pour qu'un changement de cible ne rouvre pas une bande où la mesure était noyée dans
     * le bruit. null = inconnue (ancien fichier, import, démo) : bande de base, comme avant.
     */
    val reliableLowHz: Double? = null,
    val reliableHighHz: Double? = null,
    /** Ajout sprint 7 : mesure faite micro calibré (pièce / voiture). null = ancien fichier (déduit de la bande). */
    val micCalibrated: Boolean? = null,
    /**
     * Ajout sprint 7 : niveau de référence de la mesure d'origine, médiane des niveaux bruts des points
     * ([io.github.mpastilles.justeson.measure.RoomResult.referenceLevelDb], dB, avant normalisation). Sert au
     * contrôle de volume de la vérification ([VolumeCheck]). null = inconnu (ancien fichier, import, démo) :
     * pas de contrôle.
     */
    val referenceLevelDb: Double? = null,
)

/** Enregistrement de la correction (fichier privé de l'app). Implémentation : interface. */
interface CorrectionStore {
    fun load(): Correction?
    fun save(correction: Correction)
    fun clear()
}

/**
 * Application de la correction à tout le son (DynamicsProcessing sur la session 0).
 * Implémentation : moteur acoustique, dans `eq/EqEngine` (remplace l'EQ de test du sprint 1).
 * À appeler sur le thread principal.
 */
interface CorrectionPlayer {
    /** Applique [settings] (null = aucune correction). Met à jour l'effet en place, sans coupure. */
    fun apply(settings: DpEqSettings?)

    /**
     * Contourne la correction sans la perdre : bouton avant / après, et pendant toute mesure
     * d'étalonnage (la mesure doit voir l'enceinte sans correction). La mesure de vérification,
     * elle, se fait correction active.
     */
    fun setBypass(bypass: Boolean)

    val bypassed: Boolean
}

/** Résultat de la mesure de vérification (correction active) comparé à la mesure d'origine. */
data class VerificationResult(
    val freqsHz: DoubleArray,
    /** Moyenne mesurée correction active, lissée 1/6 d'octave, normalisée. */
    val correctedDb: DoubleArray,
    /** Courbes de la mesure d'origine, pour superposer avant / cible / après. */
    val originalDb: DoubleArray,
    val targetDb: DoubleArray,
    /** Écart à la cible dans la bande corrigée (dB rms) : mesure d'origine, attendu, mesuré corrigé. */
    val rmsErrorBeforeDb: Double,
    val rmsErrorPredictedDb: Double,
    val rmsErrorAfterDb: Double,
    /** Vrai si la vérification est plus proche de la cible que la mesure d'origine. */
    val improved: Boolean,
    /** Explication en français, prête à afficher. */
    val message: String,
    /**
     * Ajout sprint 7 : écart de volume de la vérification à la mesure d'origine, correction déduite (dB, signé :
     * > 0 plus fort), voir [VolumeCheck]. NaN = pas de contrôle (référence ou niveaux inconnus).
     * [volumeWarning] : |écart| > 3 dB. N'influence aucun autre champ.
     */
    val volumeDeviationDb: Double = Double.NaN,
    val volumeWarning: Boolean = false,
)

/** Analyse de la mesure de vérification. Implémentation : moteur acoustique. */
interface VerificationAnalyzer {
    fun verify(correction: Correction, points: List<WeightedPoint>): VerificationResult
}
