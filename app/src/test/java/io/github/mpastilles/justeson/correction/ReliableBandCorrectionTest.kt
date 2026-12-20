// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.correction

import io.github.mpastilles.justeson.dsp.LogGrid
import io.github.mpastilles.justeson.measure.DefaultRoomAnalyzer
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.PointResult
import io.github.mpastilles.justeson.measure.RoomResult
import io.github.mpastilles.justeson.measure.TargetKind
import io.github.mpastilles.justeson.measure.WeightedPoint
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The correction only applies where the measurement is reliable (SNR ≥ 20 dB on all points), including after
 * saving, reading again and changing target.
 */
class ReliableBandCorrectionTest {

    private val grid = LogGrid.create()
    private fun idx(f: Double) = grid.indexOfFirst { it >= f }

    /** Speaker flat within ±1 dB (no low cutoff detected), bump at 2 kHz. */
    private fun speaker(seed: Int): DoubleArray = DoubleArray(grid.size) { i ->
        val f = grid[i]
        3.0 * exp(-0.5 * (log2(f / 2_000.0) / 0.3).let { it * it }) + sin(seed + 5.0 * ln(f))
    }

    /** Same speaker, but below 70 Hz the measurement is buried in noise: level overestimated by 12 dB. */
    private fun noisyBass(seed: Int): DoubleArray = speaker(seed).also { db ->
        for (i in grid.indices) if (grid[i] < 70.0) db[i] += 12.0
    }

    private fun point(db: DoubleArray, lo: Double = Double.NaN, hi: Double = Double.NaN, calibrated: Boolean = false) =
        WeightedPoint("P", PointResult(true, emptyList(), "", grid, db, 40.0, -10.0, 0.2, 100.0, 0.0,
            micCalibrated = calibrated, reliableLowHz = lo, reliableHighHz = hi), 1.0)

    private fun analyse(points: List<WeightedPoint>, target: TargetKind = TargetKind.FLAT): RoomResult =
        DefaultRoomAnalyzer().analyse(points, target, MeasureMode.ROOM)

    /** Three points, one of which has noise below 70 Hz; its reliable band starts at 80 Hz. */
    private fun noisyPoints(withBands: Boolean) = listOf(
        if (withBands) point(noisyBass(0), 80.0, 20_000.0) else point(noisyBass(0)),
        if (withBands) point(speaker(1), 25.0, 20_000.0) else point(speaker(1)),
        if (withBands) point(speaker(2), 28.0, 20_000.0) else point(speaker(2)),
    )

    private fun correction(r: RoomResult, target: TargetKind = TargetKind.FLAT) =
        FilterConversion.correctionOf(r, MeasureMode.ROOM, target, 3, "Enceinte", 42L)

    @Test
    fun laCorrectionNAgitPasSousLaBandeFiable() {
        val before = analyse(noisyPoints(withBands = false))
        val after = analyse(noisyPoints(withBands = true))
        // Old behaviour (unknown bands): the noise looks like a bump and the EQ cuts it.
        assertTrue("coupe attendue sans bande fiable : ${before.correctionDb[idx(50.0)]}", before.correctionDb[idx(50.0)] < -3.0)
        // With the reliable bands: band corrected from 80 Hz, almost nothing below.
        assertEquals(80.0, after.reliableLowHz, 0.0)
        assertEquals(5_000.0, after.reliableHighHz, 0.0)
        assertTrue(after.reliableBandRestricted)
        assertFalse(after.reliableBandFallback)
        assertTrue(after.correctionLowHz >= 80.0)
        for (f in listOf(40.0, 50.0, 60.0)) {
            assertTrue("correction à $f Hz : ${after.correctionDb[idx(f)]}", abs(after.correctionDb[idx(f)]) < 2.0)
        }
    }

    @Test
    fun bandesQuiCouvrentLaBaseDonnentLeMemeCalcul() {
        val unknown = analyse(listOf(point(speaker(0)), point(speaker(1))), TargetKind.ROOM)
        val covering = analyse(listOf(point(speaker(0), 20.0, 20_000.0), point(speaker(1), 30.0, 16_000.0)), TargetKind.ROOM)
        assertFalse(covering.reliableBandRestricted)
        assertEquals(unknown.filters, covering.filters)
        assertEquals(unknown.preampDb, covering.preampDb, 0.0)
        assertEquals(unknown.correctionLowHz, covering.correctionLowHz, 0.0)
        assertEquals(unknown.correctionHighHz, covering.correctionHighHz, 0.0)
    }

    @Test
    fun codecNouvelleCorrectionAllerRetour() {
        val c = correction(analyse(noisyPoints(withBands = true)))
        assertEquals(80.0, c.reliableLowHz!!, 0.0)
        assertEquals(5_000.0, c.reliableHighHz!!, 0.0)
        assertEquals(false, c.micCalibrated)
        val d = CorrectionCodec.decode(CorrectionCodec.encode(c))!!
        assertEquals(c.reliableLowHz, d.reliableLowHz)
        assertEquals(c.reliableHighHz, d.reliableHighHz)
        assertEquals(false, d.micCalibrated)
    }

