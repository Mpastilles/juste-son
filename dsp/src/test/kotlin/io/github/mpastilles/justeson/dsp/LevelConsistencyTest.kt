// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.abs
import kotlin.math.log10
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LevelConsistencyTest {

    @Test
    fun casNormalPasDAvertissement() {
        // Same volume: ±1 dB from one spot to the next (test phone).
        val d = LevelConsistency.deviationDb(-30.8, listOf(-31.5, -30.2, -29.9, -31.0))
        assertEquals(0.0, d, 1e-9) // median of the 5 levels = −30.8 dB
        assertFalse(LevelConsistency.warns(d))
    }

    @Test
    fun pointPlusFortOuPlusFaibleDe4dB() {
        val others = listOf(-31.0, -30.0, -30.5)
        // Reference = median of all (this point included): −30.25 dB.
        val up = LevelConsistency.deviationDb(-26.0, others)
        assertEquals(4.25, up, 1e-9)
        assertTrue(LevelConsistency.warns(up))
        val down = LevelConsistency.deviationDb(-35.0, others)
        assertEquals(-4.25, down, 1e-9)
        assertTrue(LevelConsistency.warns(down))
        // Strict threshold: exactly 3 dB does not trigger.
        assertFalse(LevelConsistency.warns(LevelConsistency.deviationDb(-27.5, others)))
    }

    @Test
    fun unSeulAutrePointSuffitAucunNeSuffitPas() {
        assertEquals(5.0, LevelConsistency.deviationDb(-25.0, listOf(-30.0)), 1e-9)
        assertTrue(LevelConsistency.deviationDb(-25.0, emptyList()).isNaN())
        assertFalse(LevelConsistency.warns(LevelConsistency.deviationDb(-25.0, emptyList())))
        // Two points at 4 dB: each one warns (median of the OTHERS, not of all).
        val dev = LevelConsistency.deviations(listOf(-30.0, -26.0))
        assertEquals(listOf(-4.0, 4.0), dev)
        assertTrue(dev.all { LevelConsistency.warns(it) })
    }

    @Test
    fun niveauxInconnusIgnores() {
        assertTrue(LevelConsistency.deviationDb(Double.NaN, listOf(-30.0, -31.0)).isNaN())
        assertEquals(4.0, LevelConsistency.deviationDb(-26.0, listOf(Double.NaN, -30.0)), 1e-9)
        assertTrue(LevelConsistency.deviationDb(-26.0, listOf(Double.NaN)).isNaN())
        assertTrue(LevelConsistency.median(emptyList()).isNaN())
        assertEquals(-30.5, LevelConsistency.median(listOf(-30.0, Double.NaN, -31.0)), 1e-9)
        val dev = LevelConsistency.deviations(listOf(-30.0, Double.NaN, -30.5, -42.0))
        assertTrue(dev[1].isNaN())
        // Point 4 against the median of −30, −30.5 and −42 dB (−30.5).
        assertEquals(-11.5, dev[3], 1e-9)
        assertEquals(-11.5, LevelConsistency.maxDeviation(dev), 1e-9)
    }

    /** Case of the test phone (20/12): two points at the same volume, a third one 6.9 dB louder. */
    @Test
    fun seulLePointFautifAvertit() {
        val dev = LevelConsistency.deviations(listOf(-16.51, -9.94, -17.13))
        assertEquals(listOf(false, true, false), dev.map { LevelConsistency.warns(it) })
        assertEquals(6.57, dev[1], 1e-9)
    }

    /**
     * The raw level follows the chain gain (volume) dB for dB, and the normalized curve does not depend on it:
     * the same point captured 6 dB louder gives rawLevelDb + 6 dB and the same response (up to the noise).
     */
    @Test
    fun niveauBrutSuitLeGainEtLaCourbeNormaliseeNeBougePas() {
        val base = PointScenario(gain = 0.2)
        val loud = PointScenario(gain = 0.4)
        val a = PointAnalyzer(base.plan).analyse(base.record(), base.playStartIndex)
        val b = PointAnalyzer(loud.plan).analyse(loud.record(), loud.playStartIndex)
        assertTrue(a.ok, a.message)
        assertTrue(b.ok, b.message)
        val gainDb = 20 * log10(0.4 / 0.2)
        println("niveau brut ${a.rawLevelDb} → ${b.rawLevelDb} dB (gain $gainDb dB)")
        assertEquals(gainDb, b.rawLevelDb - a.rawLevelDb, 0.05)
        // Raw level = true average response over 500 Hz–2 kHz (gain included): only the normalization removes it.
        val truth = FrequencyResponse(a.freqs, DoubleArray(a.freqs.size) { base.trueCellDb(a.freqs[it]) })
        assertEquals(truth.meanDb(500.0, 2_000.0), a.rawLevelDb, 0.3)
        var worst = 0.0
        for (i in a.freqs.indices) {
            if (a.freqs[i] < 100.0 || a.freqs[i] > 10_000.0) continue
            worst = maxOf(worst, abs(a.levelDb[i] - b.levelDb[i]))
        }
        assertTrue(worst < 0.3, "courbes normalisées : écart $worst dB")
        assertTrue(b.summary().contains("niveauBrut="))
    }
}
