// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.roundToInt

/** Extracted impulse response, with the position of the peak in the recording. */
class ImpulseResponse(
    val samples: DoubleArray,
    val sampleRate: Int,
    /** Index of the peak in [samples]. */
    val peakIndex: Int,
    /** Index of the peak in the raw response, i.e. the latency in samples. */
    val latencySamples: Int,
)

/**
 * Deconvolution of a recording by the emitted sweep.
 *
 * The recording starts before playback: the latency (Bluetooth included)
 * does not need to be known, the response peak arrives wherever it arrives.
 * Harmonic distortion products fall before the peak (negative times,
 * hence at the end of the circular buffer) and are removed by the windowing.
 */
object Deconvolution {

    /**
     * Raw impulse response, of power-of-2 length, by regularized spectral
     * division H = Y·X* / (|X|² + ε), limited to the sweep band.
     */
    fun rawImpulseResponse(
        recording: DoubleArray,
        sweep: ExpSweep,
        sweepSamples: DoubleArray = sweep.generate(),
        regularization: Double = 1e-4,
    ): DoubleArray {
        val n = Fft.nextPowerOfTwo(recording.size + sweepSamples.size)
        val xr = sweepSamples.copyOf(n)
        val xi = DoubleArray(n)
        val yr = recording.copyOf(n)
        val yi = DoubleArray(n)
        Fft.transform(xr, xi)
        Fft.transform(yr, yi)

        val fs = sweep.sampleRate.toDouble()
        val half = n / 2
        // Average power of the sweep in its band, for a relative regularization.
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

        // Minimum-phase band limiting: no pre-ringing before the peak,
        // which the windowing would cut off and which would distort the low end of the spectrum.
        val (gr, gi) = minimumPhaseBandLimit(n, fs, sweep.startHz, sweep.endHz)

        val hr = DoubleArray(n)
        val hi = DoubleArray(n)
        for (k in 0..half) {
            val p = xr[k] * xr[k] + xi[k] * xi[k]
            // Y · conj(X) / (|X|² + ε)
            val nr = (yr[k] * xr[k] + yi[k] * xi[k]) / (p + eps)
            val ni = (yi[k] * xr[k] - yr[k] * xi[k]) / (p + eps)
            hr[k] = nr * gr[k] - ni * gi[k]
            hi[k] = nr * gi[k] + ni * gr[k]
            if (k in 1 until half) {
                hr[n - k] = hr[k]
                hi[n - k] = -hi[k]
            }
        }
        Fft.transform(hr, hi, inverse = true)
        return hr
    }

    /**
     * Extracts the useful response around the peak: [preMs] before (fade-in),
     * [lengthMs] in total, fade-out over the last fraction [fadeOutFraction].
     * The peak search is limited to [searchLength] samples (by default the
     * recording length), to ignore the harmonics area.
     */
    fun extract(
        raw: DoubleArray,
        sampleRate: Int,
        searchLength: Int = raw.size / 2,
        preMs: Double = 5.0,
        lengthMs: Double = 500.0,
        fadeOutFraction: Double = 0.2,
    ): ImpulseResponse {
        val n = raw.size
        var peak = 0
        var peakAbs = -1.0
        for (i in 0 until minOf(searchLength, n)) {
            val a = abs(raw[i])
            if (a > peakAbs) {
                peakAbs = a
                peak = i
            }
        }
        return extractAt(raw, sampleRate, peak, preMs, preMs, lengthMs, fadeOutFraction)
    }

    /**
     * Window of the response around the peak [peak] of [raw] (circular indices): [preMs] before the
     * peak, including a fade-in over the first [fadeInMs], [lengthMs] in total, fade-out
     * over the last fraction [fadeOutFraction]. A [preMs] larger than [fadeInMs] keeps intact
     * the energy that arrives before the peak (response spread by a rate mismatch, see [ClockDrift]).
     */
    fun extractAt(
        raw: DoubleArray,
        sampleRate: Int,
        peak: Int,
        preMs: Double = 5.0,
        fadeInMs: Double = preMs,
        lengthMs: Double = 500.0,
        fadeOutFraction: Double = 0.2,
    ): ImpulseResponse {
        val n = raw.size
        val w = window(sampleRate, preMs, fadeInMs, lengthMs, fadeOutFraction)
        val pre = (preMs * sampleRate / 1000.0).roundToInt()
        val out = DoubleArray(w.size) { i -> raw[Math.floorMod(peak - pre + i, n)] * w[i] }
        return ImpulseResponse(out, sampleRate, pre, peak)
    }