    @Test
    fun codecAncienneCorrectionSansLesNouveauxChampsSeRelit() {
        val c = correction(analyse(noisyPoints(withBands = true)))
        // File from before sprint 7: none of the three lines.
        val old = CorrectionCodec.encode(c).lines()
            .filterNot { it.startsWith("reliableLow=") || it.startsWith("reliableHigh=") || it.startsWith("micCalibrated=") }
            .joinToString("\n")
        val d = CorrectionCodec.decode(old)
        assertNotNull(d)
        assertNull(d!!.reliableLowHz)
        assertNull(d.reliableHighHz)
        assertNull(d.micCalibrated)
        assertEquals(c.profile, d.profile)
        // No restriction: the recalculation takes the base band again, as before.
        val r = CorrectionRetarget.retarget(d, TargetKind.ROOM) as CorrectionRetarget.Result
        assertEquals(40.0, CorrectionRetarget.roomConfig(d).correctionLowHz, 0.0)
        assertTrue(r.correction.correctionLowHz >= 40.0)
        // Inconsistent band: ignored, no crash.
        val bad = CorrectionCodec.encode(c).replace("reliableLow=80.0", "reliableLow=9000.0")
        assertNull(CorrectionCodec.decode(bad)!!.reliableLowHz)
    }

    @Test
    fun changerDeCibleGardeLaBandeFiable() {
        val c = CorrectionCodec.decode(CorrectionCodec.encode(correction(analyse(noisyPoints(withBands = true)))))!!
        for (t in listOf(TargetKind.ROOM, TargetKind.CAR, TargetKind.FLAT)) {
            val n = (CorrectionRetarget.retarget(c, t) as CorrectionRetarget.Result).correction
            assertEquals(80.0, n.reliableLowHz!!, 0.0)
            assertEquals(5_000.0, n.reliableHighHz!!, 0.0)
            assertTrue("$t : bande ${n.correctionLowHz}", n.correctionLowHz >= 80.0)
            val fr = n.profile.filtersResponseDb(grid)
            assertTrue("$t : ${fr[idx(50.0)]} dB à 50 Hz", abs(fr[idx(50.0)]) < 2.5)
        }
        // Same target: same profile as in the original calculation.
        val same = (CorrectionRetarget.retarget(c, TargetKind.FLAT) as CorrectionRetarget.Result).correction
        assertEquals(c.profile, same.profile)
        assertEquals(c.correctionLowHz, same.correctionLowHz, 0.0)
    }

    @Test
    fun micCalibreAvecBandeFiableCourteResteCalibre() {
        // Calibrated microphone, treble buried in noise above 4 kHz: the saved band stops at 4 kHz,
        // which would make the old heuristic (top ≤ 5 kHz) believe in an uncalibrated microphone (bottom 40 Hz).
        val pts = listOf(point(speaker(0), 22.0, 4_000.0, true), point(speaker(1), 21.0, 18_000.0, true))
        val r = analyse(pts)
        assertTrue(r.micCalibrated)
        assertEquals(22.0, r.reliableLowHz, 0.0)
        assertEquals(4_000.0, r.reliableHighHz, 0.0)
        val c = CorrectionCodec.decode(CorrectionCodec.encode(correction(r)))!!
        assertEquals(true, c.micCalibrated)
        val cfg = CorrectionRetarget.roomConfig(c)
        assertEquals(22.0, cfg.correctionLowHz, 0.0)
        assertEquals(4_000.0, cfg.correctionHighHz, 0.0)
        val n = (CorrectionRetarget.retarget(c, TargetKind.FLAT) as CorrectionRetarget.Result).correction
        assertEquals(c.correctionLowHz, n.correctionLowHz, 0.0)
        assertEquals(4_000.0, n.correctionHighHz, 0.0)
        assertEquals(true, n.micCalibrated)
    }

    /** Partial calibration (file 100 Hz–5 kHz → 40 Hz–5 kHz): limited band, but not presented as noise. */
    @Test fun partialCalibrationLimitsBandWithoutNoiseWarning() {
        fun cal(seed: Int) = point(speaker(seed), 40.0, 5_000.0, calibrated = true).let {
            it.copy(result = it.result.copy(calibrationLowHz = 40.0, calibrationHighHz = 5_000.0))
        }
        val r = analyse(listOf(cal(1), cal(2), cal(3)))
        assertTrue(r.correctionHighHz <= 5_000.0)
        assertFalse(r.reliableBandRestricted)
    }

    /** Noise above the base band (reliable band stopping at 3 kHz): warning shown. */
    @Test fun noiseBelowBaseHighShowsWarning() {
        val r = analyse(listOf(point(speaker(1), 40.0, 3_000.0), point(speaker(2), 40.0, 3_000.0)))
        assertEquals(3_000.0, r.correctionHighHz, 1.0)
        assertTrue(r.reliableBandRestricted)
    }
}
