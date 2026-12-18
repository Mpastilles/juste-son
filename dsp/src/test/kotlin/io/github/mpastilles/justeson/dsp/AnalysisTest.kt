// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.abs
import kotlin.math.log10
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AnalysisTest {
    private val grid = LogGrid.create()

    @Test
    fun grilleAuQuaranteHuitiemeDOctave() {
        assertEquals(479, grid.size) // floor(48 × log2(1000)) + 1
        assertEquals(20.0, grid.first(), 1e-9)
        assertTrue(grid.last() <= 20_000.0 && grid.last() > 19_700.0)
    }

    @Test
    fun lissageGardeUnePlatePlateEtAttenueUnCreuxEtroit() {
        val flat = FrequencyResponse(grid, DoubleArray(grid.size))
        assertTrue(Smoothing.forDisplay(flat).db.all { abs(it) < 1e-9 })

        val notch = FrequencyResponse(grid, DoubleArray(grid.size) { if (abs(grid[it] - 1_000.0) < 10) -20.0 else 0.0 })
        val s = Smoothing.fractionalOctave(notch, 3.0)
        assertTrue(s.valueAt(1_000.0) > -1.0, "creux lissé : ${s.valueAt(1_000.0)}")
    }

    @Test
    fun moyenneSpatialeEnEnergie() {
        val a = FrequencyResponse(grid, DoubleArray(grid.size) { 0.0 })
        val b = FrequencyResponse(grid, DoubleArray(grid.size) { -6.0 })
        val avg = SpatialAverage.average(listOf(a, b))
        val expected = 10 * log10((1.0 + FrequencyResponse.dbToPower(-6.0)) / 2)
        assertEquals(expected, avg.mean.db[100], 1e-9)
        assertEquals(3.0, avg.stdDevDb[100], 1e-9)

        val weighted = SpatialAverage.average(listOf(a, b), listOf(3.0, 1.0))
        assertEquals(10 * log10((3.0 + FrequencyResponse.dbToPower(-6.0)) / 4), weighted.mean.db[100], 1e-9)
    }

    @Test
    fun normalisationSurLaBande500a2000() {
        val r = FrequencyResponse(grid, DoubleArray(grid.size) { 7.0 }).normalized()
        assertTrue(r.db.all { abs(it) < 1e-9 })
    }

    @Test
    fun calibrationSoustraite() {
        val r = FrequencyResponse(grid, DoubleArray(grid.size) { 2.0 })
        val cal = FrequencyResponse(doubleArrayOf(10.0, 30_000.0), doubleArrayOf(2.0, 2.0))
        assertTrue(r.minusCalibration(cal).db.all { abs(it) < 1e-9 })
    }

    @Test
    fun controlesDeMesure() {
        assertTrue(MeasurementChecks.isLinear(-60.0, -48.2))
        assertTrue(!MeasurementChecks.isLinear(-60.0, -50.0))
        assertTrue(MeasurementChecks.gainMoved(-70.0, -72.0))
        assertTrue(!MeasurementChecks.gainMoved(-70.0, -70.5))
        assertTrue(!MeasurementChecks.hasCaptureHeadroom(doubleArrayOf(0.0, 0.9)))
        assertTrue(MeasurementChecks.hasCaptureHeadroom(doubleArrayOf(0.0, 0.5)))
    }
}
