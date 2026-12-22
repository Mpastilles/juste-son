// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Quality checks of a measurement (spec: clipping, noise, coherence, microphone limiter). */
object MeasurementChecks {

    fun peakDbfs(samples: DoubleArray, from: Int = 0, to: Int = samples.size): Double {
        var peak = 0.0
        for (i in max(from, 0) until min(to, samples.size)) peak = max(peak, abs(samples[i]))
        return 20.0 * log10(max(peak, 1e-15))
    }

    fun rmsDbfs(samples: DoubleArray, from: Int = 0, to: Int = samples.size): Double {
        require(to > from)
        var s = 0.0
        for (i in from until to) s += samples[i] * samples[i]
        return 20.0 * log10(max(sqrt(s / (to - from)), 1e-15))
    }

    /** The recorded peak must stay below −3 dBFS. */
    fun hasCaptureHeadroom(recording: DoubleArray, limitDbfs: Double = -3.0) = peakDbfs(recording) < limitDbfs

    /** Signal-to-noise ratio (dB) between the sweep part and the background noise measured before. Spec threshold: 40 dB. */
    fun snrDb(sweepPart: DoubleArray, noiseFloor: DoubleArray) = rmsDbfs(sweepPart) - rmsDbfs(noiseFloor)

    /**
     * Coherence of the two sweeps of one point: largest deviation (dB) between their
     * smoothed responses, in the given band. Beyond ~1 dB, a parasitic noise is likely.
     */
    fun sweepMismatchDb(a: FrequencyResponse, b: FrequencyResponse, loHz: Double = 40.0, hiHz: Double = 16_000.0): Double {
        val sa = Smoothing.forDisplay(a)
        val sb = Smoothing.forDisplay(b.resample(a.freqs))
        var worst = 0.0
        for (i in sa.freqs.indices) if (sa.freqs[i] in loHz..hiHz) worst = max(worst, abs(sa.db[i] - sb.db[i]))
        return worst
    }

    /**
     * Linearity test: 1 kHz played at −24 then −12 dBFS, the captured difference must be 12 dB ± 0.5 dB.
     * Otherwise a limiter or automatic gain control is active.
     */
    fun isLinear(capturedLowDb: Double, capturedHighDb: Double, expectedStepDb: Double = 12.0, toleranceDb: Double = 0.5) =
        abs((capturedHighDb - capturedLowDb) - expectedStepDb) <= toleranceDb

    /** The background noise dropped by more than 1 dB between before and after the sweep: the gain moved, point to redo. */
    fun gainMoved(noiseBeforeDb: Double, noiseAfterDb: Double, limitDb: Double = 1.0) = noiseBeforeDb - noiseAfterDb > limitDb
}