    /** Window applied by [extractAt] (to compute the noise it lets through). */
    fun window(sampleRate: Int, preMs: Double, fadeInMs: Double, lengthMs: Double, fadeOutFraction: Double): DoubleArray {
        val pre = (preMs * sampleRate / 1000.0).roundToInt()
        val fadeIn = (fadeInMs * sampleRate / 1000.0).roundToInt().coerceIn(0, pre)
        val len = (lengthMs * sampleRate / 1000.0).roundToInt().coerceAtLeast(pre + 2)
        val fadeOut = (len * fadeOutFraction).roundToInt().coerceAtLeast(1)
        return DoubleArray(len) { i ->
            var w = 1.0
            if (i < fadeIn) w = 0.5 * (1.0 - cos(PI * i / fadeIn))
            val fromEnd = len - 1 - i
            if (fromEnd < fadeOut) w *= 0.5 * (1.0 - cos(PI * fromEnd / fadeOut))
            w
        }
    }

    /** Shortcut: recording → windowed impulse response. */
    fun impulseResponse(
        recording: DoubleArray,
        sweep: ExpSweep,
        sweepSamples: DoubleArray = sweep.generate(),
        lengthMs: Double = 500.0,
    ): ImpulseResponse {
        val raw = rawImpulseResponse(recording, sweep, sweepSamples)
        return extract(raw, sweep.sampleRate, searchLength = recording.size, lengthMs = lengthMs)
    }

    /**
     * Minimum-phase version of the [bandTaper] template, by the cepstrum method:
     * same magnitude, phase derived from the logarithm of the magnitude.
     */
    internal fun minimumPhaseBandLimit(n: Int, fs: Double, lo: Double, hi: Double): Pair<DoubleArray, DoubleArray> {
        val half = n / 2
        val floor = 1e-6 // −120 dB out of band
        val cr = DoubleArray(n)
        val ci = DoubleArray(n)
        for (k in 0..half) {
            val g = maxOf(bandTaper(k * fs / n, lo, hi, fs / 2.0), floor)
            cr[k] = kotlin.math.ln(g)
            if (k in 1 until half) cr[n - k] = cr[k]
        }
        Fft.transform(cr, ci, inverse = true)
        // Causal folding of the cepstrum.
        for (k in 1 until half) { cr[k] *= 2.0; ci[k] *= 2.0 }
        for (k in half + 1 until n) { cr[k] = 0.0; ci[k] = 0.0 }
        Fft.transform(cr, ci)
        val gr = DoubleArray(half + 1)
        val gi = DoubleArray(half + 1)
        for (k in 0..half) {
            val m = kotlin.math.exp(cr[k])
            gr[k] = m * cos(ci[k])
            gi[k] = m * kotlin.math.sin(ci[k])
        }
        return gr to gi
    }

    /** Gain 1 in the band, cosine transition over half an octave below the band and up to Nyquist above. */
    private fun bandTaper(f: Double, lo: Double, hi: Double, nyquist: Double): Double {
        if (f >= lo && f <= hi) return 1.0
        if (f < lo) {
            if (f <= 0.0) return 0.0
            val oct = log2(lo / f)
            if (oct >= 0.5) return 0.0
            return 0.5 * (1.0 + cos(PI * oct / 0.5))
        }
        val span = nyquist - hi
        if (span <= 0.0) return 0.0
        val x = (f - hi) / span
        if (x >= 1.0) return 0.0
        return 0.5 * (1.0 + cos(PI * x))
    }
}
