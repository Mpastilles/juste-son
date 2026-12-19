// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.abs
import kotlin.math.log10
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RoomAnalysisTest {
    private val grid = LogGrid.create()
    private fun curve(f: (Double) -> Double) = FrequencyResponse(grid, DoubleArray(grid.size) { f(grid[it]) })
    private fun idx(f: Double) = grid.indexOfFirst { it >= f }

    @Test
    fun moyenneEnEnergiePondereeEtEcartType() {
        // Deux points identiques sauf −6 dB entre 100 et 200 Hz sur le second.
        val a = curve { 0.0 }
        val b = curve { if (it in 100.0..200.0) -6.0 else 0.0 }
        val r = RoomAnalysis.analyse(listOf(a, b), target = TargetCurve.FLAT)
        val i = idx(141.0)
        assertEquals(10 * log10((1 + FrequencyResponse.dbToPower(-6.0)) / 2), r.averageDb[i], 1e-6)
        assertEquals(3.0, r.stdDevDb[i], 1e-6)
        assertEquals(0.0, r.stdDevDb[idx(1_000.0)], 1e-9)
        // Mode voiture : conducteur pondéré 2, passager 1.
        val w = RoomAnalysis.analyse(listOf(a, b), listOf(2.0, 1.0), TargetCurve.CAR)
        assertEquals(10 * log10((2 + FrequencyResponse.dbToPower(-6.0)) / 3), w.averageDb[i], 1e-6)
        assertEquals(TargetCurves.car(grid).normalized().db[i], w.targetDb[i], 1e-9)
    }

    @Test
    fun lEqReduitLErreurEtLaCorrectionExclutLePreampli() {
        val room = listOf(
            EqFilter(FilterType.PEAKING, 120.0, 8.0, 4.0),
            EqFilter(FilterType.PEAKING, 2_500.0, 3.0, 1.0),
            EqFilter(FilterType.HIGH_SHELF, 8_000.0, -5.0, 0.7),
        )
        val points = listOf(0.0, 0.5, -0.5).map { d ->
            curve { f -> room.sumOf { it.magnitudeDb(f, 48_000) } + d * kotlin.math.sin(f / 37.0) }
        }
        val r = RoomAnalysis.analyse(points, target = TargetCurve.ROOM)
        val d = r.design
        println("EQ : ${d.profile.filters.size} filtres, préampli ${d.profile.preampDb} dB, RMS ${d.rmsErrorBeforeDb} → ${d.rmsErrorAfterDb} dB")
        assertTrue(d.rmsErrorAfterDb < d.rmsErrorBeforeDb / 2, "RMS ${d.rmsErrorBeforeDb} → ${d.rmsErrorAfterDb}")
        assertTrue(d.profile.filters.size <= 12)
        assertTrue(d.profile.filters.all { it.gainDb in -12.0..6.0 })
        // Correction = filtres seuls ; résultat attendu = moyenne + correction.
        for (i in grid.indices) {
            assertEquals(d.profile.filtersResponseDb(grid[i]), r.correctionDb[i], 1e-9)
            assertEquals(r.averageDb[i] + r.correctionDb[i], r.predictedDb[i], 1e-9)
        }
        assertTrue(abs(r.correctionDb[idx(120.0)]) > 4.0) // le mode est coupé
        assertTrue(r.profile.toEqualizerApo().startsWith("Preamp: "))
        // Hors de la bande 40 Hz–5 kHz (micro non calibré), pas de correction visée.
        assertEquals(0.0, d.desiredDb[idx(10_000.0)], 1e-9)
    }

    @Test
    fun pasDeCorrectionLaOuLesPointsDivergent() {
        // Creux de −15 dB à 80 Hz sur un point seulement : écart-type > 6 dB.
        val a = curve { 0.0 }
        val b = curve { if (it in 70.0..90.0) -15.0 else 0.0 }
        val r = RoomAnalysis.analyse(listOf(a, b, a, b), target = TargetCurve.FLAT)
        val i = idx(80.0)
        assertTrue(r.stdDevDb[i] > 6.0, "écart-type ${r.stdDevDb[i]}")
        assertEquals(0.0, r.design.desiredDb[i], 1e-9)
    }
}
