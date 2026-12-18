// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.eq

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TestEqTest {
    private val bands = TestEq.bands()

    @Test fun `frequences croissantes et valides`() {
        assertTrue(bands.zipWithNext().all { (a, b) -> a.cutoffHz < b.cutoffHz })
        assertTrue(bands.last().cutoffHz <= 22000f)
    }

    @Test fun `en dessous de 1 kHz inchange`() =
        assertTrue(bands.filter { it.cutoffHz <= TestEq.CORNER_HZ }.all { it.gainDb == 0f })

    @Test fun `au dessus de 1 kHz coupe nettement`() =
        assertTrue(bands.filter { it.cutoffHz > TestEq.CORNER_HZ }.all { it.gainDb <= -15f })

    @Test fun `coupe de 30 dB`() = assertEquals(-30f, TestEq.CUT_DB, 0f)
}
