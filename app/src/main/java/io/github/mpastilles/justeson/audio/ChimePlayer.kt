// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import io.github.mpastilles.justeson.dsp.Chime
import kotlin.concurrent.thread

/**
 * Plays the end-of-measurement chime ([Chime]) on the media output, the same as the measurement, in the
 * background. To be called only once the recording is over: the chime never ends up in a measurement.
 */
object ChimePlayer {
    private const val TAG = "JusteSon/Measure"
    private const val SAMPLE_RATE = 48_000

    fun play(ok: Boolean) {
        thread(name = "chime", isDaemon = true) {
            val samples = Chime.render(ok, SAMPLE_RATE).let { d -> FloatArray(d.size) { d[it].toFloat() } }
            val track = try {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
                    )
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(samples.size * 4)
                    .build()
            } catch (e: Exception) {
                Log.w(TAG, "fin de mesure : mélodie non jouée (${e.message})")
                return@thread
            }
            try {
                track.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
                track.play()
                Thread.sleep(samples.size * 1000L / SAMPLE_RATE + 300)
            } catch (e: Exception) {
                Log.w(TAG, "fin de mesure : mélodie interrompue (${e.message})")
            } finally {
                runCatching { track.stop() }
                track.release()
            }
        }
    }
}
