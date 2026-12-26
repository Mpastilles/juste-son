// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.eq

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectProbeTest {
    @Test fun settingsKept() = assertEquals(
        "session 0 block 153.6 ms, 32 bands, PRE_EQ, favors frequency: KEPT, holds block 153.6 ms, 32 bands (32 as written), favors frequency",
        EffectProbe.line("session 0", EffectProbe.Case(153.6f), EffectProbe.Held(153.6f, 32, false, 32)),
    )

    /** Pixel 8 Pro: default block, and bands reported but not kept. */
    @Test fun settingsChanged() {
        val c = EffectProbe.Case(153.6f, bands = 64)
        assertTrue(EffectProbe.line("x", c, EffectProbe.Held(10f, 64, false, 31)).contains("CHANGED, holds block 10.0 ms, 64 bands (31 as written)"))
        assertTrue(EffectProbe.line("x", c, EffectProbe.Held(153.6f, 64, false, 31)).contains("CHANGED"))
    }

    @Test fun edgesRiseTo20kHz() {
        for (n in listOf(1, 10, 32, 64)) {
            val e = EffectProbe.edges(n)
            assertEquals(n, e.size)
            assertEquals(20_000f, e.last(), 1f)
            assertTrue(e.zipWithNext().all { (a, b) -> a < b })
        }
    }

    /** The settings of the app are among those tried, alone and turned on. */
    @Test fun settingsOfTheAppAreTried() {
        val ms = EqEngineSettings.blockMs
        for (list in listOf(EffectProbe.cases, EffectProbe.sessionCases)) {
            assertTrue(list.any { it == EffectProbe.Case(ms) })
            assertTrue(list.any { it == EffectProbe.Case(ms, turnOn = true) })
        }
    }

    private object EqEngineSettings { val blockMs = io.github.mpastilles.justeson.dsp.DynamicsProcessingMapper().frameDurationMs }
}
