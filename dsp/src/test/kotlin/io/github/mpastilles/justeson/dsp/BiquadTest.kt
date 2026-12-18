// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BiquadTest {
    private val fs = 48_000

    @Test
    fun gainAuCentreDuPeaking() {
        val f = EqFilter(FilterType.PEAKING, 1_000.0, -6.0, 1.0)
        assertEquals(-6.0, f.magnitudeDb(1_000.0, fs), 1e-9)
        assertTrue(abs(f.magnitudeDb(20.0, fs)) < 0.05)
    }

    @Test
    fun plateaux() {
        val ls = EqFilter(FilterType.LOW_SHELF, 100.0, 6.0, 0.7)
        assertEquals(6.0, ls.magnitudeDb(20.0, fs), 0.2)
        assertTrue(abs(ls.magnitudeDb(5_000.0, fs)) < 0.05)
        val hs = EqFilter(FilterType.HIGH_SHELF, 8_000.0, -4.0, 0.7)
        assertTrue(abs(hs.magnitudeDb(100.0, fs)) < 0.05)
        assertEquals(-4.0, hs.magnitudeDb(20_000.0, fs), 0.5)
    }

    @Test
    fun traitementTemporelConformeALaReponseCalculee() {
        val filter = EqFilter(FilterType.PEAKING, 440.0, 9.0, 2.0)
        val bq = Biquad(filter.coefficients(fs))
        val freq = 440.0
        val x = DoubleArray(fs) { sin(2 * PI * freq * it / fs) }
        val y = bq.process(x)
        fun rms(a: DoubleArray, from: Int) = kotlin.math.sqrt(a.drop(from).sumOf { it * it } / (a.size - from))
        val gain = 20 * log10(rms(y, fs / 2) / rms(x, fs / 2))
        assertEquals(9.0, gain, 0.05)
    }
}
