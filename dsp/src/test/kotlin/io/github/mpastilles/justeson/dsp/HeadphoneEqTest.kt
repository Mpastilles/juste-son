// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Headphone targets (AutoEq, MIT) and earbud EQ calculation (US-14). */
class HeadphoneEqTest {

    private val grid = LogGrid.create()
    private val design = DefaultHeadphoneEqDesign()

    @Test
    fun targetsAreNormalizedAndShaped() {
        for (t in HeadphoneTarget.values()) {
            val c = design.target(t, grid)
            assertEquals(grid.size, c.size)
            assertEquals(0.0, FrequencyResponse(grid, c).valueAt(1_000.0), 0.02, "$t à 1 kHz")
        }
        assertTrue(design.target(HeadphoneTarget.FLAT, grid).all { it == 0.0 })
        val inEar = HeadphoneTargets.response(HeadphoneTarget.HARMAN_IN_EAR_2019)
        val inEarNoBass = HeadphoneTargets.response(HeadphoneTarget.HARMAN_IN_EAR_2019_NO_BASS)
        val overEar = HeadphoneTargets.response(HeadphoneTarget.HARMAN_OVER_EAR_2018)
        // Bass boost of about +7 dB at 20 Hz, removed in the "without bass" variant.
        assertEquals(7.6, inEar.valueAt(20.0), 0.3)
        assertTrue(inEar.valueAt(30.0) - inEarNoBass.valueAt(30.0) > 5.0)
        // Concha resonance peak around 3 kHz, more marked on the in-ear target than on the over-ear one.
        assertTrue(inEar.valueAt(3_000.0) > 8.0)
        assertTrue(overEar.valueAt(3_000.0) in 5.0..inEar.valueAt(3_000.0))
        assertTrue(HeadphoneTargets.response(HeadphoneTarget.DIFFUSE_FIELD).valueAt(2_700.0) > 10.0)
        assertNotNull(HeadphoneTargets.licenceText()).let { assertTrue(it.contains("Jaakko Pasanen") && it.contains("MIT")) }
    }

    /** Synthetic measurement = target + known defects (excess bass, dip at 2 kHz, peak at 6 kHz). */
    private fun syntheticMeasurement(target: HeadphoneTarget): FrequencyResponse {
        val t = HeadphoneTargets.curve(target, grid)
        val defects = listOf(
            EqFilter(FilterType.LOW_SHELF, 105.0, 4.0, 0.7),
            EqFilter(FilterType.PEAKING, 2_000.0, -4.0, 3.0),
            EqFilter(FilterType.PEAKING, 6_000.0, 5.0, 4.0),
        )
        val d = EqProfile(0.0, defects).filtersResponseDb(grid)
        val m = FrequencyResponse(grid, DoubleArray(grid.size) { t[it] + d[it] })
        return m.offset(-m.valueAt(1_000.0))
    }

    @Test
    fun designCorrectsKnownDefectsIncludingANarrowDip() {
        val result = design.design(syntheticMeasurement(HeadphoneTarget.HARMAN_IN_EAR_2019), HeadphoneTarget.HARMAN_IN_EAR_2019)
        assertTrue(result.rmsErrorBeforeDb > 1.5, "avant ${result.rmsErrorBeforeDb}")
        assertTrue(result.rmsErrorAfterDb < 0.5, "après ${result.rmsErrorAfterDb}")
        // A narrow dip is filled (no room mode on a coupler), unlike room mode.
        val i2k = grid.indices.minBy { abs(grid[it] - 2_000.0) }
        assertEquals(result.targetDb[i2k], result.predictedDb[i2k], 1.5)
        val p = result.profile
        assertTrue(p.filters.size <= 10)
        assertTrue(p.filters.filter { it.type == FilterType.PEAKING }.all { it.freqHz <= 10_000.0 && it.q in 0.18..6.0 })
        assertTrue(p.filters.filter { it.type != FilterType.PEAKING }.all { it.freqHz == 105.0 || it.freqHz == 10_000.0 })
        // Anti-clipping preamp.
        assertTrue(p.preampDb <= -p.filtersResponseDb(grid).max() + 1e-6)
        assertTrue(p.filtersResponseDb(grid).max() <= 6.0 + 0.2, "boost total limité à +6 dB")
    }

