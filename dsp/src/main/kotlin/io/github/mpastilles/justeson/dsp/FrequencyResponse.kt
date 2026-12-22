// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/** Logarithmic frequency grid (1/48 octave by default, 20 Hz to 20 kHz). */
object LogGrid {
    fun create(startHz: Double = 20.0, endHz: Double = 20_000.0, pointsPerOctave: Int = 48): DoubleArray {
        require(startHz > 0 && endHz > startHz && pointsPerOctave > 0)
        val count = (log2(endHz / startHz) * pointsPerOctave).toInt() + 1
        return DoubleArray(count) { startHz * 2.0.pow(it.toDouble() / pointsPerOctave) }
    }
}

/** Frequency response in dB (Z weighting: no weighting) on a grid of increasing frequencies. */
class FrequencyResponse(val freqs: DoubleArray, val db: DoubleArray) {
    init {
        require(freqs.size == db.size) { "freqs et db doivent avoir la même taille" }
        require(freqs.isNotEmpty())
        for (i in 1 until freqs.size) require(freqs[i] > freqs[i - 1]) { "fréquences non croissantes" }
    }

    val size: Int get() = freqs.size

    /** Level interpolated at [f] (linear interpolation in log-frequency, extreme values extended). */
    fun valueAt(f: Double): Double {
        if (f <= freqs.first()) return db.first()
        if (f >= freqs.last()) return db.last()
        var lo = 0
        var hi = freqs.size - 1
        while (hi - lo > 1) {
            val mid = (lo + hi) ushr 1
            if (freqs[mid] <= f) lo = mid else hi = mid
        }
        val t = ln(f / freqs[lo]) / ln(freqs[hi] / freqs[lo])
        return db[lo] + t * (db[hi] - db[lo])
    }

    fun resample(grid: DoubleArray): FrequencyResponse =
        FrequencyResponse(grid.copyOf(), DoubleArray(grid.size) { valueAt(grid[it]) })

    /** Mean of the dB values between [loHz] and [hiHz]. */
    fun meanDb(loHz: Double, hiHz: Double): Double {
        var s = 0.0
        var c = 0
        for (i in freqs.indices) if (freqs[i] in loHz..hiHz) { s += db[i]; c++ }
        require(c > 0) { "aucun point entre $loHz et $hiHz Hz" }
        return s / c
    }

    /** Shifts the curve so that the 500 Hz–2 kHz mean is at 0 dB (step 7 of the calculation chain). */
    fun normalized(loHz: Double = 500.0, hiHz: Double = 2_000.0): FrequencyResponse = offset(-meanDb(loHz, hiHz))

    fun offset(deltaDb: Double): FrequencyResponse =
        FrequencyResponse(freqs, DoubleArray(size) { db[it] + deltaDb })

    /** Subtracts a microphone calibration (microphone deviation in dB per frequency). */
    fun minusCalibration(calibration: FrequencyResponse): FrequencyResponse =
        FrequencyResponse(freqs, DoubleArray(size) { db[it] - calibration.valueAt(freqs[it]) })

    companion object {
        /**
         * FFT of the impulse response, then average of the powers over the cell of each point of [grid], which goes halfway
         * (in octaves) to its neighbours (D64). All the lines count, so [Smoothing] then averages everything the
         * response contains. The spectrum is taken as continuous (straight between two bins) and integrated exactly:
         * where a cell is narrower than a bin, this is the interpolated value, without a step between the two cases.
         */
        fun fromImpulse(ir: ImpulseResponse, grid: DoubleArray = LogGrid.create(), minFftSize: Int = 65_536): FrequencyResponse {
            val n = Fft.nextPowerOfTwo(max(minFftSize, ir.samples.size))
            val re = ir.samples.copyOf(n)
            val im = DoubleArray(n)
            Fft.transform(re, im)
            val half = n / 2
            val power = DoubleArray(half + 1) { re[it] * re[it] + im[it] * im[it] }
            val binHz = ir.sampleRate.toDouble() / n
            // Running integral of the spectrum, in bins.
            val sum = DoubleArray(half + 1)
            for (k in 1..half) sum[k] = sum[k - 1] + 0.5 * (power[k - 1] + power[k])
            fun integral(pos: Double): Double {
                val k = pos.toInt().coerceAtMost(half - 1)
                val t = pos - k
                return sum[k] + t * power[k] + 0.5 * t * t * (power[k + 1] - power[k])
            }
            fun pos(f: Double) = (f / binHz).coerceIn(0.0, half.toDouble())
            val out = DoubleArray(grid.size) { i ->
                // Half-ratio to the neighbour; at both ends, the same as on the other side.
                val below = sqrt(if (i > 0) grid[i] / grid[i - 1] else if (grid.size > 1) grid[1] / grid[0] else 1.0)
                val above = sqrt(if (i < grid.size - 1) grid[i + 1] / grid[i] else if (i > 0) grid[i] / grid[i - 1] else 1.0)
                val lo = pos(grid[i] / below)
                val hi = pos(grid[i] * above)
                if (hi > lo) powerToDb((integral(hi) - integral(lo)) / (hi - lo))
                else { // single frequency, or beyond half the sampling rate
                    val k = lo.toInt().coerceAtMost(half - 1)
                    powerToDb(power[k] * (1 - (lo - k)) + power[k + 1] * (lo - k))
                }
            }
            return FrequencyResponse(grid.copyOf(), out)
        }

        fun powerToDb(p: Double): Double = 10.0 * log10(max(p, 1e-30))
        fun dbToPower(db: Double): Double = 10.0.pow(db / 10.0)
    }
}
