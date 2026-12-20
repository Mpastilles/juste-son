// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.correction

import io.github.mpastilles.justeson.devices.DeviceCategory
import io.github.mpastilles.justeson.dsp.DefaultHeadphoneEqDesign
import io.github.mpastilles.justeson.dsp.EqProfile
import io.github.mpastilles.justeson.dsp.FrequencyResponse
import io.github.mpastilles.justeson.dsp.HeadphoneTarget
import io.github.mpastilles.justeson.dsp.ImportResult
import io.github.mpastilles.justeson.dsp.LogGrid
import io.github.mpastilles.justeson.dsp.PointAnalyzer
import io.github.mpastilles.justeson.dsp.SweepPlan
import io.github.mpastilles.justeson.dsp.TextFileImporter
import io.github.mpastilles.justeson.dsp.Wav
import io.github.mpastilles.justeson.measure.DefaultRoomAnalyzer
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.PointIssue
import io.github.mpastilles.justeson.measure.PointResult
import io.github.mpastilles.justeson.measure.TargetKind
import io.github.mpastilles.justeson.measure.WeightedPoint
import java.io.File
import java.util.Locale
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Change of the target sound of a saved profile (D35). */
class CorrectionRetargetTest {

    private val grid = LogGrid.create()
    private fun f2(v: Double) = String.format(Locale.ROOT, "%.2f", v)

    // --- Data -------------------------------------------------------------------------------------

    /** Synthetic speaker: cutoff around 60 Hz, room mode at 90 Hz, dip at 2 kHz, falling treble. */
    private fun speaker(seed: Int): DoubleArray = DoubleArray(grid.size) { i ->
        val f = grid[i]
        val lowCut = -40.0 / (1.0 + (f / 55.0).let { it * it * it * it })
        val mode = 8.0 * exp(-0.5 * (log2(f / 90.0) / 0.08).let { it * it })
        val dip = -5.0 * exp(-0.5 * (log2(f / 2_000.0) / 0.2).let { it * it })
        val hf = if (f > 6_000.0) -4.0 * log2(f / 6_000.0) else 0.0
        val ripple = 1.5 * sin(seed + 7.0 * ln(f))
        lowCut + mode + dip + hf + ripple
    }

    private fun point(db: DoubleArray, weight: Double) = WeightedPoint(
        "P", PointResult(true, emptyList(), "", grid, db, 40.0, -10.0, 0.2, 100.0, 0.0), weight,
    )

    private fun roomCorrection(points: List<WeightedPoint>, target: TargetKind = TargetKind.ROOM): Correction {
        val r = DefaultRoomAnalyzer().analyse(points, target, MeasureMode.ROOM)
        return FilterConversion.correctionOf(r, MeasureMode.ROOM, target, points.size, "Bose Solo system", 1234L)
            .copy(intensity = 0.8)
    }

    private fun synthRoom() = roomCorrection(listOf(point(speaker(0), 2.0), point(speaker(1), 1.0), point(speaker(2), 1.0)))

    /** Synthetic headphones: less bass, bump at 3 kHz, resonance at 8 kHz. */
    private fun headphoneMeasurement(): FrequencyResponse = FrequencyResponse(grid, DoubleArray(grid.size) { i ->
        val f = grid[i]
        -6.0 / (1.0 + (f / 80.0).let { it * it }) + 5.0 * exp(-0.5 * (log2(f / 3_000.0) / 0.3).let { it * it }) +
            7.0 * exp(-0.5 * (log2(f / 8_000.0) / 0.1).let { it * it }) + 0.8 * sin(3.0 * ln(f))
    })

    private fun importCorrection(m: FrequencyResponse, t: HeadphoneTarget): Correction =
        ImportedCorrection.fromDesign(DefaultHeadphoneEqDesign().design(m, t), t, 99L, "WF-1000XM5").copy(intensity = 0.7)

    private fun done(o: CorrectionRetarget.Outcome): CorrectionRetarget.Result {
        assertTrue("recalcul refusé : $o", o is CorrectionRetarget.Result)
        return o as CorrectionRetarget.Result
    }

    private fun assertSameProfile(a: EqProfile, b: EqProfile) {
        assertEquals(a.preampDb, b.preampDb, 1e-9)
        assertEquals(a.filters.size, b.filters.size)
        for ((x, y) in a.filters.zip(b.filters)) {
            assertEquals(x.type, y.type)
            assertEquals(x.freqHz, y.freqHz, 1e-6)
            assertEquals(x.gainDb, y.gainDb, 1e-6)
            assertEquals(x.q, y.q, 1e-6)
        }
    }

