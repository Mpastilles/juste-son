// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.audio

/**
 * Contrat du test de linéarité du micro (US-02), partagé entre l'interface et le moteur audio.
 * Tous les rappels du [Listener] arrivent sur le thread principal.
 */
interface MicLinearityRunner {
    /** Lance le test. Ne fait rien si un test est déjà en cours. */
    fun start(listener: Listener)

    /** Coupe le son immédiatement et abandonne le test (bouton Arrêt). Sans effet si rien ne tourne. */
    fun stop()

    interface Listener {
        fun onStep(step: Step)
        fun onResult(result: MicLinearityResult)
        fun onError(message: String)
    }

    enum class Step { PREPARING, NOISE_FLOOR, TONE_LOW, TONE_HIGH, ANALYSING }
}

enum class MicVerdict {
    /** Écart mesuré de 12 dB ± 0,5 dB : aucun limiteur actif. */
    LINEAR,
    /** Écart hors tolérance : un limiteur ou un contrôle de gain agit. */
    LIMITER_DETECTED,
    /** Le son de test n'est pas assez au-dessus du bruit de fond pour conclure : monter le volume. */
    TOO_QUIET,
    /** Pic capté au-dessus de −3 dBFS : baisser le volume de l'enceinte. */
    CLIPPING,
    /** Mesure inexploitable (bruit parasite, son non détecté…). */
    INCONCLUSIVE,
}

data class MicLinearityResult(
    val verdict: MicVerdict,
    /** Source de capture utilisée : "UNPROCESSED" ou "VOICE_RECOGNITION". */
    val audioSource: String,
    /** Le téléphone déclare PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED. */
    val unprocessedSupported: Boolean,
    /** Effets trouvés sur la session de capture et désactivés (ex. "AGC", "NS", "AEC"). */
    val effectsDisabled: List<String>,
    /** Niveau capté du 1 kHz joué à −24 dBFS, en dBFS. */
    val levelLowDbfs: Double,
    /** Niveau capté du 1 kHz joué à −12 dBFS, en dBFS. */
    val levelHighDbfs: Double,
    /** levelHighDbfs − levelLowDbfs ; 12 dB attendus. */
    val deltaDb: Double,
    /** Bruit de fond mesuré avant les sons, en dBFS. */
    val noiseFloorDbfs: Double,
    /** Pic d'échantillon le plus fort capté, en dBFS. */
    val peakDbfs: Double,
    /** Nom de la sortie audio utilisée pour jouer les sons (ex. nom de l'enceinte). */
    val outputDeviceName: String,
)
