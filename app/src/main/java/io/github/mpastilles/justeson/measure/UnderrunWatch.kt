// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.measure

import io.github.mpastilles.justeson.dsp.SweepPlan
import java.util.Locale

/**
 * Playback underruns (the output ran out of data: a hole in the sound) between the start of the first sweep and the end
 * of the last one. Those of the start-up silence and the one that ends the sound do not count.
 *
 * Fed about every 20 ms with the playback position and the counter of the track; a hole is therefore placed at the first
 * reading that shows it. Pure calculation, no Android: tested on the JVM.
 */
class UnderrunWatch(private val plan: SweepPlan) {

    /** [count] underruns seen at playback position [frame]; [sweep] (from 0) hit, or null: silence between two sweeps. */
    data class Hole(val frame: Int, val count: Int, val sweep: Int?)

    private val from = plan.sweepStart(0)
    private val to = plan.sweepStart(plan.sweepsPerPoint - 1) + plan.sweepLength
    private var last = -1
    private var finished = false
    private val found = mutableListOf<Hole>()

    val holes: List<Hole> get() = found
    val total: Int get() = found.sumOf { it.count }

    /** [frame]: playback position of the track; [underruns]: its counter since it was created. */
    fun sample(frame: Int, underruns: Int) {
        if (finished) return
        if (last >= 0 && frame >= from && underruns > last) {
            // Seen at the first reading after the last sweep: it may have hit its end.
            val at = minOf(frame, to - 1)
            found += Hole(at, underruns - last, (0 until plan.sweepsPerPoint).firstOrNull { at - plan.sweepStart(it) in 0 until plan.sweepLength })
        }
        last = underruns
        if (frame >= to) finished = true
    }

    /** Warning for the log, or null if the sound had no hole. */
    fun warning(): String? = if (found.isEmpty()) null else
        "AVERTISSEMENT : $total sous-alimentation(s) de la lecture entre le premier et le dernier sweep : " +
            found.joinToString(", ") {
                String.format(Locale.ROOT, "%d à %.2f s (%s)", it.count, it.frame.toDouble() / plan.sampleRate,
                    it.sweep?.let { k -> "sweep ${k + 1}" } ?: "silence entre deux sweeps")
            }
}
