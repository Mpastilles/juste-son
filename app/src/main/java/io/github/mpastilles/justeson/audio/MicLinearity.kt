// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.audio

/**
 * Contract of the microphone linearity test (US-02), shared between the interface and the audio engine.
 * All [Listener] callbacks arrive on the main thread.
 */
interface MicLinearityRunner {
    /** Starts the test. Does nothing if a test is already running. */
    fun start(listener: Listener)

    /** Cuts the sound immediately and abandons the test (Stop button). No effect if nothing is running. */
    fun stop()

    interface Listener {
        fun onStep(step: Step)
        fun onResult(result: MicLinearityResult)
        fun onError(message: String)
    }

    enum class Step { PREPARING, NOISE_FLOOR, TONE_LOW, TONE_HIGH, ANALYSING }
}

enum class MicVerdict {
    /** Measured difference of 12 dB ± 0.5 dB: no active limiter. */
    LINEAR,
    /** Difference out of tolerance: a limiter or a gain control is acting. */
    LIMITER_DETECTED,
    /** The test sound is not far enough above the background noise to conclude: raise the volume. */
    TOO_QUIET,
    /** Captured peak above −3 dBFS: lower the speaker volume. */
    CLIPPING,
    /** Unusable measurement (parasitic noise, sound not detected…). */
    INCONCLUSIVE,
}

data class MicLinearityResult(
    val verdict: MicVerdict,
    /** Capture source used: "UNPROCESSED" or "VOICE_RECOGNITION". */
    val audioSource: String,
    /** The phone declares PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED. */
    val unprocessedSupported: Boolean,
    /** Effects found on the capture session and disabled (e.g. "AGC", "NS", "AEC"). */
    val effectsDisabled: List<String>,
    /** Captured level of the 1 kHz played at −24 dBFS, in dBFS. */
    val levelLowDbfs: Double,
    /** Captured level of the 1 kHz played at −12 dBFS, in dBFS. */
    val levelHighDbfs: Double,
    /** levelHighDbfs − levelLowDbfs; 12 dB expected. */
    val deltaDb: Double,
    /** Background noise measured before the sounds, in dBFS. */
    val noiseFloorDbfs: Double,
    /** Loudest sample peak captured, in dBFS. */
    val peakDbfs: Double,
    /** Name of the audio output used to play the sounds (e.g. name of the speaker). */
    val outputDeviceName: String,
)
