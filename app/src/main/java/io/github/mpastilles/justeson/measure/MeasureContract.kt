// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.measure

/*
 * Contrat du sprint 2 (mesure d'une enceinte), partagé entre l'interface et le moteur acoustique.
 * Tous les rappels des Listener arrivent sur le thread principal.
 */

/** Mode de mesure : pièce (5 à 9 points autour de la tête) ou voiture (conducteur + passager). */
/** IMPORT : réponse importée d’un fichier (écouteurs, casque), pas mesurée par l’app (sprint 5). */
/** STUDIO (V1.1) : écoute studio mesurée sur une source externe (PC), en stéréo ; jamais appliquée au téléphone. */
enum class MeasureMode { ROOM, CAR, IMPORT, STUDIO }

/** Courbe cible de la correction. */
enum class TargetKind {
    ROOM, FLAT, CAR,
    // Cibles pour écouteurs et casques (sprint 5), sur mesure de coupleur avec pavillon.
    HARMAN_IN_EAR_2019, HARMAN_IN_EAR_2019_NO_BASS, HARMAN_OVER_EAR_2018, HARMAN_OVER_EAR_2018_NO_BASS, DIFFUSE_FIELD,
}

/** Réglages d'une mesure en un point. Niveau par défaut −18 dBFS crête (revue du sprint 1). */
data class PointConfig(
    val sweepPeakDbfs: Double = -18.0,
    val sweepDurationS: Double = 6.0,
    val sweepsPerPoint: Int = 2,
)

/** Mesure d'un point : bruit de fond 2 s, puis les sweeps, puis analyse (US-04). */
interface PointMeasurer {
    /** Lance la mesure. Ne fait rien si une mesure est déjà en cours. */
    fun start(config: PointConfig, listener: Listener)

    /** Coupe le son immédiatement et abandonne (bouton Arrêt). Aucun rappel ne suit. */
    fun stop()

    interface Listener {
        /** [progress] de 0 à 1 dans l'étape en cours. */
        fun onStep(step: Step, progress: Float)
        fun onResult(result: PointResult)
        fun onError(message: String)
    }

    enum class Step { PREPARING, NOISE_FLOOR, SWEEP, ANALYSING }
}

/** Raison pour laquelle un point doit être refait. */
enum class PointIssue {
    /** Pic capté au-dessus de −3 dBFS : baisser le volume. */
    CLIPPING,
    /** Réponse pas assez au-dessus du bruit : RSB par fréquence < 20 dB quelque part sur 100 Hz–5 kHz. */
    LOW_SNR,
    /** Les sweeps d'un même point diffèrent trop : bruit parasite ou mouvement. */
    SWEEPS_MISMATCH,
    /** Le bruit de fond a changé entre avant et après : gain du micro qui bouge ou bruit extérieur. */
    GAIN_MOVED,
    /** Aucun sweep détecté dans l'enregistrement : enceinte éteinte ou volume à zéro. */
    NO_SIGNAL,
}

data class PointResult(
    /** Le point est exploitable (aucun [issues]). */
    val ok: Boolean,
    val issues: List<PointIssue>,
    /** Explication en français, prête à afficher (vide si ok). */
    val message: String,
    /** Grille de fréquences (Hz), 1/48 d'octave de 20 Hz à 20 kHz. */
    val freqsHz: DoubleArray,
    /** Réponse du point en dB, non lissée, normalisée à 0 dB sur 500 Hz–2 kHz. */
    val levelDb: DoubleArray,
    /** RSB minimal par fréquence sur 100 Hz–5 kHz, après déconvolution, lissé 1/6 d'octave, dB. */
    val snrDb: Double,
    /** Pic d'échantillon capté, dBFS. */
    val peakDbfs: Double,
    /** Plus grand écart entre les sweeps (dB, lissé 1/6 d'octave, sur 100 Hz–5 kHz). */
    val sweepMismatchDb: Double,
    /** Latence de la chaîne (Bluetooth compris), ms. */
    val latencyMs: Double,
    /** Dérive d'horloge estimée entre lecture et capture, ppm. */
    val clockDriftPpm: Double,
    /** Ajout sprint 5 (moteur) : réponse corrigée par la calibration du micro importée (US-16). */
    val micCalibrated: Boolean = false,
)

/** Un point mesuré et son poids (2 pour la place principale, par exemple). */
data class WeightedPoint(val label: String, val result: PointResult, val weight: Double = 1.0)

/** Un filtre de l'EQ calculé, pour l'affichage et l'édition. */
data class FilterInfo(val type: String, val freqHz: Double, val gainDb: Double, val q: Double)

/** Résultat de l'analyse de tous les points (US-05, US-07). Toutes les courbes sur [freqsHz]. */
data class RoomResult(
    val freqsHz: DoubleArray,
    /** Moyenne en énergie pondérée des points, lissée 1/6 d'octave, normalisée. */
    val averageDb: DoubleArray,
    /** Écart-type entre points à chaque fréquence (zone d'écart), dB. */
    val stdDevDb: DoubleArray,
    val targetDb: DoubleArray,
    /** Réponse des filtres de l'EQ calculé, SANS le préampli (gain global donné à part dans [preampDb]). */
    val correctionDb: DoubleArray,
    /** Résultat attendu : moyenne + correction (sans préampli, pour se comparer à la cible). */
    val predictedDb: DoubleArray,
    val preampDb: Double,
    val filters: List<FilterInfo>,
    /**
     * Bande utile, où la correction s'applique et où l'écart est évalué : 40 Hz–5 kHz sans calibration
     * du micro, relevée à la coupure basse de l'enceinte si elle est au-dessus de 40 Hz.
     */
    val correctionLowHz: Double,
    val correctionHighHz: Double,
    /** Coupure basse détectée de l'enceinte (−10 dB), ou null. */
    val speakerLowCutoffHz: Double?,
    val rmsErrorBeforeDb: Double,
    val rmsErrorAfterDb: Double,
    /** Profil au format Equalizer APO. */
    val equalizerApoText: String,
    /**
     * Ajout sprint 5 (moteur) : tous les points ont été corrigés par une calibration du micro ; la bande
     * corrigée est alors 20 Hz–20 kHz. Faux : micro non calibré, bande limitée (40 Hz–5 kHz).
     */
    val micCalibrated: Boolean = false,
    /**
     * Ajout sprint 7 (D35) : moyenne lissée pour le calcul (1/12 d'octave sous 300 Hz, 1/3 au-dessus), normalisée,
     * entrée exacte de l'EQ ; enregistrée avec le profil pour pouvoir changer de cible sans nouvelle mesure.
     */
    val averageForCorrectionDb: DoubleArray? = null,
)

/** Analyse multipoint et calcul de l'EQ. Implémentation : moteur acoustique. */
interface RoomAnalyzer {
    fun analyse(points: List<WeightedPoint>, target: TargetKind, mode: MeasureMode): RoomResult
}
