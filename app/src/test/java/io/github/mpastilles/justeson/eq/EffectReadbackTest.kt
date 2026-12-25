// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.eq

import io.github.mpastilles.justeson.dsp.DpBand
import io.github.mpastilles.justeson.dsp.DpEqSettings
import org.junit.Assert.assertEquals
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

    @Test fun missingBands() =
        assertEquals("channel 0: 2 bands read, 3 written", EffectReadback.compare(0, written, read().take(2)))
}