    @Test
    fun measurementOnTargetNeedsNoCorrection() {
        val m = HeadphoneTargets.response(HeadphoneTarget.HARMAN_OVER_EAR_2018, grid)
        val r = design.design(m, HeadphoneTarget.HARMAN_OVER_EAR_2018)
        assertTrue(r.profile.filtersResponseDb(grid).all { abs(it) < 0.5 }, r.profile.toEqualizerApo())
        val flat = design.design(TargetCurves.flat(grid), HeadphoneTarget.FLAT)
        assertTrue(flat.profile.filters.isEmpty(), flat.profile.toEqualizerApo())
        assertEquals(0.0, flat.profile.preampDb, 1e-9)
    }

    @Test
    fun importedCsvGoesThroughTheWholeChain() {
        // File → import → calculation: the flat target on a flat measurement + bump gives a cut at the bump.
        val text = "frequency,raw\n" + grid.joinToString("\n") { f ->
            val bump = 6.0 / (1.0 + ((f - 3_000.0) / 600.0) * ((f - 3_000.0) / 600.0))
            "$f,${75.0 + bump}"
        }
        val imported = TextFileImporter().import("bosse.csv", text) as ImportResult.Response
        val r = design.design(imported.response, HeadphoneTarget.FLAT)
        val cut = r.profile.filters.filter { it.type == FilterType.PEAKING && it.gainDb < -2.0 }
        assertTrue(cut.any { it.freqHz in 2_500.0..3_600.0 }, r.profile.toEqualizerApo())
        assertTrue(r.rmsErrorAfterDb < 0.5)
    }

    @Test
    fun partialImportIsNotCorrectedOutsideItsRange() {
        // File covering 300 Hz–10 kHz only (flat + bump at 3 kHz): the importer extends the edge values, but
        // nothing was measured there, so the EQ must stay flat below 300 Hz and above 10 kHz.
        val text = "frequency,raw\n" + grid.filter { it in 300.0..10_000.0 }.joinToString("\n") { f ->
            val bump = 6.0 / (1.0 + ((f - 3_000.0) / 600.0) * ((f - 3_000.0) / 600.0))
            "$f,${75.0 + bump}"
        }
        val imported = TextFileImporter().import("partiel.csv", text) as ImportResult.Response
        assertEquals(300.0, imported.coveredLowHz, 5.0)
        assertEquals(10_000.0, imported.coveredHighHz, 150.0)
        val r = design.design(imported.response, HeadphoneTarget.HARMAN_IN_EAR_2019, imported.coveredLowHz, imported.coveredHighHz)
        assertEquals(imported.coveredLowHz, r.coveredLowHz)
        assertEquals(imported.coveredHighHz, r.coveredHighHz)
        val resp = r.profile.filtersResponseDb(doubleArrayOf(20.0, 50.0, 100.0, 16_000.0, 20_000.0))
        for ((i, f) in listOf(20.0, 50.0, 100.0, 16_000.0, 20_000.0).withIndex()) {
            assertTrue(abs(resp[i]) < 1.0, "$f Hz: ${resp[i]} dB\n${r.profile.toEqualizerApo()}")
        }
        // Inside the range the correction still works.
        assertTrue(r.rmsErrorAfterDb < r.rmsErrorBeforeDb - 2.0, "${r.rmsErrorBeforeDb} -> ${r.rmsErrorAfterDb}")
        // Without the range (previous behaviour) the extended edges were corrected: the test means something.
        val before = design.design(imported.response, HeadphoneTarget.HARMAN_IN_EAR_2019).profile.filtersResponseDb(doubleArrayOf(20.0))[0]
        assertTrue(before > 3.0, "before: $before dB")
    }

    @Test
    fun completeFileKeepsTheWholeGrid() {
        val text = "frequency,raw\n" + grid.joinToString("\n") { f -> "$f,75.0" }
        val imported = TextFileImporter().import("complet.csv", text) as ImportResult.Response
        assertEquals(20.0, imported.coveredLowHz)
        assertEquals(20_000.0, imported.coveredHighHz)
        val a = design.design(imported.response, HeadphoneTarget.HARMAN_IN_EAR_2019, imported.coveredLowHz, imported.coveredHighHz)
        val b = design.design(imported.response, HeadphoneTarget.HARMAN_IN_EAR_2019)
        assertEquals(b.profile, a.profile)
    }
}
