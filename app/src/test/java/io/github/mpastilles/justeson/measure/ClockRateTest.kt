// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.measure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockRateTest {

    private fun series(rate: Double, seconds: Double, jitterNs: Long = 0): ClockRate.Series {
        val s = ClockRate.Series()
        var t = 0.0
        var k = 0
        while (t <= seconds) {
            val j = if (k % 2 == 0) jitterNs else -jitterNs
            s.add((1_000 + rate * t).toLong(), 5_000_000_000L + (t * 1e9).toLong() + j)
            t += 0.5
            k++
        }
        return s
    }

    /** Playback at 48 kHz whose position is counted at the A2DP output rate (44.1 kHz), within 10 ppm. */
    @Test
    fun positionAuDebitDeLaSortieNeDonnePlus88000Ppm() {
        val s = series(44_100.0 * (1 - 10e-6), 14.0, jitterNs = 200_000)
        val rate = ClockRate.framesPerSecond(s)!!
        val (ppm, ref) = ClockRate.ppm(rate, playback = true)
        assertEquals(44_100, ref)
        assertEquals(10.0, ppm, 3.0)
        assertTrue(ClockRate.describe(s, 48_000, playback = true).contains("comptées à 44100 Hz"))
    }

    @Test
    fun captureA48kHzLegerementRapide() {
        val s = series(48_000.0 * (1 + 14e-6), 14.0)
        val (ppm, ref) = ClockRate.ppm(ClockRate.framesPerSecond(s)!!, playback = false)
        assertEquals(48_000, ref)
        assertEquals(14.0, ppm, 1.0)
        assertFalse(ClockRate.describe(s, 48_000, playback = false).contains("comptées"))
    }

    /** Timestamp not renewed (position frozen after the end of the sound): reading ignored. */
    @Test
    fun releveFigeIgnoreEtSerieTropCourte() {
        val s = ClockRate.Series()
        s.add(48_000, 1_000_000_000)
        s.add(48_000, 2_000_000_000)
        s.add(96_000, 1_000_000_000)
        assertEquals(1, s.frames.size)
        assertNull(ClockRate.framesPerSecond(s))
        assertEquals("?", ClockRate.describe(s, 48_000, playback = true))
    }
}
