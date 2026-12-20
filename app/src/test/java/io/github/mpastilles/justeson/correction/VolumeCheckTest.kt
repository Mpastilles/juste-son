// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.correction

import io.github.mpastilles.justeson.dsp.DynamicsProcessingMapper
import io.github.mpastilles.justeson.dsp.EqFilter
import io.github.mpastilles.justeson.dsp.EqProfile
import io.github.mpastilles.justeson.dsp.FilterType
import io.github.mpastilles.justeson.dsp.FrequencyResponse
import io.github.mpastilles.justeson.dsp.LogGrid
import io.github.mpastilles.justeson.flow.MeasurePlan
import io.github.mpastilles.justeson.flow.MeasureSession
import io.github.mpastilles.justeson.flow.PointEntry
import io.github.mpastilles.justeson.measure.DefaultRoomAnalyzer
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.PointIssue
import io.github.mpastilles.justeson.measure.PointResult
import io.github.mpastilles.justeson.measure.TargetKind
import io.github.mpastilles.justeson.measure.WeightedPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Volume change warning: during the measurement, on the result, in the verification; saving. */
class VolumeCheckTest {
    private val grid = LogGrid.create()
    private val mapper = DynamicsProcessingMapper()

    /** 500 Hz–2 kHz level of the simulated shape at 0 dB (the peak at 2.5 kHz adds a little). */
    private val shape get() = raw(0.0).meanDb(500.0, 2_000.0)

    /** Simulated speaker response (dB, before normalization), shifted by [levelDb]. */
    private fun raw(levelDb: Double, extra: DoubleArray? = null) = FrequencyResponse(grid, DoubleArray(grid.size) { i ->
        val f = grid[i]
        levelDb + EqFilter(FilterType.PEAKING, 60.0, 6.0, 4.0).magnitudeDb(f, 48_000) +
            EqFilter(FilterType.PEAKING, 2_500.0, 3.0, 1.0).magnitudeDb(f, 48_000) + (extra?.get(i) ?: 0.0)
    })

    /** Point as SweepPointMeasurer fills it: normalized curve, raw level = what the normalization removes. */
    private fun point(label: String, r: FrequencyResponse, ok: Boolean = true) = WeightedPoint(
        label,
        PointResult(
            ok, if (ok) emptyList() else listOf(PointIssue.LOW_SNR), "", grid, r.normalized().db, 40.0, -20.0, 0.2, 100.0, 0.0,
            rawLevelDb = r.meanDb(500.0, 2_000.0),
        ),
    )

    // --- "The volume did not change" (deviation due to the position only) ---

    @Test fun `confirming the volume hides the warning until the point is redone`() {
        val entries = MeasurePlan.slots(MeasureMode.ROOM, 5).map { PointEntry(it) }
        val levels = listOf(-30.0, -30.8, -29.5, -26.0, -34.5)
        entries.forEachIndexed { i, e -> e.result = point("P$i", raw(levels[i])).result }
        // Points 4 (+4 dB) and 5 (−4.5 dB) deviate (same rule as the analysis).
        assertTrue(MeasureSession.unconfirmedLevelWarning(entries))
        entries[3].volumeConfirmed = true
        assertTrue("point 5 still unconfirmed", MeasureSession.unconfirmedLevelWarning(entries))
        MeasureSession.confirmVolume(entries)
        assertFalse(MeasureSession.unconfirmedLevelWarning(entries))
        assertFalse("only deviating points are confirmed", entries[0].volumeConfirmed)
        // Redoing point 5 at a still deviating level: its confirmation is cleared, the warning comes back.
        entries[4].result = point("P4", raw(-34.5)).result
        assertFalse(entries[4].volumeConfirmed)
        assertTrue(MeasureSession.unconfirmedLevelWarning(entries))
    }

