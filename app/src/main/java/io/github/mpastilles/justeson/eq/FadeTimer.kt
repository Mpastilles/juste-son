// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.eq

import java.util.Locale

/**
 * Timing of one fade, for the log only (pure, testable): real duration from the start of the first step to
 * the end of the last one, and time spent writing to the effect. Nothing is allocated per step.
 */
class FadeTimer(private val planned: Int, private val stepMs: Int) {
    private var steps = 0
    private var firstStartNs = 0L
    private var lastEndNs = 0L
    private var writeNs = 0L
    private var longestNs = 0L
    private var sent = 0

    val started: Boolean get() = steps > 0

    /** One step written between [startNs] and [endNs] (monotonic clock), [count] parameters sent. */
    fun step(startNs: Long, endNs: Long, count: Int) {
        if (steps == 0) firstStartNs = startNs
        steps++
        lastEndNs = endNs
        sent += count
        val d = endNs - startNs
        writeNs += d
        if (d > longestNs) longestNs = d
    }

    fun summary(): String =
        "$steps/$planned paliers, durée ${ms(lastEndNs - firstStartNs)} ms (prévu ${(planned - 1) * stepMs} ms + un palier), " +
            "écriture ${ms(writeNs)} ms au total ($sent envois), palier le plus long ${ms(longestNs)} ms"

    companion object {
        fun ms(ns: Long): String = String.format(Locale.ROOT, "%.1f", ns / 1e6)
    }
}
