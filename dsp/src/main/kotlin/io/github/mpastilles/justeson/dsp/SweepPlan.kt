// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import java.util.Locale
import kotlin.math.roundToInt

/**
 * Sound sequence of the measurement of a point (US-04).
 *
 * Playback: [wakeS] of silence (waking up the Bluetooth A2DP link), [noiseS] of silence during which
 * the background noise is measured, then [sweepsPerPoint] sweeps separated by [gapS] of silence (room
 * tail), then [decayS] + [noiseAfterS] of silence (background noise after the sweeps).
 * The recording starts before playback and continues [maxLatencyS] after it: the Bluetooth
 * latency (390 to 970 ms measured in sprint 1) does not need to be known, it is searched
 * up to [maxLatencyS].
 *
 * Default duration: 18.5 s of playback, 20.75 s of recording.
 */
data class SweepPlan(
    val sampleRate: Int = 48_000,
    val sweepDurationS: Double = 6.0,
    val sweepPeakDbfs: Double = -18.0,
    val sweepsPerPoint: Int = 2,
    val wakeS: Double = 1.0,
    val noiseS: Double = 2.0,
    /** Silence between two sweeps: ≥ 1.1 s (1 s analysis window after each sweep). */
    val gapS: Double = 1.5,
    /** Wait after the last sweep before measuring the noise again (room tail). */
    val decayS: Double = 0.5,
    val noiseAfterS: Double = 1.5,
    /** Largest latency searched, and recording duration after the end of playback. */
    val maxLatencyS: Double = 2.0,
) {
    init {
        require(sweepsPerPoint in 1..8) { "1 à 8 sweeps par point" }
        require(sweepDurationS in 1.0..20.0)
        require(wakeS >= 0.0 && noiseS >= 0.5 && gapS >= 1.1 && decayS >= 0.2 && noiseAfterS >= 0.5)
        require(maxLatencyS in 0.5..5.0)
        require(sweepDurationS + gapS > maxLatencyS) { "les sweeps doivent être plus espacés que la latence cherchée" }
    }

    val sweep: ExpSweep get() = ExpSweep(sampleRate = sampleRate, durationS = sweepDurationS, peakDbfs = sweepPeakDbfs)

    val sweepLength: Int get() = (sweepDurationS * sampleRate).roundToInt()

    private fun s(seconds: Double) = (seconds * sampleRate).roundToInt()

    /** Spacing between the starts of two successive sweeps, in samples. */
    val sweepSpacing: Int get() = sweepLength + s(gapS)

    /** Start of sweep [k] in the played signal, in samples. */
    fun sweepStart(k: Int): Int {
        require(k in 0 until sweepsPerPoint)
        return s(wakeS + noiseS) + k * sweepSpacing
    }

    val playbackLength: Int get() = sweepStart(sweepsPerPoint - 1) + sweepLength + s(decayS + noiseAfterS)

    /** Recording duration to keep after the end of playback. */
    val recordAfterPlayback: Int get() = s(maxLatencyS)

    /** Signal to play, as floats from −1 to 1. */
    fun playback(): DoubleArray {
        val out = DoubleArray(playbackLength)
        val x = sweep.generate()
        for (k in 0 until sweepsPerPoint) x.copyInto(out, sweepStart(k))
        return out
    }

    /** Same signal as [playback], in single precision for the audio output, without the double-precision copy. */
    fun playbackFloat(): FloatArray {
        val out = FloatArray(playbackLength)
        val x = sweep.generate()
        for (k in 0 until sweepsPerPoint) {
            val at = sweepStart(k)
            for (i in x.indices) out[at + i] = x[i].toFloat()
        }
        return out
    }

    /** Text description for the WAV comment, read back by [fromComment]. */
    fun toComment(playStartIndex: Int): String = String.format(
        Locale.ROOT,
        "juste-son point v1; fs=%d; sweepS=%s; peakDbfs=%s; sweeps=%d; wakeS=%s; noiseS=%s; gapS=%s; " +
            "decayS=%s; noiseAfterS=%s; maxLatencyS=%s; playStart=%d",
        sampleRate, sweepDurationS, sweepPeakDbfs, sweepsPerPoint, wakeS, noiseS, gapS,
        decayS, noiseAfterS, maxLatencyS, playStartIndex,
    )

    companion object {
        /** Reads back the plan and the playback start index written by [toComment], or null. */
        fun fromComment(comment: String?): Pair<SweepPlan, Int>? {
            if (comment == null || !comment.startsWith("juste-son point v1")) return null
            val kv = comment.split(';').drop(1).mapNotNull { part ->
                val i = part.indexOf('=')
                if (i < 0) null else part.substring(0, i).trim() to part.substring(i + 1).trim()
            }.toMap()
            return runCatching {
                SweepPlan(
                    sampleRate = kv.getValue("fs").toInt(),
                    sweepDurationS = kv.getValue("sweepS").toDouble(),
                    sweepPeakDbfs = kv.getValue("peakDbfs").toDouble(),
                    sweepsPerPoint = kv.getValue("sweeps").toInt(),
                    wakeS = kv.getValue("wakeS").toDouble(),
                    noiseS = kv.getValue("noiseS").toDouble(),
                    gapS = kv.getValue("gapS").toDouble(),
                    decayS = kv.getValue("decayS").toDouble(),
                    noiseAfterS = kv.getValue("noiseAfterS").toDouble(),
                    maxLatencyS = kv.getValue("maxLatencyS").toDouble(),
                ) to kv.getValue("playStart").toInt()
            }.getOrNull()
        }
    }
}
