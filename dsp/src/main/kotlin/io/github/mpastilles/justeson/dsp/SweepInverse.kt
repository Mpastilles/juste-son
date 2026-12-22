// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min

/**
 * Inverse filter of a sweep, computed once for a given FFT size, then applied to
 * several recording excerpts (one per sweep). Same method as
 * [Deconvolution.rawImpulseResponse] (decision D11): regularized spectral division
 * H = Y·X* / (|X|² + ε), then minimum-phase band limiting.
 *
 * The circular deconvolution is exact if the excerpt contains the sweep and its whole response and
 * fits in [fftSize]: the size does not need to cover excerpt + sweep. The harmonics
 * (negative times) fold to the end of the buffer.
 */
class SweepInverse(
    val sweep: ExpSweep,
    val fftSize: Int,
    sweepSamples: DoubleArray = sweep.generate(),
    regularization: Double = 1e-4,
) {
    private val hr: DoubleArray
    private val hi: DoubleArray

    init {
        require(fftSize > 0 && fftSize and (fftSize - 1) == 0) { "taille de FFT : puissance de 2" }
        require(sweepSamples.size <= fftSize)
        val n = fftSize
        val half = n / 2
        val xr = sweepSamples.copyOf(n)
        val xi = DoubleArray(n)
        Fft.transform(xr, xi)
        val fs = sweep.sampleRate.toDouble()
        var sum = 0.0
        var count = 0
        for (k in 1..half) {
            val f = k * fs / n
            if (f >= sweep.startHz && f <= sweep.endHz) {
                sum += xr[k] * xr[k] + xi[k] * xi[k]
                count++
            }
        }
        val eps = regularization * sum / maxOf(count, 1)
        val (gr, gi) = Deconvolution.minimumPhaseBandLimit(n, fs, sweep.startHz, sweep.endHz)
        hr = DoubleArray(half + 1)
        hi = DoubleArray(half + 1)
        for (k in 0..half) {
            val d = xr[k] * xr[k] + xi[k] * xi[k] + eps
            // conj(X) / (|X|² + ε), multiplied by the band template.
            val ir = xr[k] / d
            val ii = -xi[k] / d
            hr[k] = ir * gr[k] - ii * gi[k]
            hi[k] = ir * gi[k] + ii * gr[k]
        }
    }

    /** |H|² of the inverse filter (band template included) at frequency [f], interpolated between bins. */
    fun gainSquaredAt(f: Double): Double {
        val pos = (f * fftSize / sweep.sampleRate).coerceIn(0.0, (fftSize / 2).toDouble())
        val k = pos.toInt().coerceAtMost(fftSize / 2 - 1)
        val t = pos - k
        val a = hr[k] * hr[k] + hi[k] * hi[k]
        val b = hr[k + 1] * hr[k + 1] + hi[k + 1] * hi[k + 1]
        return a * (1 - t) + b * t
    }

    /**
     * Raw impulse response (length [fftSize]) of the excerpt [recording][start, start+length[;
     * samples outside the recording are 0. Both edges of the excerpt get a
     * fade of [taperS] to avoid cutting clicks.
     */
    fun deconvolve(recording: DoubleArray, start: Int, length: Int, taperS: Double = 0.01): DoubleArray {
        val yr = DoubleArray(fftSize)
        deconvolve(recording, start, length, yr, DoubleArray(fftSize), taperS)
        return yr
    }

    /** Same as above in the work arrays [yr] and [yi] (size [fftSize], any content); result in [yr]. */
    internal fun deconvolve(recording: DoubleArray, start: Int, length: Int, yr: DoubleArray, yi: DoubleArray, taperS: Double = 0.01) {
        require(length in 1..fftSize && yr.size == fftSize && yi.size == fftSize)
        val n = fftSize
        val half = n / 2
        yr.fill(0.0)
        yi.fill(0.0)
        val from = maxOf(start, 0)
        val to = min(start + length, recording.size)
        for (i in from until to) yr[i - start] = recording[i]
        val taper = (taperS * sweep.sampleRate).toInt().coerceIn(1, length / 4)
        for (i in 0 until taper) {
            val w = 0.5 * (1.0 - cos(PI * i / taper))
            yr[i] *= w
            yr[length - 1 - i] *= w
        }
        Fft.transform(yr, yi)
        for (k in 0..half) {
            val r = yr[k] * hr[k] - yi[k] * hi[k]
            val m = yr[k] * hi[k] + yi[k] * hr[k]
            yr[k] = r
            yi[k] = m
            if (k in 1 until half) {
                yr[n - k] = r
                yi[n - k] = -m
            }
        }
        Fft.transform(yr, yi, inverse = true)
    }

    /**
     * Two excerpts of the same length deconvolved in a single pair of FFTs: the filter is real,
     * so filtering a + i·b gives filter(a) + i·filter(b). Same conventions as [deconvolve].
     */
    fun deconvolvePair(recording: DoubleArray, startA: Int, startB: Int, length: Int, taperS: Double = 0.01): Pair<DoubleArray, DoubleArray> {
        val yr = DoubleArray(fftSize)
        val yi = DoubleArray(fftSize)
        deconvolvePair(recording, startA, startB, length, yr, yi, taperS)
        return yr to yi
    }

    /** Same as above in the work arrays [yr] and [yi] (size [fftSize], any content): response A in [yr], B in [yi]. */
    internal fun deconvolvePair(
        recording: DoubleArray, startA: Int, startB: Int, length: Int, yr: DoubleArray, yi: DoubleArray, taperS: Double = 0.01,
    ) {
        require(length in 1..fftSize && yr.size == fftSize && yi.size == fftSize)
        val n = fftSize
        val half = n / 2
        yr.fill(0.0)
        yi.fill(0.0)
        for (i in maxOf(startA, 0) until min(startA + length, recording.size)) yr[i - startA] = recording[i]
        for (i in maxOf(startB, 0) until min(startB + length, recording.size)) yi[i - startB] = recording[i]
        val taper = (taperS * sweep.sampleRate).toInt().coerceIn(1, length / 4)
        for (i in 0 until taper) {
            val w = 0.5 * (1.0 - cos(PI * i / taper))
            yr[i] *= w; yr[length - 1 - i] *= w
            yi[i] *= w; yi[length - 1 - i] *= w
        }
        Fft.transform(yr, yi)
        // Filter with a real response: H(n−k) = conj(H(k)).
        for (k in 0 until n) {
            val m = if (k <= half) k else n - k
            val gr = hr[m]
            val gi = if (k <= half) hi[m] else -hi[m]
            val r = yr[k] * gr - yi[k] * gi
            val q = yr[k] * gi + yi[k] * gr
            yr[k] = r
            yi[k] = q
        }
        Fft.transform(yr, yi, inverse = true)
    }

    companion object {
        private val cache = LinkedHashMap<String, SweepInverse>()

        /**
         * Inverse filter kept in memory (2 entries at most, 4 MB each for 2¹⁹): all points
         * of a measurement use the same sweep, the calculation (4 large FFTs) is done only once.
         */
        fun cached(sweep: ExpSweep, fftSize: Int): SweepInverse {
            val key = "${sweep.sampleRate}/${sweep.durationS}/${sweep.startHz}/${sweep.endHz}/${sweep.fadeS}/${sweep.peakDbfs}/$fftSize"
            synchronized(cache) { cache[key]?.let { return it } }
            val inv = SweepInverse(sweep, fftSize)
            synchronized(cache) {
                cache[key] = inv
                while (cache.size > 2) cache.remove(cache.keys.first())
            }
            return inv
        }
    }
}

