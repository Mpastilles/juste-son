// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.log2

/** Fractional-octave smoothing, as a power average. */
object Smoothing {

    /**
     * Smooths [response] with a centred rectangular 1/N-octave window,
     * where N = [fractionAt] (frequency). The grid must be logarithmic.
     */
    fun fractionalOctave(response: FrequencyResponse, fractionAt: (Double) -> Double): FrequencyResponse {
        val f = response.freqs
        val p = DoubleArray(f.size) { FrequencyResponse.dbToPower(response.db[it]) }
        val out = DoubleArray(f.size) { i ->
            val halfWidth = 0.5 / fractionAt(f[i])
            var s = 0.0
            var c = 0
            var j = i
            while (j >= 0 && log2(f[i] / f[j]) <= halfWidth) { s += p[j]; c++; j-- }
            j = i + 1
            while (j < f.size && log2(f[j] / f[i]) <= halfWidth) { s += p[j]; c++; j++ }
            FrequencyResponse.powerToDb(s / c)
        }
        return FrequencyResponse(f, out)
    }

    fun fractionalOctave(response: FrequencyResponse, fraction: Double): FrequencyResponse =
        fractionalOctave(response) { fraction }

    /** Display smoothing: 1/6 octave. */
    fun forDisplay(response: FrequencyResponse) = fractionalOctave(response, 6.0)

    /** Smoothing for the correction calculation: 1/12 octave below 300 Hz, 1/3 above. */
    fun forCorrection(response: FrequencyResponse) = fractionalOctave(response, ::correctionFraction)

    /** Octave fraction (N of 1/N) of the correction smoothing at [f]. */
    fun correctionFraction(f: Double): Double = if (f < 300.0) 12.0 else 3.0

    /** Moving average of dB values (not powers), over 1/N octave. Used for broad trends. */
    fun dbAverage(freqs: DoubleArray, values: DoubleArray, fraction: Double): DoubleArray {
        val halfWidth = 0.5 / fraction
        return DoubleArray(freqs.size) { i ->
            var s = 0.0
            var c = 0
            for (j in freqs.indices) {
                if (kotlin.math.abs(log2(freqs[j] / freqs[i])) <= halfWidth) { s += values[j]; c++ }
            }
            s / c
        }
    }
}
