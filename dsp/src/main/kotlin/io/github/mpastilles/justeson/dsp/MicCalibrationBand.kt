// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.max
import kotlin.math.min

/**
 * Correction band allowed by a microphone calibration that only covers part of 20 Hz–20 kHz.
 *
 * Outside the file's range, the calibration only extends the edge value: it knows nothing about the
 * microphone. The widened band ([EqDesignConfig] by default, 20 Hz–20 kHz) is therefore limited to the covered range,
 * without ever being narrower than the band of the uncalibrated microphone
 * ([EqDesignConfig.uncalibratedInternalMic], 40 Hz–5 kHz): a partial calibration takes nothing away.
 * Example: file 100 Hz–5 kHz → 40 Hz–5 kHz; file 10 Hz–20 kHz → 20 Hz–20 kHz; 30 Hz–12 kHz → same.
 */
object MicCalibrationBand {
    /** (low, high) of the correction band for a calibration covering [coverageLowHz]–[coverageHighHz]. */
    fun limits(coverageLowHz: Double, coverageHighHz: Double): Pair<Double, Double> {
        val wide = EqDesignConfig()
        val narrow = EqDesignConfig.uncalibratedInternalMic()
        val lo = if (coverageLowHz.isFinite()) coverageLowHz else wide.correctionLowHz
        val hi = if (coverageHighHz.isFinite()) coverageHighHz else wide.correctionHighHz
        return max(wide.correctionLowHz, min(lo, narrow.correctionLowHz)) to
            min(wide.correctionHighHz, max(hi, narrow.correctionHighHz))
    }

    /** Widened EQ rules, limited to the calibration's coverage. */
    fun config(coverageLowHz: Double, coverageHighHz: Double): EqDesignConfig {
        val (lo, hi) = limits(coverageLowHz, coverageHighHz)
        return EqDesignConfig().copy(correctionLowHz = lo, correctionHighHz = hi)
    }
}