    // --- Room / car ---------------------------------------------------------------------------------

    @Test
    fun roomSameTargetGivesSameProfile() {
        val c = synthRoom()
        // Saved then read again: the recalculation starts from the file.
        val stored = CorrectionCodec.decode(CorrectionCodec.encode(c))!!
        val r = done(CorrectionRetarget.retarget(stored, TargetKind.ROOM))
        assertTrue(r.exactInput)
        assertSameProfile(c.profile, r.correction.profile)
        assertEquals(c.rmsErrorBeforeDb, r.rmsBeforeDb, 1e-9)
        assertEquals(c.correctionLowHz, r.correction.correctionLowHz, 1e-9)
        assertEquals(c.correctionHighHz, r.correction.correctionHighHz, 1e-9)
    }

    @Test
    fun roomOtherTargetChangesFiltersAndKeepsSettings() {
        val c = synthRoom().copy(edited = true, active = false)
        val r = done(CorrectionRetarget.retarget(c, TargetKind.CAR))
        val n = r.correction
        assertEquals(TargetKind.CAR, n.target)
        assertEquals(MeasureMode.ROOM, n.mode)
        assertFalse(n.edited)
        assertEquals(0.8, n.intensity, 0.0)
        assertFalse(n.active)
        assertEquals(1234L, n.createdAtMs)
        assertEquals(3, n.pointCount)
        assertEquals("Bose Solo system", n.outputName)
        assertSame(n.profile, n.originalProfile)
        // Same band (detected cutoff, uncalibrated microphone).
        assertEquals(c.correctionLowHz, n.correctionLowHz, 1e-9)
        assertEquals(5_000.0, n.correctionHighHz, 1e-9)
        // Car target: more bass wanted → the correction raises the bass compared with the room target.
        val dist = CorrectionRetarget.profileDistanceDb(c.profile, n.profile, grid, n.correctionLowHz, n.correctionHighHz)
        assertTrue("profils trop proches : $dist dB", dist > 0.5)
        assertNotEquals(c.targetDb.toList(), n.targetDb.toList())
        // Consistent deviation figures between the calculation and the screen's tool (at 100 %).
        val (before, after) = CorrectionRetarget.rmsErrors(n, n.profile)!!
        assertEquals(r.rmsBeforeDb, before, 1e-6)
        assertEquals(r.rmsAfterDb, after, 1e-6)
        assertTrue(after < before)
        val flat = done(CorrectionRetarget.retarget(c, TargetKind.FLAT)).correction
        assertEquals(TargetKind.FLAT, flat.target)
        assertTrue(flat.targetDb.all { it == 0.0 })
    }

    @Test
    fun roomRefusesHeadphoneTargetsAndListsRoomTargets() {
        val c = synthRoom()
        assertTrue(CorrectionRetarget.retarget(c, TargetKind.HARMAN_IN_EAR_2019) is CorrectionRetarget.UnsupportedTarget)
        assertEquals(listOf(TargetKind.ROOM, TargetKind.CAR, TargetKind.FLAT), CorrectionRetarget.targetsFor(c, DeviceCategory.SPEAKER))
        assertEquals(listOf(TargetKind.ROOM, TargetKind.CAR, TargetKind.FLAT), CorrectionRetarget.targetsFor(c, null))
        assertEquals(listOf(TargetKind.CAR, TargetKind.ROOM, TargetKind.FLAT), CorrectionRetarget.targetsFor(c, DeviceCategory.CAR))
    }

    @Test
    fun legacyRoomProfileWithoutInputIsClose() {
        val c = synthRoom()
        val legacy = c.copy(designInputDb = null, stdDevDb = null)
        val r = done(CorrectionRetarget.retarget(legacy, TargetKind.ROOM))
        assertFalse(r.exactInput)
        val dist = CorrectionRetarget.profileDistanceDb(c.profile, r.correction.profile, grid, c.correctionLowHz, c.correctionHighHz)
        println("profil ancien (courbe d'affichage) : écart au profil d'origine ${f2(dist)} dB rms")
        assertTrue("écart $dist dB", dist < 1.5)
    }

