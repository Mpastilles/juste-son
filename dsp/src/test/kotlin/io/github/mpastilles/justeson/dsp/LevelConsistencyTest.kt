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
        // Même volume : ±1 dB d'un emplacement à l'autre (téléphone de test).
        val d = LevelConsistency.deviationDb(-30.8, listOf(-31.5, -30.2, -29.9, -31.0))
        assertEquals(0.0, d, 1e-9) // médiane des 5 niveaux = −30,8 dB
        assertFalse(LevelConsistency.warns(d))
    }

    @Test
    fun pointPlusFortOuPlusFaibleDe4dB() {
        val others = listOf(-31.0, -30.0, -30.5)
        // Référence = médiane de tous (point compris) : −30,25 dB.
        val up = LevelConsistency.deviationDb(-26.0, others)
        assertEquals(4.25, up, 1e-9)
        assertTrue(LevelConsistency.warns(up))
        val down = LevelConsistency.deviationDb(-35.0, others)
        assertEquals(-4.25, down, 1e-9)
        assertTrue(LevelConsistency.warns(down))
        // Seuil strict : 3 dB tout juste ne déclenche pas.
        assertFalse(LevelConsistency.warns(LevelConsistency.deviationDb(-27.5, others)))
    }

    @Test
    fun unSeulAutrePointSuffitAucunNeSuffitPas() {
        assertEquals(5.0, LevelConsistency.deviationDb(-25.0, listOf(-30.0)), 1e-9)
        assertTrue(LevelConsistency.deviationDb(-25.0, emptyList()).isNaN())
        assertFalse(LevelConsistency.warns(LevelConsistency.deviationDb(-25.0, emptyList())))
        // Deux points à 4 dB : chacun avertit (médiane des AUTRES, pas de tous).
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
        // Point 4 face à la médiane de −30, −30,5 et −42 dB (−30,5).
        assertEquals(-11.5, dev[3], 1e-9)
        assertEquals(-11.5, LevelConsistency.maxDeviation(dev), 1e-9)
    }

    /** Cas du téléphone de test (20/12) : deux points au même volume, un troisième 6,9 dB plus fort. */
    @Test
    fun seulLePointFautifAvertit() {
        val dev = LevelConsistency.deviations(listOf(-16.51, -9.94, -17.13))
        assertEquals(listOf(false, true, false), dev.map { LevelConsistency.warns(it) })
        assertEquals(6.57, dev[1], 1e-9)
    }

    /**
     * Le niveau brut suit le gain de la chaîne (volume) dB pour dB, et la courbe normalisée n'en dépend pas :
     * le même point capté 6 dB plus fort donne rawLevelDb + 6 dB et la même réponse (au bruit près).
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
        // Niveau brut = vraie réponse moyenne 500 Hz–2 kHz (gain compris) : seule la normalisation le retire.
        val truth = FrequencyResponse(a.freqs, DoubleArray(a.freqs.size) { base.trueDb(a.freqs[it]) })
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
