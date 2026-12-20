// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Correction band limited to the reliable bands of the points (SNR ≥ 20 dB). */
class ReliableBandTest {

    @Test
    fun intersectionDesBandesDeTousLesPoints() {
        // Built-in microphone (40 Hz–5 kHz): one point reliable from 32 Hz, another only from 71 Hz.
        val r = ReliableBand.intersect(40.0, 5_000.0, listOf(32.0 to 20_000.0, 71.0 to 12_000.0, 50.0 to 4_500.0))
        assertEquals(71.0, r.lowHz, 0.0)
        assertEquals(4_500.0, r.highHz, 0.0)
        assertTrue(r.restricted)
        assertFalse(r.fallback)
    }

    @Test
    fun bandesQuiCouvrentLaBaseNeChangentRien() {
        val r = ReliableBand.intersect(20.0, 20_000.0, listOf(20.0 to 20_000.0, 19.0 to 21_000.0))
        assertEquals(20.0, r.lowHz, 0.0)
        assertEquals(20_000.0, r.highHz, 0.0)
        assertFalse(r.restricted)
        val base = EqDesignConfig()
        assertSame(base, ReliableBand.apply(base, r))
        // No point: base band.
        assertFalse(ReliableBand.intersect(40.0, 5_000.0, emptyList()).restricted)
    }

    @Test
    fun pointSansBandeCompteCommeLeCoeur() {
        // SNR < 20 dB even at 1 kHz (NaN): only 100 Hz–5 kHz is guaranteed by the LOW_SNR check.
        val r = ReliableBand.intersect(20.0, 20_000.0, listOf(20.0 to 20_000.0, Double.NaN to Double.NaN))
        assertEquals(100.0, r.lowHz, 0.0)
        assertEquals(5_000.0, r.highHz, 0.0)
        assertTrue(r.restricted)
        assertFalse(r.fallback)
    }

    @Test
    fun intersectionDegenereeReplieSurLeCoeur() {
        // Two points whose bands only overlap over 600 Hz–1 kHz (< 1 octave).
        val r = ReliableBand.intersect(20.0, 20_000.0, listOf(600.0 to 20_000.0, 20.0 to 1_000.0))
        assertTrue(r.fallback)
        assertEquals(100.0, r.lowHz, 0.0)
        assertEquals(5_000.0, r.highHz, 0.0)
        // Fallback limited to the base band (built-in microphone: 40 Hz–5 kHz, core 100 Hz–5 kHz).
        val v = ReliableBand.intersect(40.0, 5_000.0, listOf(3_000.0 to 5_000.0))
        assertTrue(v.fallback)
        assertEquals(100.0, v.lowHz, 0.0)
        assertEquals(5_000.0, v.highHz, 0.0)
        // Empty (low > high): same fallback.
        assertTrue(ReliableBand.intersect(40.0, 5_000.0, listOf(2_000.0 to 20_000.0, 40.0 to 1_000.0)).fallback)
    }

    @Test
    fun laConfigurationSuitLaBandeRetenue() {
        val base = EqDesignConfig.uncalibratedInternalMic()
        val c = ReliableBand.apply(base, ReliableBand.intersect(40.0, 5_000.0, listOf(80.0 to 20_000.0)))
        assertEquals(80.0, c.correctionLowHz, 0.0)
        assertEquals(5_000.0, c.correctionHighHz, 0.0)
        assertEquals(base.maxBoostDb, c.maxBoostDb, 0.0)
    }
}
