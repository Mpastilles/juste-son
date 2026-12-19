// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.measure

import io.github.mpastilles.justeson.correction.CorrectionCodec
import io.github.mpastilles.justeson.correction.ImportedCorrection
import io.github.mpastilles.justeson.dsp.DefaultHeadphoneEqDesign
import io.github.mpastilles.justeson.dsp.FrequencyResponse
import io.github.mpastilles.justeson.dsp.HeadphoneTarget
import io.github.mpastilles.justeson.dsp.ImportResult
import io.github.mpastilles.justeson.dsp.LogGrid
import io.github.mpastilles.justeson.dsp.TextFileImporter
import kotlin.math.log10
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Calibration du micro dans la chaîne de mesure (US-16) et profil importé (sprint 5). */
class MicCalibrationTest {

    private val grid = LogGrid.create()

    private fun point(levelDb: DoubleArray, calibrated: Boolean) = WeightedPoint(
        "P", PointResult(
            ok = true, issues = emptyList(), message = "", freqsHz = grid, levelDb = levelDb,
            snrDb = 40.0, peakDbfs = -10.0, sweepMismatchDb = 0.2, latencyMs = 100.0, clockDriftPpm = 0.0,
            micCalibrated = calibrated,
        ),
    )

    @Test
    fun calibrationIsSubtractedAndBandWidened() {
        // Micro qui monte de +6 dB au-dessus de 8 kHz ; l'enceinte est plate : la mesure voit la montée.
        val cal = FrequencyResponse(grid, DoubleArray(grid.size) { if (grid[it] > 8_000.0) 6.0 else 0.0 })
        val raw = DoubleArray(grid.size) { cal.db[it] }
        val corrected = applyMicCalibration(grid, raw, cal)
        assertTrue(corrected.all { kotlin.math.abs(it) < 1e-9 })

        val analyzer = DefaultRoomAnalyzer()
        val calibrated = analyzer.analyse(listOf(point(corrected, true), point(corrected, true)), TargetKind.FLAT, MeasureMode.ROOM)
        assertTrue(calibrated.micCalibrated)
        assertEquals(20.0, calibrated.correctionLowHz, 1e-9)
        assertEquals(20_000.0, calibrated.correctionHighHz, 1e-9)
        // Un point non calibré : bande du micro interne.
        val mixed = analyzer.analyse(listOf(point(corrected, true), point(corrected, false)), TargetKind.FLAT, MeasureMode.ROOM)
        assertFalse(mixed.micCalibrated)
        assertEquals(5_000.0, mixed.correctionHighHz, 1e-9)
    }

    @Test
    fun importedProfileBuildsAStorableCorrection() {
        val text = "frequency,raw\n" + grid.joinToString("\n") { f -> "$f,${70.0 + 3.0 * log10(f / 1_000.0)}" }
        val imported = TextFileImporter().import("casque.csv", text) as ImportResult.Response
        val result = DefaultHeadphoneEqDesign().design(imported.response, HeadphoneTarget.HARMAN_OVER_EAR_2018)
        val c = ImportedCorrection.fromDesign(result, HeadphoneTarget.HARMAN_OVER_EAR_2018, nowMs = 1L, outputName = "WH-1000XM5")
        assertEquals(MeasureMode.IMPORT, c.mode)
        assertEquals(TargetKind.HARMAN_OVER_EAR_2018, c.target)
        assertEquals(grid.size, c.measuredDb.size)
        assertEquals(20.0, c.correctionLowHz, 1e-9)
        assertEquals(c.profile, c.originalProfile)
        // Enregistrable et relisible tel quel.
        val back = CorrectionCodec.decode(CorrectionCodec.encode(c))!!
        assertEquals(c.target, back.target)
        assertEquals(c.mode, back.mode)
        assertEquals(c.profile.filters.size, back.profile.filters.size)

        val peq = TextFileImporter().import("eq.txt", "Preamp: -3 dB\nFilter 1: ON PK Fc 100 Hz Gain 2 dB Q 1") as ImportResult.Profile
        val p = ImportedCorrection.fromProfile(peq, nowMs = 2L)
        assertEquals(TargetKind.FLAT, p.target)
        assertTrue(p.measuredDb.all { it == 0.0 })
        for (t in HeadphoneTarget.values()) assertEquals(t, ImportedCorrection.headphoneTarget(ImportedCorrection.targetKind(t)))
    }
}
