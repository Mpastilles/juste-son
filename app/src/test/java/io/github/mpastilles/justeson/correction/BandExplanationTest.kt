// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.correction

import io.github.mpastilles.justeson.correction.BandExplanation.HighCause
import io.github.mpastilles.justeson.correction.BandExplanation.LowCause
import io.github.mpastilles.justeson.dsp.EqProfile
import io.github.mpastilles.justeson.dsp.LogGrid
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.TargetKind
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Corrected band chart (D51): margin over the noise and cause of each limit of the band. */
class BandExplanationTest {
    private val grid = LogGrid.create()
    private fun <T : Any> nn(v: T?): T { assertNotNull(v); return v!! }

    /** Margin of 40 dB, falling to 10 dB below [lowHz] and above [highHz]. */
    private fun margin(lowHz: Double = 20.0, highHz: Double = 20_000.0) =
        DoubleArray(grid.size) { if (grid[it] < lowHz || grid[it] > highHz) 10.0 else 40.0 }

    /** Lowest frequency of the grid at or above [f]: what the reliable band reports. */
    private fun at(f: Double) = grid.first { it >= f }

    @Test fun `marge la plus faible des points, bornee, points sans marge ignores`() {
        val a = DoubleArray(grid.size) { 30.0 }.also { it[0] = Double.POSITIVE_INFINITY; it[1] = -80.0 }
        val b = DoubleArray(grid.size) { 25.0 }.also { it[0] = Double.POSITIVE_INFINITY }
        val m = nn(BandExplanation.worstMargin(listOf(a, null, b, DoubleArray(3)), grid.size))
        assertEquals(BandExplanation.MARGIN_CEIL_DB, m[0], 0.0)
        assertEquals(BandExplanation.MARGIN_FLOOR_DB, m[1], 0.0)
        assertEquals(25.0, m[2], 0.0)
        assertNull(BandExplanation.worstMargin(listOf(null, DoubleArray(3)), grid.size))
    }

    @Test fun `le bruit est place sous le son par la marge`() {
        assertArrayEquals(doubleArrayOf(-30.0, -15.0), BandExplanation.noiseDb(doubleArrayOf(0.0, 5.0), doubleArrayOf(30.0, 20.0)), 1e-12)
    }

    @Test fun `limite basse par le bruit`() {
        val lo = at(99.0)
        assertEquals(LowCause.NOISE, BandExplanation.lowCause(lo, lo, false, grid, margin(lowHz = lo)))
        // Profile saved before the margin, reliable band known: the reliable band narrower than the base is noise.
        assertEquals(LowCause.NOISE, BandExplanation.lowCause(lo, lo, false, grid, null))
    }

    @Test fun `limite basse par la coupure de l'enceinte`() {
        // Reliable from 45 Hz, but the speaker stops at 80 Hz: the cutoff raised the limit, not the noise.
        assertEquals(LowCause.SPEAKER, BandExplanation.lowCause(at(80.0), at(45.0), false, grid, margin(lowHz = 45.0)))
        // Old file without the reliable band: only the cutoff could raise the limit above the base.
        assertEquals(LowCause.SPEAKER, BandExplanation.lowCause(at(80.0), null, false, grid, null))
    }

    @Test fun `limite basse par le micro`() {
        // 40 Hz: base band of the phone's microphone, even if the noise would also stop there.
        assertEquals(LowCause.MICROPHONE, BandExplanation.lowCause(40.0, 40.0, false, grid, margin(lowHz = 30.0)))
        assertEquals(LowCause.MICROPHONE, BandExplanation.lowCause(20.0, 20.0, true, grid, margin()))
        // Calibrated microphone limited by the range of its file, with a good margin below: not the noise.
        assertEquals(LowCause.MICROPHONE, BandExplanation.lowCause(at(30.0), at(30.0), true, grid, margin()))
    }

    @Test fun `limite haute par le bruit ou par le micro`() {
        val hi = grid.last { it <= 3_000.0 }
        assertEquals(HighCause.NOISE, BandExplanation.highCause(hi, hi, false, grid, margin(highHz = hi)))
        assertEquals(HighCause.NOISE, BandExplanation.highCause(hi, hi, false, grid, null))
        assertEquals(HighCause.MICROPHONE, BandExplanation.highCause(5_000.0, 5_000.0, false, grid, margin()))
        assertEquals(HighCause.MICROPHONE, BandExplanation.highCause(hi, null, true, grid, null))
    }

    @Test fun `micro calibre deduit de la bande pour un ancien fichier`() {
        val c = Correction(
            profile = EqProfile(0.0, emptyList()), target = TargetKind.ROOM, mode = MeasureMode.ROOM,
            freqsHz = doubleArrayOf(20.0, 1000.0), measuredDb = doubleArrayOf(0.0, 0.0), targetDb = doubleArrayOf(0.0, 0.0),
            correctionLowHz = 40.0, correctionHighHz = 5_000.0, rmsErrorBeforeDb = 1.0, outputName = null, createdAtMs = 0L,
        )
        assertEquals(false, BandExplanation.calibrated(c))
        assertEquals(true, BandExplanation.calibrated(c.copy(correctionLowHz = 20.0, correctionHighHz = 20_000.0)))
        assertEquals(true, BandExplanation.calibrated(c.copy(micCalibrated = true)))
    }

