// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * End-of-measurement chime: tells the person who left the room during the countdown that they can come back.
 * Rising C–E–G when the point is accepted, falling G–C when it is refused or failed (to be redone).
 *
 * Played after the recording, never during it. Peak at −24 dBFS, 12 dB below the sweep ([ExpSweep]): audible
 * from the next room at the measurement volume without startling. Notes between 520 and 1,570 Hz, reproduced by
 * any speaker. Each note: 5 ms attack, exponential decay, 10 ms release to zero (no click).
 */
object Chime {
    const val PEAK_DBFS = -24.0

    /** Silence before the first note: the Bluetooth link may need a moment before the first samples are heard. */
    const val LEAD_IN_S = 0.25

    private data class Note(val hz: Double, val startS: Double, val durationS: Double)

    private val OK = listOf(Note(1046.50, 0.0, 0.35), Note(1318.51, 0.15, 0.35), Note(1567.98, 0.30, 0.6))
    private val RETRY = listOf(Note(783.99, 0.0, 0.4), Note(523.25, 0.25, 0.7))

    /** Mono samples in [−1, 1] at [sampleRate]; [ok] = point accepted. */
    fun render(ok: Boolean, sampleRate: Int = 48_000): DoubleArray {
        require(sampleRate > 0)
        val notes = if (ok) OK else RETRY
        val lead = (LEAD_IN_S * sampleRate).toInt()
        val endS = notes.maxOf { it.startS + it.durationS }
        val out = DoubleArray(lead + (endS * sampleRate).toInt() + 1)
        val attack = 0.005 * sampleRate
        val release = 0.010 * sampleRate
        for (n in notes) {
            val start = lead + (n.startS * sampleRate).toInt()
            val len = (n.durationS * sampleRate).toInt()
            val tau = n.durationS / 4.0 * sampleRate
            for (i in 0 until len) {
                val env = min(1.0, i / attack) * exp(-i / tau) * min(1.0, (len - 1 - i) / release)
                out[start + i] += env * sin(2.0 * PI * n.hz * i / sampleRate)
            }
        }
        // Normalized so the peak (where notes overlap) is exactly PEAK_DBFS.
        val peak = out.maxOf { kotlin.math.abs(it) }
        val gain = 10.0.pow(PEAK_DBFS / 20.0) / peak
        for (i in out.indices) out[i] *= gain
        return out
    }
}
