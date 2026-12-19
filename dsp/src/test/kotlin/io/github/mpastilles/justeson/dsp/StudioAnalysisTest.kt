// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.log2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Analyse multipoint studio, alignement G/D, cibles, conseils de réglage (sprint 8). */
class StudioAnalysisTest {
    private val fs = 48_000
    private val grid = LogGrid.create()

    private fun curve(f: (Double) -> Double) = FrequencyResponse(grid, DoubleArray(grid.size) { f(grid[it]) })

    // ------------------------------------------------------------------ conseils de réglage

    private fun advice(bassDb: Double, trebleDb: Double, cutoff: Double? = null, high: Double = 5_000.0): SpeakerAdvice {
        // Plateau grave sous 300 Hz, plateau aigu au-dessus de 2,5 kHz, transitions douces ; cible plate.
        val r = curve { f ->
            val b = bassDb / (1 + (f / 300.0).let { it * it * it * it })
            val t = trebleDb / (1 + (2_000.0 / f).let { it * it * it * it })
            b + t
        }
        return SpeakerTrimAdvisor.advise(grid, r.db, DoubleArray(grid.size), cutoff, high)
    }

    @Test
    fun conseilsDeReglageDesEnceintes() {
        assertEquals(SpeakerAdvice(0, 0, advice(0.0, 0.0).bassExcessDb, advice(0.0, 0.0).trebleExcessDb), advice(0.0, 0.0))
        assertFalse(advice(0.5, -0.5).anyChange)
        assertEquals(-2, advice(2.2, 0.0).bassStepDb)
        assertEquals(-4, advice(4.5, 0.0).bassStepDb)
        assertEquals(2, advice(-4.0, 0.0).bassStepDb)
        assertEquals(-2, advice(0.0, 2.5).trebleStepDb)
        assertEquals(2, advice(0.0, -2.5).trebleStepDb)
        assertEquals(0, advice(0.0, 1.0).trebleStepDb)
        assertTrue(advice(3.0, 0.0).anyChange)
        // Coupure basse à 180 Hz : le grave n'est pas évaluable (zone de chute de l'enceinte), aucun conseil.
        val c = advice(4.0, 0.0, cutoff = 180.0)
        assertTrue(c.bassExcessDb.isNaN())
        assertEquals(0, c.bassStepDb)
    }

    // ------------------------------------------------------------------ alignement G/D

    @Test
    fun alignementJamaisDeGainPositif() {
        val a = StereoAlignment.of(levelDiffDb = 0.8, eqGainLeftDb = 0.0, eqGainRightDb = 0.0, delayMs = -0.35)
        assertEquals(-0.8, a.trimLeftDb, 1e-9)
        assertEquals(0.0, a.trimRightDb, 1e-9)
        assertEquals(0.0, a.delayLeftMs, 1e-9)
        assertEquals(0.35, a.delayRightMs, 1e-9)
        assertEquals(12.0, StereoAlignment.cm(0.35), 0.1)
        val b = StereoAlignment.of(-1.2, -0.3, 0.0, 0.5)
        // Après correction, la gauche est à −1,5 dB de la droite : on baisse la droite de 1,5 dB.
        assertEquals(0.0, b.trimLeftDb, 1e-9)
        assertEquals(-1.5, b.trimRightDb, 1e-9)
        assertEquals(0.5, b.delayLeftMs, 1e-9)
        assertEquals(0.0, b.delayRightMs, 1e-9)
        val none = StereoAlignment.of(Double.NaN, 0.0, 0.0, Double.NaN)
        assertTrue(none.trimLeftDb == 0.0 && none.trimRightDb == 0.0 && none.delayLeftMs == 0.0 && none.delayRightMs == 0.0)
    }

    // ------------------------------------------------------------------ cibles

    private fun points(): List<StudioPointData> {
        val l = StudioScenario.defaultLeft(fs)
        val r = StudioScenario.defaultRight(fs)
        return listOf(-0.65, 0.0, 0.65).mapIndexed { i, x ->
            // Petites différences d'un point à l'autre (position dans la pièce).
            val wob = { f: Double -> 0.8 * kotlin.math.sin(log2(f) * 3.0 + i) }
            StudioPointData(
                left = curve { l.trueDb(it, fs) + wob(it) }, right = curve { r.trueDb(it, fs) - wob(it) },
                weight = if (x == 0.0) 2.0 else 1.0, lateral = x, main = x == 0.0,
                delayMs = 0.35 - 1.2 * x, levelDiffDb = 1.0 + 0.1 * i,
            )
        }
    }

