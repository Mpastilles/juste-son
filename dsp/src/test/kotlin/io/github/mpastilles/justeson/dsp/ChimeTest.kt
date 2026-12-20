// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.abs
import kotlin.math.log10
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ChimeTest {
    private val sr = 48_000

    @Test
    fun peakIsTwelveDbBelowTheSweep() {
        for (ok in listOf(true, false)) {
            val peak = 20 * log10(Chime.render(ok, sr).maxOf { abs(it) })
            assertEquals(Chime.PEAK_DBFS, peak, 0.01)
            assertEquals(12.0, ExpSweep().peakDbfs - peak, 0.01)
        }
    }

    @Test
    fun startsWithSilenceAndEndsAtZero() {
        for (ok in listOf(true, false)) {
            val s = Chime.render(ok, sr)
            val lead = (Chime.LEAD_IN_S * sr).toInt()
            assertTrue((0 until lead).all { s[it] == 0.0 }, "silence before the first note")
            // No click at the end: last sample at zero; last 10 ms (release) under 3 % of the peak (decay to about −35 dB).
            val peak = s.maxOf { abs(it) }
            assertEquals(0.0, s.last(), 1e-12)
            assertTrue(s.takeLast(sr / 100).all { abs(it) < peak * 0.03 }, "fades out")
            assertTrue(s.size in sr..2 * sr, "about one second: ${s.size}")
        }
    }

    @Test
    fun noClickAtNoteStarts() {
        // Largest jump between two samples stays that of a sine at the highest note (no step).
        for (ok in listOf(true, false)) {
            val s = Chime.render(ok, sr)
            val maxStep = (1 until s.size).maxOf { abs(s[it] - s[it - 1]) }
            val peak = s.maxOf { abs(it) }
            assertTrue(maxStep < peak * 2 * Math.PI * 1600 / sr * 1.5, "step $maxStep")
        }
    }

    /** Zero crossings per second over [from, to) s after the lead-in: twice the dominant frequency. */
    private fun pitch(s: DoubleArray, from: Double, to: Double): Double {
        val a = ((Chime.LEAD_IN_S + from) * sr).toInt()
        val b = ((Chime.LEAD_IN_S + to) * sr).toInt()
        var z = 0
        for (i in a + 1 until b) if ((s[i - 1] < 0) != (s[i] < 0)) z++
        return z / 2.0 / (to - from)
    }

    @Test
    fun acceptedRisesRetryFalls() {
        val ok = Chime.render(true, sr)
        assertEquals(1046.5, pitch(ok, 0.02, 0.14), 15.0)
        assertTrue(pitch(ok, 0.5, 0.8) > 1500.0)
        val retry = Chime.render(false, sr)
        assertEquals(784.0, pitch(retry, 0.02, 0.24), 15.0)
        assertTrue(pitch(retry, 0.5, 0.8) < 560.0)
    }
}
