// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.eq

import io.github.mpastilles.justeson.dsp.DpEqSettings
import java.util.Locale
import kotlin.math.abs

/**
 * Compares what the app wrote to the audio effect with what the effect gives back (D75). It tells what the effect
 * STORES, not what it does to the sound: only the measurement tells that. Pure, testable on the JVM.
 */
object EffectReadback {
    /** One band read back; [enabled] false = the effect holds it but does not use it. */
    data class Band(val enabled: Boolean, val cutoffHz: Float, val gainDb: Float)

    private const val GAIN_TOLERANCE_DB = 0.05f
    private const val CUTOFF_TOLERANCE = 0.001f

    fun matches(cutoffHz: Float, gainDb: Float, read: Band): Boolean =
        read.enabled && abs(read.gainDb - gainDb) <= GAIN_TOLERANCE_DB &&
            abs(read.cutoffHz - cutoffHz) <= CUTOFF_TOLERANCE * cutoffHz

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

    private fun pair(hz: Float, db: Float) = String.format(Locale.ROOT, "%.1f:%.1f", hz, db)
}
