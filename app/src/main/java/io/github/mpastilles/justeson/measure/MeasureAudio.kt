// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.measure

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.util.Log
import kotlin.math.max

/**
 * Audio inputs/outputs of the measurement: same settings as the microphone test
 * (audio/MicLinearityTester, validated in sprint 1), copied here so as not to touch the microphone test.
 * To be factored out when both have been validated on several phones.
 */
internal object MeasureAudio {
    const val TAG = "JusteSon/Measure"

    class Capture(val record: AudioRecord, val sourceName: String, val isFloat: Boolean)

    /** UNPROCESSED if the phone declares it, otherwise VOICE_RECOGNITION; float if possible, otherwise 16 bits. */
    @SuppressLint("MissingPermission") // permission checked by the caller
    fun openCapture(sampleRate: Int, unprocessedSupported: Boolean): Capture? {
        val sources = buildList {
            if (unprocessedSupported) add(MediaRecorder.AudioSource.UNPROCESSED to "UNPROCESSED")
            add(MediaRecorder.AudioSource.VOICE_RECOGNITION to "VOICE_RECOGNITION")
        }
        for ((source, name) in sources) {
            for (encoding in intArrayOf(AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_16BIT)) {
                val bytes = if (encoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
                val min = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, encoding)
                if (min <= 0) continue
                val r = try {
                    AudioRecord.Builder()
                        .setAudioSource(source)
                        .setAudioFormat(
                            AudioFormat.Builder().setEncoding(encoding).setSampleRate(sampleRate)
                                .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build(),
                        )
                        .setBufferSizeInBytes(max(min * 4, sampleRate / 2 * bytes))
                        .build()
                } catch (e: Exception) {
                    Log.w(TAG, "capture $name/$encoding refusée : ${e.message}")
                    null
                } ?: continue
                if (r.state == AudioRecord.STATE_INITIALIZED) return Capture(r, name, encoding == AudioFormat.ENCODING_PCM_FLOAT)
                r.release()
            }
        }
        return null
    }

    /** Creates and disables AGC, noise suppression and echo cancellation if they exist on the session. */
    fun disableEffects(sessionId: Int, keep: MutableList<AudioEffect>): List<String> {
        val names = mutableListOf<String>()
        fun tryDisable(name: String, available: Boolean, create: () -> AudioEffect?) {
            if (!available) return
            val fx = runCatching { create() }.getOrNull() ?: return
            keep += fx
            val status = runCatching { fx.setEnabled(false) }.getOrDefault(AudioEffect.ERROR)
            if (status == AudioEffect.SUCCESS && !fx.enabled) names += name
            else Log.w(TAG, "$name présent mais non désactivé (code $status)")
        }
        tryDisable("AGC", AutomaticGainControl.isAvailable()) { AutomaticGainControl.create(sessionId) }
        tryDisable("NS", NoiseSuppressor.isAvailable()) { NoiseSuppressor.create(sessionId) }
        tryDisable("AEC", AcousticEchoCanceler.isAvailable()) { AcousticEchoCanceler.create(sessionId) }
        return names
    }

    /** Media output as mono float, streamed. */
    fun openTrack(sampleRate: Int): AudioTrack {
        val min = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(max(min, sampleRate / 4 * 4))
            .build()
            .also { check(it.state == AudioTrack.STATE_INITIALIZED) { "sortie audio indisponible" } }
    }
}
