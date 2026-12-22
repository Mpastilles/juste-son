// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * In-place radix-2 complex FFT, without external dependencies.
 *
 * Same operations as the textbook version, hence the same bits (FftSpeedTest), in an order that suits the cache: small
 * blocks are finished one after the other, and the passes are done two by two instead of crossing 8 MB each time.
 */
object Fft {

    /** Block done at once: 2 × 32 KB of data. */
    private const val BLOCK = 4_096

    /**
     * Cos/sin factors of one size, stored pass after pass so that each pass reads them in order: those of the pass of
     * half-length h are at h until 2h.
     */
    private class Twiddles(n: Int) {
        val cos = DoubleArray(n)
        val sin = DoubleArray(n)

        init {
            var h = 1
            while (h < n) {
                // Same expression as a single table of the full size: same bits.
                val step = n / (2 * h)
                for (m in 0 until h) {
                    cos[h + m] = cos(2.0 * PI * (m * step) / n)
                    sin[h + m] = sin(2.0 * PI * (m * step) / n)
                }
                h *= 2
            }
        }
    }

    /** Tables per size, shared between threads (8 MB for 2¹⁹). */
    private val tables = java.util.concurrent.ConcurrentHashMap<Int, Twiddles>()

    private fun twiddles(n: Int): Twiddles = tables.getOrPut(n) { Twiddles(n) }

    fun nextPowerOfTwo(n: Int): Int {
        require(n in 1..(1 shl 30)) { "taille hors limites : $n" }
        var p = 1
        while (p < n) p = p shl 1
        return p
    }

    /**
     * Transforms [re] and [im] in place. The size must be a power of 2.
     * The inverse transform is normalized by 1/n.
     */
    fun transform(re: DoubleArray, im: DoubleArray, inverse: Boolean = false) {
        val n = re.size
        require(n == im.size) { "re et im doivent avoir la même taille" }
        require(n > 0 && (n and (n - 1)) == 0) { "la taille doit être une puissance de 2 : $n" }
        if (n == 1) return

        // Bit-reversal permutation.
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }

        // Twiddle factor tables, computed once per size (precision and speed:
        // on a phone, recomputing n sines and cosines at each call cost as much as the FFT).
        val w = twiddles(n)
        val sign = if (inverse) 1.0 else -1.0

        val block = minOf(n, BLOCK)
        for (start in 0 until n step block) passes(re, im, w, sign, start, start + block, 1, block)
        if (block < n) passes(re, im, w, sign, 0, n, block, n)

        if (inverse) {
            val inv = 1.0 / n
            for (i in 0 until n) {
                re[i] *= inv
                im[i] *= inv
            }
        }
    }

    /** Passes of half-length [from] until [until] on [start]–[end]: one alone if their number is odd, then two by two. */
    private fun passes(re: DoubleArray, im: DoubleArray, w: Twiddles, sign: Double, start: Int, end: Int, from: Int, until: Int) {
        var h = from
        if (Integer.numberOfTrailingZeros(until / from) % 2 == 1) {
            single(re, im, w, sign, start, end, h)
            h *= 2
        }
        while (h < until) {
            double(re, im, w, sign, start, end, h)
            h *= 4
        }
    }

    private fun single(re: DoubleArray, im: DoubleArray, w: Twiddles, sign: Double, start: Int, end: Int, h: Int) {
        val cos = w.cos
        val sin = w.sin
        for (s in start until end step 2 * h) for (m in 0 until h) {
            val a = s + m
            val b = a + h
            val wr = cos[h + m]
            val wi = sign * sin[h + m]
            val tr = re[b] * wr - im[b] * wi
            val ti = re[b] * wi + im[b] * wr
            re[b] = re[a] - tr
            im[b] = im[a] - ti
            re[a] += tr
            im[a] += ti
        }
    }

    /** Passes of half-length [h] and 2[h] at once: the four values they share are read and written only once. */
    private fun double(re: DoubleArray, im: DoubleArray, w: Twiddles, sign: Double, start: Int, end: Int, h: Int) {
        val cos = w.cos
        val sin = w.sin
        for (s in start until end step 4 * h) for (m in 0 until h) {
            val a = s + m
            val b = a + h
            val c = b + h
            val d = c + h
            // First pass: a with b, c with d.
            var wr = cos[h + m]
            var wi = sign * sin[h + m]
            var tr = re[b] * wr - im[b] * wi
            var ti = re[b] * wi + im[b] * wr
            val br = re[a] - tr
            val bi = im[a] - ti
            val ar = re[a] + tr
            val ai = im[a] + ti
            tr = re[d] * wr - im[d] * wi
            ti = re[d] * wi + im[d] * wr
            val dr = re[c] - tr
            val di = im[c] - ti
            val cr = re[c] + tr
            val ci = im[c] + ti
            // Second pass: a with c, b with d.
            wr = cos[2 * h + m]
            wi = sign * sin[2 * h + m]
            tr = cr * wr - ci * wi
            ti = cr * wi + ci * wr
            re[c] = ar - tr
            im[c] = ai - ti
            re[a] = ar + tr
            im[a] = ai + ti
            wr = cos[3 * h + m]
            wi = sign * sin[3 * h + m]
            tr = dr * wr - di * wi
            ti = dr * wi + di * wr
            re[d] = br - tr
            im[d] = bi - ti
            re[b] = br + tr
            im[b] = bi + ti
        }
    }
}