    @Test
    fun cibleParDefautPlateEtCorrectionParEnceinte() {
        val res = StudioAnalysis.analyse(points())
        assertEquals(StudioTarget.FLAT, res.target)
        for (ch in listOf(res.left, res.right)) {
            val d = ch.analysis.design
            println("canal : ${ch.analysis.profile.toEqualizerApo().replace('\n', ' ')} rms ${d.rmsErrorBeforeDb} → ${d.rmsErrorAfterDb}, coupure ${d.lowCutoffHz}")
            assertTrue(d.rmsErrorAfterDb < d.rmsErrorBeforeDb * 0.7)
            assertTrue(ch.analysis.targetDb.all { abs(it) < 1e-9 }, "cible plate")
            assertTrue(d.evalHighHz <= 5_000.0 && d.evalLowHz >= 40.0)
        }
        // Les deux enceintes n'ont pas les mêmes modes : corrections différentes.
        assertTrue(res.left.analysis.profile != res.right.analysis.profile)
        assertEquals(0.35, res.alignment.measuredDelayMs, 1e-9)
        assertTrue(res.alignment.trimLeftDb <= 0 && res.alignment.trimRightDb <= 0)
        assertTrue(res.alignment.delayLeftMs >= 0 && res.alignment.delayRightMs >= 0)
        assertEquals(0.35, res.alignment.delayLeftMs, 1e-9)
        assertFalse(res.swapSuspected)
    }

    @Test
    fun cibleGraveSeulementNeTouchePasAuDessus() {
        for (hz in listOf(200.0, 300.0, 500.0)) {
            val res = StudioAnalysis.analyse(points(), StudioTarget.BASS_ONLY, bassOnlyHz = hz)
            for (ch in listOf(res.left, res.right)) {
                val p = ch.analysis.profile
                assertTrue(p.filters.isNotEmpty())
                assertTrue(p.filters.all { it.freqHz <= hz * 1.001 }, "$hz Hz : ${p.filters}")
                // Une octave au-dessus de la limite, la correction n'agit presque plus.
                val above = grid.filter { it in 2 * hz..5_000.0 }.maxOf { abs(p.filtersResponseDb(it)) }
                println("grave seul $hz Hz : ${p.filters.size} filtres, effet max au-delà de ${2 * hz} Hz = $above dB")
                assertTrue(above < 1.0, "$hz Hz : $above dB au-dessus")
            }
        }
        // Bornes 200–500 Hz.
        assertEquals(500.0, StudioAnalysis.analyse(points(), StudioTarget.BASS_ONLY, bassOnlyHz = 900.0).bassOnlyHz)
    }

    @Test
    fun legerePenteEgaleCiblePieceV1() {
        val res = StudioAnalysis.analyse(points(), StudioTarget.ROOM_SLOPE)
        val tgt = RoomAnalysis.target(TargetCurve.ROOM, grid)
        assertTrue(res.left.analysis.targetDb.indices.all { abs(res.left.analysis.targetDb[it] - tgt.db[it]) < 1e-9 })
    }

    // ------------------------------------------------------------------ enceintes permutées

    @Test
    fun permutationParLesPointsLateraux() {
        val ok = points()
        assertFalse(StudioAnalysis.detectSwap(ok))
        val swapped = ok.map { StudioPointData(it.left, it.right, it.weight, it.lateral, it.main, 0.35 + 1.2 * it.lateral, it.levelDiffDb) }
        assertTrue(StudioAnalysis.detectSwap(swapped))
        // Sans point latéral : on ne sait pas.
        assertFalse(StudioAnalysis.detectSwap(swapped.filter { it.lateral == 0.0 }))
    }

    /**
     * Chaîne complète : trois points (centre, 50 cm à gauche, 50 cm à droite) dans un triangle d'écoute de 2 m,
     * fichier joué normalement puis avec les canaux permutés : la permutation est détectée, pas la situation normale.
     */
    @Test
    fun permutationDetecteeSurEnregistrementsSimules() {
        val l0 = StudioScenario.defaultLeft(fs)
        val r0 = StudioScenario.defaultRight(fs)
        for (swapped in listOf(false, true)) {
            val pts = listOf(0.0, -0.5, 0.5).map { x ->
                // Enceintes en (−1, 1,73) et (1, 1,73) ; téléphone en (x, 0). Distances en m → retards.
                val dl = hypot(-1.0 - x, 1.73) / 343.0
                val dr = hypot(1.0 - x, 1.73) / 343.0
                val sc = StudioScenario(
                    driftPpm = 42.0, swapped = swapped, seed = 5 + (x * 10).toInt(),
                    left = SimSpeaker(l0.system, l0.echoes, l0.gain, dl),
                    right = SimSpeaker(r0.system, r0.echoes, r0.gain, dr),
                )
                val rec = sc.record()
                val hit = assertNotNull(sc.detectLikeTheApp(rec))
                val a = StudioAnalyzer(sc.plan).analyse(rec, hit.index)
                assertTrue(a.ok)
                val expected = (if (swapped) dl - dr else dr - dl) * 1000
                println("permutation=$swapped x=$x : délai ${a.delayMs} ms (géométrie ${expected} ms)")
                assertEquals(expected, a.delayMs, 0.1)
                StudioPointData(a.left!!.sweepResponses[0], a.right!!.sweepResponses[0], 1.0, x * 1.3, x == 0.0, a.delayMs, a.levelDiffDb)
            }
            assertEquals(swapped, StudioAnalysis.detectSwap(pts))
        }
    }
}