    /** Real sprint 3 measurement (Bose Solo, 7 points): files of the dsp module; test skipped if missing. */
    @Test
    fun realBoseMeasurement() {
        val dir = listOf(File("../dsp/src/test/resources/points/reel"), File("dsp/src/test/resources/points/reel")).firstOrNull { it.isDirectory }
        val names = listOf(
            "point-20261219-150614.wav" to 2.0, "point-20261219-150658.wav" to 1.0, "point-20261219-150733.wav" to 1.0,
            "point-20261219-150812.wav" to 1.0, "point-20261219-150844.wav" to 1.0, "point-20261219-150952.wav" to 1.0,
            "point-20261219-151031.wav" to 1.0,
        )
        assumeTrue(dir != null && names.all { File(dir, it.first).isFile })
        val points = names.map { (name, w) ->
            val wav = Wav.read(File(dir, name).readBytes())
            val (plan, start) = SweepPlan.fromComment(wav.comment) ?: (SweepPlan() to 0)
            val a = PointAnalyzer(plan).analyse(wav.samples, start)
            WeightedPoint(name, PointResult(a.ok, a.problems.map { PointIssue.valueOf(it.name) }, a.message, a.freqs, a.levelDb,
                a.snrDb, a.peakDbfs, a.sweepMismatchDb, a.latencyMs, a.clockDriftPpm), w)
        }
        val c = CorrectionCodec.decode(CorrectionCodec.encode(roomCorrection(points)))!!
        val same = done(CorrectionRetarget.retarget(c, TargetKind.ROOM))
        assertSameProfile(c.profile, same.correction.profile)
        println("Bose réel, cible pièce recalculée : rms ${f2(same.rmsBeforeDb)} → ${f2(same.rmsAfterDb)} dB, profil identique")
        val legacy = done(CorrectionRetarget.retarget(c.copy(designInputDb = null, stdDevDb = null), TargetKind.ROOM))
        val dLegacy = CorrectionRetarget.profileDistanceDb(c.profile, legacy.correction.profile, c.freqsHz, c.correctionLowHz, c.correctionHighHz)
        println("Bose réel, depuis la courbe d'affichage seule : écart ${f2(dLegacy)} dB rms au profil d'origine, rms ${f2(legacy.rmsBeforeDb)} → ${f2(legacy.rmsAfterDb)} dB")
        for (t in listOf(TargetKind.CAR, TargetKind.FLAT)) {
            val r = done(CorrectionRetarget.retarget(c, t))
            val d = CorrectionRetarget.profileDistanceDb(c.profile, r.correction.profile, c.freqsHz, c.correctionLowHz, c.correctionHighHz)
            println("Bose réel → $t : rms ${f2(r.rmsBeforeDb)} → ${f2(r.rmsAfterDb)} dB, ${r.correction.profile.filters.size} filtres, écart à « pièce » ${f2(d)} dB")
            assertTrue(d > 0.3)
            assertEquals(c.correctionLowHz, r.correction.correctionLowHz, 1e-9)
        }
        assertTrue(dLegacy < 1.5)
    }

    // --- Import -------------------------------------------------------------------------------------

    @Test
    fun importedMeasurementRetargets() {
        val m = headphoneMeasurement()
        val c = CorrectionCodec.decode(CorrectionCodec.encode(importCorrection(m, HeadphoneTarget.HARMAN_IN_EAR_2019)))!!
        val same = done(CorrectionRetarget.retarget(c, TargetKind.HARMAN_IN_EAR_2019))
        assertTrue(same.exactInput)
        assertSameProfile(c.profile, same.correction.profile)
        val (b, a) = CorrectionRetarget.rmsErrors(same.correction, same.correction.profile)!!
        assertEquals(same.rmsBeforeDb, b, 1e-6)
        assertEquals(same.rmsAfterDb, a, 1e-6)

        val nb = done(CorrectionRetarget.retarget(c, TargetKind.HARMAN_IN_EAR_2019_NO_BASS)).correction
        assertEquals(TargetKind.HARMAN_IN_EAR_2019_NO_BASS, nb.target)
        assertEquals(MeasureMode.IMPORT, nb.mode)
        assertEquals(0.7, nb.intensity, 0.0)
        assertEquals(99L, nb.createdAtMs)
        // Without bass boost: less bass in the correction.
        assertTrue(nb.profile.filtersResponseDb(40.0) < c.profile.filtersResponseDb(40.0) - 1.0)
        for (t in CorrectionRetarget.targetsFor(c, DeviceCategory.EARBUDS)) done(CorrectionRetarget.retarget(c, t))
        assertTrue(CorrectionRetarget.retarget(c, TargetKind.ROOM) is CorrectionRetarget.UnsupportedTarget)
        assertEquals(TargetKind.HARMAN_IN_EAR_2019, CorrectionRetarget.targetsFor(c, DeviceCategory.EARBUDS).first())
        assertEquals(TargetKind.HARMAN_OVER_EAR_2018, CorrectionRetarget.targetsFor(c, DeviceCategory.HEADPHONES).first())
        assertEquals(6, CorrectionRetarget.targetsFor(c, null).size)

        val legacy = done(CorrectionRetarget.retarget(c.copy(designInputDb = null), TargetKind.HARMAN_IN_EAR_2019))
        val d = CorrectionRetarget.profileDistanceDb(c.profile, legacy.correction.profile, grid, 20.0, 10_000.0)
        println("import synthétique, depuis la courbe d'affichage : écart ${f2(d)} dB rms au profil d'origine (20 Hz–10 kHz)")
        assertTrue(d < 1.0)
    }

