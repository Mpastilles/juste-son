// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

/**
 * Faithful rewrite, for the tests, of the pre-EQ processing of `DPFrequency` (AOSP): symmetric
 * square-root Hann window for analysis and synthesis, hop N/2, real factors per bin, real inverse
 * FFT (only the lower half of the spectrum counts), overlap-add.
 * Used to check the analytical model of [DynamicsProcessingMapper.realizedDb].
 */
class DpSimulator(private val sampleRate: Int, private val n: Int, settings: DpEqSettings) {
    private val half = n / 2
    private val window = DoubleArray(n) { i ->
        // fill_window(RDSP_WINDOW_HANNING_FLAT_TOP, n, n/2) then sqrt.
        val k = if (i < half) i else i - (n - 2 * half)
        kotlin.math.sqrt(0.5 * (1.0 - cos(2.0 * PI * k / (n - 1))))
    }
    private val factors = DoubleArray(half + 1) { 1.0 }

    init {
        val input = 10.0.pow(settings.inputGainDb / 20.0)
        var next = 0
        for (b in settings.bands) {
            val stop = floor(0.5 + b.cutoffHz.toDouble() * n / sampleRate).toInt()
            val g = 10.0.pow(b.gainDb / 20.0) * input
            var k = next
            while (k <= stop && k < half) { factors[k] = g; k++ }
            next = stop + 1
        }
    }

    fun process(x: DoubleArray): DoubleArray {
        val hop = n - half
        val out = DoubleArray(x.size + n)
        val re = DoubleArray(n)
        val im = DoubleArray(n)
        var pos = -half
        while (pos + n <= x.size) {
            for (i in 0 until n) {
                val idx = pos + i
                re[i] = (if (idx >= 0) x[idx] else 0.0) * window[i]
                im[i] = 0.0
            }
            Fft.transform(re, im)
            // Factors on 0..N/2−1 (the Nyquist bin is not touched), then Hermitian symmetry.
            for (k in 0 until half) { re[k] *= factors[k]; im[k] *= factors[k] }
            for (k in 1 until half) { re[n - k] = re[k]; im[n - k] = -im[k] }
            Fft.transform(re, im, inverse = true)
            for (i in 0 until n) {
                val idx = pos + i
                if (idx >= 0) out[idx] += re[i] * window[i]
            }
            pos += hop
        }
        return out.copyOf(x.size)
    }

    /** Gain (dB) measured on a stationary sinusoid at [f] Hz (projection over a whole number of blocks). */
    fun sineGainDb(f: Double, blocks: Int = 24): Double {
        val len = (blocks + 4) * n
        val w = 2.0 * PI * f / sampleRate
        val x = DoubleArray(len) { cos(w * it) }
        val y = process(x)
        var sr = 0.0; var si = 0.0
        val from = 2 * n
        val to = from + blocks * half
        for (t in from until to) { sr += y[t] * cos(w * t); si += y[t] * sin(w * t) }
        val amp = 2.0 * hypot(sr, si) / (to - from)
        return 20.0 * log10(amp)
    }
}
