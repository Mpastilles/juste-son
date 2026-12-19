// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.correction

import io.github.mpastilles.justeson.dsp.DynamicsProcessingMapper
import io.github.mpastilles.justeson.dsp.EqFilter
import io.github.mpastilles.justeson.dsp.FilterType
import io.github.mpastilles.justeson.dsp.FrequencyResponse
import io.github.mpastilles.justeson.dsp.LogGrid
import io.github.mpastilles.justeson.dsp.RoomAnalysis
import io.github.mpastilles.justeson.dsp.TargetCurve
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.PointResult
import io.github.mpastilles.justeson.measure.TargetKind
import io.github.mpastilles.justeson.measure.WeightedPoint
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultVerificationAnalyzerTest {
    private val grid = LogGrid.create()
    private val mapper = DynamicsProcessingMapper()
    private val analyzer = DefaultVerificationAnalyzer(mapper)

    /** Deux positions d'une enceinte simulée, avec des modes de pièce. */
    private val speaker = listOf(
        listOf(EqFilter(FilterType.PEAKING, 55.0, 8.0, 5.0), EqFilter(FilterType.PEAKING, 160.0, -5.0, 3.0), EqFilter(FilterType.PEAKING, 2_500.0, 3.0, 1.0)),
        listOf(EqFilter(FilterType.PEAKING, 57.0, 7.0, 5.0), EqFilter(FilterType.PEAKING, 170.0, -4.0, 3.0), EqFilter(FilterType.PEAKING, 2_500.0, 3.0, 1.0)),
    )

    private fun curve(filters: List<EqFilter>, extra: DoubleArray? = null) =
        DoubleArray(grid.size) { i -> filters.sumOf { it.magnitudeDb(grid[i], 48_000) } + (extra?.get(i) ?: 0.0) }

    private fun point(label: String, db: DoubleArray) = WeightedPoint(
        label,
        PointResult(true, emptyList(), "", grid, FrequencyResponse(grid, db).normalized().db, 40.0, -20.0, 0.2, 200.0, 0.0),
    )

    private fun correction(): Correction {
        val r = RoomAnalysis.analyse(speaker.map { FrequencyResponse(grid, curve(it)) }, target = TargetCurve.FLAT)
        return Correction(
            profile = r.profile, target = TargetKind.FLAT, mode = MeasureMode.ROOM,
            freqsHz = r.freqs, measuredDb = r.averageDb, targetDb = r.targetDb,
            correctionLowHz = r.config.correctionLowHz, correctionHighHz = r.config.correctionHighHz,
            rmsErrorBeforeDb = r.design.rmsErrorBeforeDb, outputName = null, createdAtMs = 0L,
        )
    }

    @Test fun `correction efficace detectee`() {
        val c = correction()
        val applied = mapper.realizedDb(mapper.map(c.profile), grid)
        val points = speaker.mapIndexed { i, f -> point("P$i", curve(f, applied)) }
        val v = analyzer.verify(c, points)
        assertTrue(v.improved)
        assertTrue("après ${v.rmsErrorAfterDb} / avant ${v.rmsErrorBeforeDb}", v.rmsErrorAfterDb < v.rmsErrorBeforeDb / 2)
        assertTrue("attendu ${v.rmsErrorPredictedDb}", v.rmsErrorPredictedDb < v.rmsErrorBeforeDb / 2)
        assertTrue(v.message, v.message.startsWith("La correction fonctionne"))
        assertTrue(v.correctedDb.size == c.freqsHz.size)
    }

    @Test fun `correction inversee signalee comme degradee`() {
        val c = correction()
        val applied = mapper.realizedDb(mapper.map(c.profile), grid)
        val wrong = DoubleArray(applied.size) { -applied[it] }
        val points = speaker.mapIndexed { i, f -> point("P$i", curve(f, wrong)) }
        val v = analyzer.verify(c, points)
        assertFalse(v.improved)
        assertTrue(v.rmsErrorAfterDb > v.rmsErrorBeforeDb)
        assertTrue(v.message, v.message.contains("n’est pas plus proche"))
    }
}
