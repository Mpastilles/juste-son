// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.eq

import io.github.mpastilles.justeson.dsp.DpBand
import io.github.mpastilles.justeson.dsp.DpEqSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectReadbackTest {
    private val written = DpEqSettings(0f, listOf(DpBand(50f, 0f), DpBand(100f, -11f), DpBand(24_000f, -2f)))
    private fun read() = written.bands.map { EffectReadback.Band(true, it.cutoffHz, it.gainDb) }

    @Test fun identicalBands() =
        assertEquals("channel 0: 3 bands read back, all as written", EffectReadback.compare(0, written, read()))

    @Test fun differentBandsAreListed() {
        val r = read().toMutableList()
        r[1] = EffectReadback.Band(true, 100f, 0f)
        r[2] = r[2].copy(enabled = false)
        assertEquals(
            "channel 1: 2 of 3 bands DIFFER (band written>read): #1 100.0:-11.0>100.0:0.0 #2 24000.0:-2.0>24000.0:-2.0(off)",
            EffectReadback.compare(1, written, r),
        )
    }

    @Test fun movedCutoffIsSeen() {
        val r = read().toMutableList()
        r[0] = EffectReadback.Band(true, 46f, 0f)
        assertTrue(EffectReadback.compare(0, written, r).contains("#0 50.0:0.0>46.0:0.0"))
    }

    @Test fun settingsKeptGiveNoProblem() {
        assertNull(EffectReadback.problem(written, 153.6f, 153.6f, read()))
        // Slightly different duration, same 8192-point FFT: same effect on the sound.
        assertNull(EffectReadback.problem(written, 153.6f, 150f, read()))
    }

    /** Pixel 8 Pro, Android 17 (26/12/2026): default block kept, bands beyond the 32nd off, the 32nd overwritten (D79). */
    @Test fun pixelThatKeepsHalfTheBands() {
        val asked = DpEqSettings(-0.6f, (1..64).map { DpBand(it * 375f, -it / 10f) })
        val held = asked.bands.mapIndexed { i, b ->
            when {
                i < 31 -> EffectReadback.Band(true, b.cutoffHz, b.gainDb)
                i == 31 -> EffectReadback.Band(true, 24_000f, asked.bands.last().gainDb)
                else -> EffectReadback.Band(false, 0f, 0f)
            }
        }
        assertEquals("block 10.0 ms instead of 153.6, 33 of 64 bands differ", EffectReadback.problem(asked, 153.6f, 10f, held))
    }

    @Test fun bandsNotReadAreAProblem() =
        assertEquals("1 of 3 bands differ", EffectReadback.problem(written, 153.6f, 153.6f, read().take(2)))

    @Test fun missingBands() =
        assertEquals("channel 0: 2 bands read, 3 written", EffectReadback.compare(0, written, read().take(2)))

    /** Pixel 8 Pro at 96 kHz (D82): cutoffs brought down to 24 kHz are not heard; any other difference still counts. */
    @Test fun cutoffsAbove24kHzBroughtDown() {
        val w = DpEqSettings(0f, listOf(DpBand(400f, -3f), DpBand(12_000f, 1f), DpBand(30_000f, 0f), DpBand(48_000f, 0f)))
        fun read(second: Float, last: Float, lastGain: Float = 0f) = listOf(
            EffectReadback.Band(true, 400f, -3f), EffectReadback.Band(true, second, 1f),
            EffectReadback.Band(true, 24_000f, 0f), EffectReadback.Band(true, last, lastGain),
        )
        assertNull(EffectReadback.problem(w, 10f, 10f, read(12_000f, 24_000f)))
        assertEquals("1 of 4 bands differ", EffectReadback.problem(w, 10f, 10f, read(11_000f, 24_000f)))
        assertEquals("1 of 4 bands differ", EffectReadback.problem(w, 10f, 10f, read(12_000f, 20_000f)))
        assertEquals("1 of 4 bands differ", EffectReadback.problem(w, 10f, 10f, read(12_000f, 24_000f, lastGain = 2f)))
    }
}
