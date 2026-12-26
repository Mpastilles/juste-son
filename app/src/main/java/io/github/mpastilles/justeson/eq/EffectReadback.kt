// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.eq

import io.github.mpastilles.justeson.dsp.DpEqSettings
import io.github.mpastilles.justeson.dsp.DynamicsProcessingMapper
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Compares what the app wrote to the audio effect with what the effect gives back (D75). It tells what the effect
 * STORES, not what it does to the sound: only the measurement tells that. Pure, testable on the JVM.
 */
object EffectReadback {
    /** One band read back; [enabled] false = the effect holds it but does not use it. */
    data class Band(val enabled: Boolean, val cutoffHz: Float, val gainDb: Float)

    private const val GAIN_TOLERANCE_DB = 0.05f
    private const val CUTOFF_TOLERANCE = 0.001f

    /**
     * Highest cutoff a Pixel 8 Pro lets through (D82). At 88.2 kHz and above, the last bands go higher and are brought down
     * to it: only sounds nobody hears differ, so this is no difference.
     */
    private const val INAUDIBLE_HZ = 24_000f

    fun matches(cutoffHz: Float, gainDb: Float, read: Band): Boolean =
        read.enabled && abs(read.gainDb - gainDb) <= GAIN_TOLERANCE_DB &&
            (abs(read.cutoffHz - cutoffHz) <= CUTOFF_TOLERANCE * cutoffHz || (cutoffHz >= INAUDIBLE_HZ && read.cutoffHz >= INAUDIBLE_HZ))

    /** Bands as "upper edge Hz:gain dB". */
    fun bands(s: DpEqSettings): String = s.bands.joinToString(" ") { pair(it.cutoffHz, it.gainDb) }

    /** One line for a channel: all the bands identical, or the list of those that differ. */
    fun compare(channel: Int, written: DpEqSettings, read: List<Band>): String {
        if (read.size != written.bands.size) return "channel $channel: ${read.size} bands read, ${written.bands.size} written"
        val bad = written.bands.indices.filter { !matches(written.bands[it].cutoffHz, written.bands[it].gainDb, read[it]) }
        if (bad.isEmpty()) return "channel $channel: ${read.size} bands read back, all as written"
        return "channel $channel: ${bad.size} of ${read.size} bands DIFFER (band written>read): " + bad.joinToString(" ") { i ->
            val w = written.bands[i]
            "#$i ${pair(w.cutoffHz, w.gainDb)}>${pair(read[i].cutoffHz, read[i].gainDb)}${if (read[i].enabled) "" else "(off)"}"
        }
    }

    /**
     * Whether the effect kept what it was asked (D79): null if so, else what differs. Some phones silently keep other
     * settings. The block duration only matters through the FFT size it gives at the mixer rate, which is twice the
     * upper edge of the last band [written].
     */
    fun problem(written: DpEqSettings, askedBlockMs: Float, heldBlockMs: Float, read: List<Band>): String? {
        val rate = (written.bands.last().cutoffHz * 2.0).roundToInt()
        val asked = DynamicsProcessingMapper.fftSizeAt(rate, askedBlockMs)
        val held = DynamicsProcessingMapper.fftSizeAt(rate, heldBlockMs)
        val bad = written.bands.indices.count { i ->
            val w = written.bands[i]
            read.getOrNull(i)?.let { matches(w.cutoffHz, w.gainDb, it) } != true
        }
        val out = ArrayList<String>()
        if (held != asked) out += String.format(Locale.ROOT, "block %.1f ms instead of %.1f", heldBlockMs, askedBlockMs)
        if (bad > 0) out += "$bad of ${written.bands.size} bands differ"
        return out.joinToString(", ").ifEmpty { null }
    }

    /** Same question for the classic equalizer (D82): [readMb] in millibels, null if it could not be read. */
    fun classicProblem(written: DpEqSettings, readMb: List<Int>?): String? = when {
        written.classicDb.isEmpty() -> null
        readMb == null -> "classic equalizer missing"
        readMb != written.classicDb.map { it * 100 } -> "classic equalizer holds $readMb mB instead of ${written.classicDb} dB"
        else -> null
    }

    private fun pair(hz: Float, db: Float) = String.format(Locale.ROOT, "%.1f:%.1f", hz, db)
}