    @Test fun `la marge fait l'aller-retour du profil, arrondie vers le bas, et un ancien profil se relit sans`() {
        val freqs = doubleArrayOf(20.0, 100.0, 1000.0, 20_000.0)
        val c = Correction(
            profile = EqProfile(0.0, emptyList()), target = TargetKind.ROOM, mode = MeasureMode.ROOM,
            freqsHz = freqs, measuredDb = DoubleArray(4), targetDb = DoubleArray(4),
            correctionLowHz = 100.0, correctionHighHz = 5_000.0, rmsErrorBeforeDb = 1.0, outputName = null, createdAtMs = 0L,
            marginDb = doubleArrayOf(5.0, 19.96, 42.04, -3.0),
        )
        val back = nn(CorrectionCodec.decode(CorrectionCodec.encode(c)))
        // 19.96 must stay under the 20 dB threshold once written.
        assertArrayEquals(doubleArrayOf(5.0, 19.9, 42.0, -3.0), back.marginDb, 1e-9)
        assertTrue(back.marginDb!![1] < BandExplanation.MIN_MARGIN_DB)
        val old = nn(CorrectionCodec.decode(CorrectionCodec.encode(c.copy(marginDb = null))))
        assertNull(old.marginDb)
    }

    @Test fun `le point qui limite le grave, et la limite sans lui`() {
        val lo = at(99.0)
        val points = mapOf("BACK" to margin(lowHz = lo), "CENTER" to margin(lowHz = 70.0), "LEFT" to margin(lowHz = 60.0))
        val l = nn(BandExplanation.lowLimiter(grid, points, lo, 40.0))
        assertEquals("BACK", l.name)
        assertTrue(l.alone)
        assertEquals(at(70.0), l.withoutHz!!, 0.0)
    }

    @Test fun `sans le point bruite, le bruit ne limiterait plus le grave`() {
        val lo = at(99.0)
        val l = nn(BandExplanation.lowLimiter(grid, mapOf("BACK" to margin(lowHz = lo), "CENTER" to margin()), lo, 40.0))
        assertNull(l.withoutHz)
    }

    @Test fun `plusieurs points aussi bruites, ou un seul point, ou pas de bruit`() {
        val lo = at(99.0)
        val l = nn(BandExplanation.lowLimiter(grid, mapOf("BACK" to margin(lowHz = lo), "LEFT" to margin(lowHz = lo)), lo, 40.0))
        assertTrue(!l.alone)
        assertNull(BandExplanation.lowLimiter(grid, mapOf("BACK" to margin(lowHz = lo)), lo, 40.0))
        assertNull(BandExplanation.lowLimiter(grid, mapOf("BACK" to margin(), "LEFT" to margin()), lo, 40.0))
    }

    @Test fun `le point qui limite l'aigu`() {
        val hi = grid.last { it <= 8_000.0 }
        val l = nn(BandExplanation.highLimiter(grid, mapOf("BACK" to margin(highHz = hi), "CENTER" to margin(highHz = 12_000.0)), hi, 20_000.0))
        assertEquals("BACK", l.name)
        assertEquals(grid.last { it <= 12_000.0 }, l.withoutHz!!, 0.0)
    }

    @Test fun `les marges des points font l'aller-retour du profil`() {
        val freqs = doubleArrayOf(20.0, 100.0, 1000.0, 20_000.0)
        val c = Correction(
            profile = EqProfile(0.0, emptyList()), target = TargetKind.ROOM, mode = MeasureMode.ROOM,
            freqsHz = freqs, measuredDb = DoubleArray(4), targetDb = DoubleArray(4),
            correctionLowHz = 100.0, correctionHighHz = 5_000.0, rmsErrorBeforeDb = 1.0, outputName = null, createdAtMs = 0L,
            pointMarginsDb = mapOf("CENTER" to doubleArrayOf(5.0, 19.96, 42.0, 1.0), "BACK" to doubleArrayOf(1.0, 2.0, 3.0, 4.0)),
        )
        val back = nn(nn(CorrectionCodec.decode(CorrectionCodec.encode(c))).pointMarginsDb)
        assertArrayEquals(doubleArrayOf(5.0, 19.9, 42.0, 1.0), back.getValue("CENTER"), 1e-9)
        assertArrayEquals(doubleArrayOf(1.0, 2.0, 3.0, 4.0), back.getValue("BACK"), 1e-9)
        assertNull(nn(CorrectionCodec.decode(CorrectionCodec.encode(c.copy(pointMarginsDb = null)))).pointMarginsDb)
    }
}
