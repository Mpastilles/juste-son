// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/** The FFT against its plain version (one pass after the other): same bits, and time of both. */
class FftSpeedTest {

    /** Textbook radix-2 FFT, as [Fft.transform] was written until 22/12/2026. */
    private fun plain(re: DoubleArray, im: DoubleArray, inverse: Boolean, cosTable: DoubleArray, sinTable: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        val sign = if (inverse) 1.0 else -1.0
        var len = 2
        while (len <= n) {
            val half = len / 2
            for (start in 0 until n step len) for (m in 0 until half) {
                val a = start + m
                val b = a + half
                val wr = cosTable[m * (n / len)]
                val wi = sign * sinTable[m * (n / len)]
                val tr = re[b] * wr - im[b] * wi
                val ti = re[b] * wi + im[b] * wr
                re[b] = re[a] - tr
                im[b] = im[a] - ti
                re[a] += tr
                im[a] += ti
            }
            len *= 2
        }
        if (inverse) { val inv = 1.0 / n; for (i in 0 until n) { re[i] *= inv; im[i] *= inv } }
    }

    private fun table(n: Int, f: (Double) -> Double) = DoubleArray(maxOf(n / 2, 1)) { f(2.0 * PI * it / n) }

    /** Same operations in another order of the memory: no tolerance needed. */
    @Test
    fun `same bits as the plain FFT for every size`() {
        for (p in 0..19) for (inverse in listOf(false, true)) {
            val n = 1 shl p
            val rnd = Random(p)
            val re = DoubleArray(n) { rnd.nextDouble(-1.0, 1.0) }
            val im = DoubleArray(n) { rnd.nextDouble(-1.0, 1.0) }
            val re2 = re.copyOf()
            val im2 = im.copyOf()
            plain(re, im, inverse, table(n, ::cos), table(n, ::sin))
            Fft.transform(re2, im2, inverse)
            for (i in 0 until n) assertTrue(re[i].toRawBits() == re2[i].toRawBits() && im[i].toRawBits() == im2[i].toRawBits(), "2^$p inverse=$inverse, $i")
        }
    }

    private fun median(count: Int, warmUp: Int, block: () -> Unit): Double {
        repeat(warmUp) { block() }
        return List(count) { val t = System.nanoTime(); block(); (System.nanoTime() - t) / 1e6 }.sorted()[count / 2]
    }

    /** Figures only (they depend on the computer), with FFT_BENCH=1; run on its own for a reliable result. */
    @Test
    fun timeOfTheFftAndOfAnAnalysis() {
        if (System.getenv("FFT_BENCH") != "1") return
        for ((p, count) in listOf(16 to 60, 19 to 25)) {
            val n = 1 shl p
            val rnd = Random(1)
            val re = DoubleArray(n) { rnd.nextDouble(-1.0, 1.0) }
            val im = DoubleArray(n) { rnd.nextDouble(-1.0, 1.0) }
            val c = table(n, ::cos)
            val s = table(n, ::sin)
            // Forward then inverse: the values keep their size.
            val old = median(count, 15) { plain(re, im, false, c, s); plain(re, im, true, c, s) } / 2
            val new = median(count, 15) { Fft.transform(re, im); Fft.transform(re, im, inverse = true) } / 2
            println(String.format(Locale.ROOT, "FFT 2^%d : %.2f ms, version simple %.2f ms (rapport %.2f)", p, new, old, old / new))
        }
        val sc = PointScenario(plan = SweepPlan(sweepsPerPoint = 3))
        val rec = sc.record()
        val analyzer = PointAnalyzer(sc.plan)
        println(String.format(Locale.ROOT, "analyse d'un point, 3 sweeps : %.1f ms", median(21, 10) { analyzer.analyse(rec, sc.playStartIndex) }))
    }
}