/** Butterworth band-pass filter of order 4 + 4 (two high-pass biquads, two low-pass). */
class BandLimiter(loHz: Double, hiHz: Double, sampleRate: Int) {
    private val stages: List<BiquadCoefficients>

    init {
        require(loHz > 0 && hiHz > loHz && hiHz < sampleRate / 2.0)
        // Quality factors of the two sections of a 4th-order Butterworth.
        val qs = doubleArrayOf(0.5412, 1.3066)
        stages = qs.map { highPass(loHz, it, sampleRate) } + qs.map { lowPass(hiHz, it, sampleRate) }
    }

    fun process(x: DoubleArray): DoubleArray {
        var y = x
        for (c in stages) y = Biquad(c).process(y)
        return y
    }

    /** Energy (sum of squares) of [x][from, to[ once filtered, the filter starting at [start]; nothing is copied. */
    fun energy(x: DoubleArray, start: Int, from: Int, to: Int): Double {
        val filters = stages.map { Biquad(it) }.toTypedArray()
        var s = 0.0
        for (i in start until to) {
            var y = x[i]
            for (f in filters) y = f.process(y)
            if (i >= from) s += y * y
        }
        return s
    }

    fun magnitudeDb(f: Double, sampleRate: Int): Double = stages.sumOf { it.magnitudeDb(f, sampleRate) }

    companion object {
        /** Second-order high-pass (RBJ). */
        fun highPass(f0: Double, q: Double, sampleRate: Int): BiquadCoefficients {
            val w0 = 2.0 * PI * f0 / sampleRate
            val cw = cos(w0)
            val alpha = kotlin.math.sin(w0) / (2.0 * q)
            return BiquadCoefficients.normalize(
                b0 = (1 + cw) / 2, b1 = -(1 + cw), b2 = (1 + cw) / 2,
                a0 = 1 + alpha, a1 = -2 * cw, a2 = 1 - alpha,
            )
        }

        /** Second-order low-pass (RBJ). */
        fun lowPass(f0: Double, q: Double, sampleRate: Int): BiquadCoefficients {
            val w0 = 2.0 * PI * f0 / sampleRate
            val cw = cos(w0)
            val alpha = kotlin.math.sin(w0) / (2.0 * q)
            return BiquadCoefficients.normalize(
                b0 = (1 - cw) / 2, b1 = 1 - cw, b2 = (1 - cw) / 2,
                a0 = 1 + alpha, a1 = -2 * cw, a2 = 1 - alpha,
            )
        }
    }
}
