// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

/*
 * Contrat du sprint 5 (côté calcul) : import de fichiers et EQ d'écouteurs / casques.
 * Implémentation : moteur acoustique. Pur Kotlin, sans Android.
 */

/** Format d'un fichier importé. */
enum class ImportFormat {
    /** CSV ou TXT fréquence / dB (AutoEq, Squiglink, mesure perso). */
    FREQUENCY_RESPONSE,
    /** Export texte REW (fréquence, niveau, phase). */
    REW,
    /** FRD (fréquence, niveau, phase). */
    FRD,
    /** ParametricEQ.txt (Equalizer APO / AutoEq) : filtres déjà calculés. */
    PARAMETRIC_EQ,
    /** Calibration de micro (.cal / .txt, type UMIK) : écart du micro par fréquence. */
    MIC_CALIBRATION,
}

/**
 * Résultat d'un import. [warnings] est le texte français par défaut (journaux, tests) ; l'application affiche
 * plutôt [warningIssues], traduits dans la langue choisie.
 */
sealed class ImportResult {
    abstract val warnings: List<String>
    abstract val warningIssues: List<ImportIssue>

    /** Réponse en fréquence sur la grille 1/48 d'octave 20 Hz–20 kHz, normalisée à 0 dB à 1 kHz. */
    data class Response(val format: ImportFormat, val response: FrequencyResponse, override val warnings: List<String>, override val warningIssues: List<ImportIssue> = emptyList()) : ImportResult()

    /** Profil déjà calculé (ParametricEQ.txt). */
    data class Profile(val profile: EqProfile, override val warnings: List<String>, override val warningIssues: List<ImportIssue> = emptyList()) : ImportResult()

    /** Calibration de micro sur la grille (dB à retrancher de la mesure), sensibilité éventuelle. */
    data class Calibration(
        val response: FrequencyResponse,
        val sensitivityDb: Double?,
        override val warnings: List<String>,
        override val warningIssues: List<ImportIssue> = emptyList(),
        /** Plage réellement couverte par le fichier (Hz) ; hors de cette plage, la courbe prolonge la valeur du bord. */
        val coverageLowHz: Double = 20.0,
        val coverageHighHz: Double = 20_000.0,
    ) : ImportResult()

    /** Fichier illisible ou incohérent : [message] (français) dit pourquoi ; [issue] porte la cause pour la traduire. */
    data class Failure(
        val message: String,
        override val warnings: List<String> = emptyList(),
        override val warningIssues: List<ImportIssue> = emptyList(),
        val issue: ImportIssue? = null,
    ) : ImportResult()
}

/** Lecture des fichiers. [fileName] sert d'indice (extension) ; [hint] force le format. */
interface FileImporter {
    fun detect(fileName: String, text: String): ImportFormat?
    fun import(fileName: String, text: String, hint: ImportFormat? = null): ImportResult
}

/** Cible pour écouteurs et casques (mesures sur coupleur avec pavillon, type GRAS 43AG / 45CA). */
/** Défauts : HARMAN_IN_EAR_2019 (écouteurs), HARMAN_OVER_EAR_2018 (casques) — D30. */
enum class HeadphoneTarget {
    HARMAN_IN_EAR_2019, HARMAN_IN_EAR_2019_NO_BASS,
    HARMAN_OVER_EAR_2018, HARMAN_OVER_EAR_2018_NO_BASS,
    DIFFUSE_FIELD, FLAT,
}

/** EQ inverse d'écouteurs / casque, sur 20 Hz–20 kHz. */
class HeadphoneEqResult(
    val profile: EqProfile,
    val freqs: DoubleArray,
    val measuredDb: DoubleArray,
    val targetDb: DoubleArray,
    /** Mesure + filtres (sans préampli), pour comparer à la cible. */
    val predictedDb: DoubleArray,
    val rmsErrorBeforeDb: Double,
    val rmsErrorAfterDb: Double,
)

interface HeadphoneEqDesign {
    /** Courbe cible sur [freqs] (dB, normalisée comme la mesure). */
    fun target(target: HeadphoneTarget, freqs: DoubleArray): DoubleArray
    fun design(measured: FrequencyResponse, target: HeadphoneTarget): HeadphoneEqResult
}
