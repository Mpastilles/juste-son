// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ExpSweepTest {
    private val sweep = ExpSweep()

    @Test
    fun longueurEtNiveauCrete() {
        val x = sweep.generate()
        assertEquals(6 * 48_000, x.size)
        assertEquals(-12.0, MeasurementChecks.peakDbfs(x), 0.05)
    }

    @Test
    fun fondusAuxExtremites() {
        val x = sweep.generate()
        assertEquals(0.0, x.first(), 1e-12)
        assertEquals(0.0, x.last(), 1e-12)
    }

    @Test
    fun frequenceInstantaneeExponentielle() {
        assertEquals(20.0, sweep.instantaneousFrequency(0.0), 1e-9)
        assertEquals(20_000.0, sweep.instantaneousFrequency(6.0), 1e-6)
        // À mi-parcours : moyenne géométrique.
        assertEquals(632.46, sweep.instantaneousFrequency(3.0), 0.01)
    }

    @Test
    fun passagesParZeroConfirmentLaFrequence() {
        val x = sweep.generate()
        // Fenêtre de 20 ms autour de t = 3 s : environ 632 Hz.
        val start = 3 * 48_000 - 480
        var crossings = 0
        for (i in start until start + 960) if (x[i] <= 0 && x[i + 1] > 0) crossings++
        assertTrue(crossings in 12..13, "passages : $crossings")
    }
}
