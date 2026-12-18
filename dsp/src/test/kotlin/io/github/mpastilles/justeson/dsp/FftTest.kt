// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FftTest {
    @Test
    fun allerRetourRestitueLeSignal() {
        val n = 1024
        val x = DoubleArray(n) { sin(it * 0.37) + 0.1 * it % 7 }
        val re = x.copyOf(); val im = DoubleArray(n)
        Fft.transform(re, im)
        Fft.transform(re, im, inverse = true)
        for (i in 0 until n) assertEquals(x[i], re[i], 1e-9)
    }

    @Test
    fun sinusTombeDansLeBonBin() {
        val n = 4096
        val re = DoubleArray(n) { sin(2 * PI * 100 * it / n) }
        val im = DoubleArray(n)
        Fft.transform(re, im)
        val mags = DoubleArray(n / 2) { kotlin.math.hypot(re[it], im[it]) }
        val peak = mags.indices.maxBy { mags[it] }
        assertEquals(100, peak)
        assertEquals(n / 2.0, mags[100], 1e-6)
        assertTrue(abs(mags[99]) < 1e-6)
    }

    @Test
    fun puissanceDeDeux() {
        assertEquals(1, Fft.nextPowerOfTwo(1))
        assertEquals(1024, Fft.nextPowerOfTwo(1000))
        assertEquals(1024, Fft.nextPowerOfTwo(1024))
    }
}
