// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.measure

import io.github.mpastilles.justeson.dsp.SweepPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnderrunWatchTest {
    private val plan = SweepPlan(sweepsPerPoint = 2)
    private val fs = plan.sampleRate

    /** Reads the counter every 20 ms over the whole playback; the counter goes up by one at each time of [holesS]. */
    private fun play(vararg holesS: Double) = UnderrunWatch(plan).also { w ->
        for (frame in 0..plan.playbackLength step fs / 50) w.sample(frame, holesS.count { it * fs <= frame })
    }

    @Test
    fun noHoleNoWarning() = assertNull(play().warning())

    /** Before the first sweep (waking up the output) and after the last one (end of the sound): not a defect. */
    @Test
    fun holesOutsideTheSweepsAreIgnored() = assertNull(play(0.0, 0.5, 2.5, 17.0, 18.4).warning())

    @Test
    fun holesArePlacedInTheirSweep() {
        // Sweeps from 3 to 9 s and from 10.5 to 16.5 s.
        val w = play(1.0, 5.0, 9.7, 13.0)
        assertEquals(listOf(0, null, 1), w.holes.map { it.sweep })
        assertEquals(3, w.total)
        assertTrue(w.warning()!!.contains("3 sous-alimentation(s)") && w.warning()!!.contains("5.00 s (sweep 1)"))
    }

    /** Hole at the very end of the last sweep, only seen at the next reading: counted. */
    @Test
    fun holeAtTheEndOfTheLastSweepCounts() = assertEquals(listOf<Int?>(1), play(16.495).holes.map { it.sweep })

    @Test
    fun severalHolesBetweenTwoReadingsAreAllCounted() {
        val w = UnderrunWatch(plan)
        w.sample(4 * fs, 2)
        w.sample(4 * fs + 960, 5)
        assertEquals(3, w.total)
    }
}