    /** oratory1990 measurement of the Sony WF-1000XM5 (`build/autoeq`, not versioned, D28); test skipped if absent. */
    @Test
    fun realWf1000xm5() {
        val f = listOf(File("../build/autoeq"), File("build/autoeq")).map { File(it, "measurement-oratory1990-Sony WF-1000XM5.csv") }.firstOrNull { it.isFile }
        assumeTrue(f != null)
        val meas = TextFileImporter().import(f!!.name, f.readText()) as ImportResult.Response
        val c = CorrectionCodec.decode(CorrectionCodec.encode(importCorrection(meas.response, HeadphoneTarget.HARMAN_IN_EAR_2019)))!!
        val same = done(CorrectionRetarget.retarget(c, TargetKind.HARMAN_IN_EAR_2019))
        assertSameProfile(c.profile, same.correction.profile)
        val legacy = done(CorrectionRetarget.retarget(c.copy(designInputDb = null), TargetKind.HARMAN_IN_EAR_2019))
        val d = CorrectionRetarget.profileDistanceDb(c.profile, legacy.correction.profile, grid, 20.0, 10_000.0)
        println("WF-1000XM5 Harman intra : rms ${f2(same.rmsBeforeDb)} → ${f2(same.rmsAfterDb)} dB ; depuis la courbe d'affichage : écart ${f2(d)} dB rms")
        val nb = done(CorrectionRetarget.retarget(c, TargetKind.HARMAN_IN_EAR_2019_NO_BASS))
        println("WF-1000XM5 → sans renfort : rms ${f2(nb.rmsBeforeDb)} → ${f2(nb.rmsAfterDb)} dB, à 40 Hz ${f2(c.profile.filtersResponseDb(40.0))} → ${f2(nb.correction.profile.filtersResponseDb(40.0))} dB")
        assertTrue(nb.correction.profile.filtersResponseDb(40.0) < c.profile.filtersResponseDb(40.0) - 1.0)
    }

    // --- Ready-made profile -------------------------------------------------------------------------

    @Test
    fun parametricEqProfileIsRefused() {
        val peq = TextFileImporter().import("eq.txt", "Preamp: -3 dB\nFilter 1: ON PK Fc 100 Hz Gain 2 dB Q 1") as ImportResult.Profile
        val c = ImportedCorrection.fromProfile(peq, 1L)
        assertFalse(CorrectionRetarget.canRetarget(c))
        assertTrue(CorrectionRetarget.targetsFor(c, DeviceCategory.EARBUDS).isEmpty())
        assertTrue(CorrectionRetarget.retarget(c, TargetKind.HARMAN_IN_EAR_2019) is CorrectionRetarget.NoMeasurement)
        assertEquals(null, CorrectionRetarget.rmsErrors(c))
    }

    @Test
    fun codecKeepsDesignCurvesAndReadsOldFiles() {
        val c = synthRoom()
        val back = CorrectionCodec.decode(CorrectionCodec.encode(c))!!
        assertTrue(back.designInputDb!!.contentEquals(c.designInputDb!!))
        assertTrue(back.stdDevDb!!.contentEquals(c.stdDevDb!!))
        val old = CorrectionCodec.encode(c).lines().filterNot { it.startsWith("designInput=") || it.startsWith("stdDev=") }.joinToString("\n")
        val o = CorrectionCodec.decode(old)!!
        assertEquals(null, o.designInputDb)
        assertEquals(null, o.stdDevDb)
    }
}
