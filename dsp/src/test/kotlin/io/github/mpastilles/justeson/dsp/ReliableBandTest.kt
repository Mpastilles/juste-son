// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Bande de correction limitée aux bandes fiables des points (RSB ≥ 20 dB). */
class ReliableBandTest {

    @Test
    fun intersectionDesBandesDeTousLesPoints() {
        // Micro interne (40 Hz–5 kHz) : un point fiable dès 32 Hz, un autre seulement dès 71 Hz.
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
        // Aucun point : bande de base.
        assertFalse(ReliableBand.intersect(40.0, 5_000.0, emptyList()).restricted)
    }

    @Test
    fun pointSansBandeCompteCommeLeCoeur() {
        // RSB < 20 dB à 1 kHz même (NaN) : seul 100 Hz–5 kHz est garanti par le contrôle LOW_SNR.
        val r = ReliableBand.intersect(20.0, 20_000.0, listOf(20.0 to 20_000.0, Double.NaN to Double.NaN))
        assertEquals(100.0, r.lowHz, 0.0)
        assertEquals(5_000.0, r.highHz, 0.0)
        assertTrue(r.restricted)
        assertFalse(r.fallback)
    }

    @Test
    fun intersectionDegenereeReplieSurLeCoeur() {
        // Deux points dont les bandes ne se recouvrent que sur 600 Hz–1 kHz (< 1 octave).
        val r = ReliableBand.intersect(20.0, 20_000.0, listOf(600.0 to 20_000.0, 20.0 to 1_000.0))
        assertTrue(r.fallback)
        assertEquals(100.0, r.lowHz, 0.0)
        assertEquals(5_000.0, r.highHz, 0.0)
        // Repli borné à la bande de base (micro interne : 40 Hz–5 kHz, cœur 100 Hz–5 kHz).
        val v = ReliableBand.intersect(40.0, 5_000.0, listOf(3_000.0 to 5_000.0))
        assertTrue(v.fallback)
        assertEquals(100.0, v.lowHz, 0.0)
        assertEquals(5_000.0, v.highHz, 0.0)
        // Vide (bas > haut) : même repli.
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