    @Test fun `no deviating point, no warning to confirm`() {
        val entries = MeasurePlan.slots(MeasureMode.ROOM, 5).map { PointEntry(it) }
        entries.forEachIndexed { i, e -> e.result = point("P$i", raw(-30.0 + 0.3 * i)).result }
        assertFalse(MeasureSession.unconfirmedLevelWarning(entries))
    }

    // --- During the measurement (PointsActivity) ---

    @Test fun `regle du point face aux autres points valides de la session`() {
        val entries = MeasurePlan.slots(MeasureMode.ROOM, 5).map { PointEntry(it) }
        val levels = listOf(-30.0, -30.8, -29.5, -26.0, -34.5)
        entries.forEachIndexed { i, e -> e.result = point("P$i", raw(levels[i])).result }
        // Median of the others for point 4 (−26): −30, −30.8, −29.5, −34.5 → −30.4.
        assertEquals(4.0, MeasureSession.levelDeviationDb(3, entries), 1e-6)
        assertTrue(io.github.mpastilles.justeson.dsp.LevelConsistency.warns(MeasureSession.levelDeviationDb(3, entries)))
        assertEquals(-4.5, MeasureSession.levelDeviationDb(4, entries), 1e-6)
        assertFalse(io.github.mpastilles.justeson.dsp.LevelConsistency.warns(MeasureSession.levelDeviationDb(0, entries)))
        // Refused points and zero-weight points ignored as reference; a single other valid point is enough, none is not.
        entries.forEachIndexed { i, e -> if (i >= 2) e.result = point("P$i", raw(levels[i]), ok = false).result }
        entries[1].weight = 0.0
        assertEquals(-26.0 - (-30.0), MeasureSession.levelDeviationDb(3, entries), 1e-6)
        assertTrue(MeasureSession.levelDeviationDb(0, entries).isNaN())
        // Unknown level (demo) or point not measured: no check.
        entries[0].result = entries[0].result!!.copy(rawLevelDb = Double.NaN)
        assertTrue(MeasureSession.levelDeviationDb(0, entries).isNaN())
        assertTrue(MeasureSession.levelDeviationDb(3, entries).isNaN())
        entries[2].result = null
        assertTrue(MeasureSession.levelDeviationDb(2, entries).isNaN())
    }

    // --- Result screen (DefaultRoomAnalyzer) ---

    @Test fun `resultat averti si un point s'ecarte de plus de 3 dB et calcul inchange`() {
        val same = listOf(-30.0, -31.0, -29.8, -30.5).mapIndexed { i, l -> point("P$i", raw(l)) }
        val a = DefaultRoomAnalyzer().analyse(same, TargetKind.ROOM, MeasureMode.ROOM)
        assertFalse(a.levelWarning)
        assertEquals(-30.25 + shape, a.referenceLevelDb, 1e-6)
        val louder = same.take(3) + point("P3", raw(-25.0))
        val b = DefaultRoomAnalyzer().analyse(louder, TargetKind.ROOM, MeasureMode.ROOM)
        assertTrue(b.levelWarning)
        assertEquals(4.9, b.maxLevelDeviationDb, 1e-6) // against the median of all (−29.9 dB)
        // Same shape, other level: the correction calculation does not depend on it.
        assertEquals(a.preampDb, b.preampDb, 1e-9)
        assertEquals(a.filters, b.filters)
        // Unknown levels (demo, old results): no check, no reference.
        val unknown = same.map { it.copy(result = it.result.copy(rawLevelDb = Double.NaN)) }
        val c = DefaultRoomAnalyzer().analyse(unknown, TargetKind.ROOM, MeasureMode.ROOM)
        assertFalse(c.levelWarning)
        assertTrue(c.maxLevelDeviationDb.isNaN() && c.referenceLevelDb.isNaN())
    }

    // --- Saving (CorrectionCodec, hence also DeviceCodec and ProfileBackup) ---

