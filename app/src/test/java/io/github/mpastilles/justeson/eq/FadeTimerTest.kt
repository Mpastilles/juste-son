// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.eq

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FadeTimerTest {
    private val ms = 1_000_000L

    @Test fun `total, write time and longest step`() {
        val t = FadeTimer(planned = 3, stepMs = 25)
        assertFalse(t.started)
        t.step(1_000 * ms, 1_004 * ms, 10)
        t.step(1_025 * ms, 1_035 * ms + ms / 2, 20)
        t.step(1_050 * ms, 1_053 * ms, 0)
        assertTrue(t.started)
        assertEquals(
            "3/3 paliers, durée 53.0 ms (prévu 50 ms + un palier), écriture 17.5 ms au total (30 envois), palier le plus long 10.5 ms",
            t.summary(),
        )
    }

    @Test fun `interrupted fade counts only the steps written`() {
        val t = FadeTimer(planned = 8, stepMs = 25)
        t.step(0, 2 * ms, 132)
        assertEquals("1/8 paliers, durée 2.0 ms (prévu 175 ms + un palier), écriture 2.0 ms au total (132 envois), palier le plus long 2.0 ms", t.summary())
    }
}
