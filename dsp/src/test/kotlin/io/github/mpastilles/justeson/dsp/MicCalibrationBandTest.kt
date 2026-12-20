// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.test.Test
import kotlin.test.assertEquals

class MicCalibrationBandTest {
    @Test fun fullFileGivesWideBand() = assertEquals(20.0 to 20_000.0, MicCalibrationBand.limits(10.0, 20_480.0))
    @Test fun partialFileNeverNarrowerThanUncalibrated() = assertEquals(40.0 to 5_000.0, MicCalibrationBand.limits(100.0, 5_000.0))
    @Test fun partialFileLimitsWideBand() = assertEquals(30.0 to 12_000.0, MicCalibrationBand.limits(30.0, 12_000.0))
    @Test fun unknownCoverageKeepsWideBand() = assertEquals(20.0 to 20_000.0, MicCalibrationBand.limits(Double.NaN, Double.NaN))

    @Test fun importerReportsCoverage() {
        val text = buildString {
            append("\"Sens Factor =-1.0dB\"\n")
            var f = 100.0
            while (f <= 5_000.0) { append("$f 0.5\n"); f *= 1.2 }
        }
        val r = TextFileImporter().import("cal.txt", text, ImportFormat.MIC_CALIBRATION) as ImportResult.Calibration
        assertEquals(100.0, r.coverageLowHz, 1e-9)
        assertEquals(true, r.coverageHighHz in 4_000.0..5_000.0)
    }
}