    private fun correction(profile: EqProfile, ref: Double?) = Correction(
        profile = profile, intensity = 1.0, target = TargetKind.FLAT, mode = MeasureMode.ROOM,
        freqsHz = grid, measuredDb = raw(0.0).normalized().db, targetDb = DoubleArray(grid.size),
        correctionLowHz = 40.0, correctionHighHz = 5_000.0, rmsErrorBeforeDb = 3.0, outputName = null, createdAtMs = 0L,
        referenceLevelDb = ref,
    )

    @Test fun `niveau de reference enregistre, ancien fichier sans controle`() {
        val c = correction(EqProfile(-3.0, emptyList()), -31.25)
        val text = CorrectionCodec.encode(c)
        assertEquals(-31.25, CorrectionCodec.decode(text)!!.referenceLevelDb!!, 0.0)
        // Old file: no line, no error, no check.
        val old = text.lines().filterNot { it.startsWith("referenceLevel=") }.joinToString("\n")
        val decoded = CorrectionCodec.decode(old)
        assertNotNull(decoded)
        assertNull(decoded!!.referenceLevelDb)
        assertNull(CorrectionCodec.decode(CorrectionCodec.encode(c.copy(referenceLevelDb = null)))!!.referenceLevelDb)
        // Unreadable value: ignored, the rest of the file is still read.
        assertNull(CorrectionCodec.decode(text.replace("referenceLevel=-31.25", "referenceLevel=abc"))!!.referenceLevelDb)
    }

    // --- Verification (DefaultVerificationAnalyzer) ---

    /** Verification points captured with the correction active: speaker + response actually applied, at volume [volumeDb]. */
    private fun verificationPoints(c: Correction, volumeDb: Double): List<WeightedPoint> {
        val applied = mapper.realizedDb(mapper.map(c.profile, c.intensity), grid)
        return listOf(-30.0, -30.6, -29.6).mapIndexed { i, l -> point("V$i", raw(l + volumeDb, applied)) }
    }

    @Test fun `verification au meme volume compensee par la correction`() {
        // Preamp −3 dB and a dip at 1 kHz: the correction alone lowers the 500 Hz–2 kHz level by more than 3 dB.
        val profile = EqProfile(-3.0, listOf(EqFilter(FilterType.PEAKING, 1_000.0, -2.0, 1.0)))
        val c = correction(profile, ref = -30.0 + shape)
        val offset = VolumeCheck.correctionOffsetDb(mapper, mapper.map(profile, 1.0), grid)
        assertTrue("décalage dû à la correction $offset dB", offset < -3.0)
        val same = DefaultVerificationAnalyzer(mapper).verify(c, verificationPoints(c, 0.0))
        assertEquals(0.0, same.volumeDeviationDb, 0.1)
        assertFalse(same.volumeWarning)
        // Volume raised by 5 dB: warned, signed deviation.
        val louder = DefaultVerificationAnalyzer(mapper).verify(c, verificationPoints(c, 5.0))
        assertEquals(5.0, louder.volumeDeviationDb, 0.1)
        assertTrue(louder.volumeWarning)
        // The warning changes nothing in the computed deviations.
        assertEquals(same.rmsErrorAfterDb, louder.rmsErrorAfterDb, 1e-9)
        // Reduced intensity: the offset follows the applied intensity.
        val half = c.copy(intensity = 0.5)
        assertFalse(DefaultVerificationAnalyzer(mapper).verify(half, verificationPoints(half, 0.0)).volumeWarning)
    }

    @Test fun `verification sans reference ou sans niveaux, pas de controle`() {
        val profile = EqProfile(-3.0, emptyList())
        val old = correction(profile, ref = null)
        val v = DefaultVerificationAnalyzer(mapper).verify(old, verificationPoints(old, 8.0))
        assertTrue(v.volumeDeviationDb.isNaN())
        assertFalse(v.volumeWarning)
        val c = correction(profile, ref = -30.0 + shape)
        val unknown = verificationPoints(c, 8.0).map { it.copy(result = it.result.copy(rawLevelDb = Double.NaN)) }
        assertFalse(DefaultVerificationAnalyzer(mapper).verify(c, unknown).volumeWarning)
    }
}
