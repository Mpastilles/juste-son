// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DeconvolutionTest {
    private val fs = 48_000
    private val sweep = ExpSweep(sampleRate = fs, durationS = 3.0)
    private val x = sweep.generate()
    private val grid = LogGrid.create()

    private fun maxDeviation(r: FrequencyResponse, expected: (Double) -> Double, lo: Double, hi: Double): Double {
        var worst = 0.0
        for (i in r.freqs.indices) if (r.freqs[i] in lo..hi) worst = maxOf(worst, abs(r.db[i] - expected(r.freqs[i])))
        return worst
    }

    @Test
    fun boucleDirecteDonneUneReponsePlateEtLaLatence() {
        val latency = 9_600 // 200 ms, latence Bluetooth typique
        val rec = TestSignals.simulateRecording(x, emptyList(), fs, latency)
        val ir = Deconvolution.impulseResponse(rec, sweep, x)
        assertEquals(latency, ir.latencySamples)
        val r = FrequencyResponse.fromImpulse(ir, grid)
        val dev = maxDeviation(r, { 0.0 }, 25.0, 19_000.0)
        assertTrue(dev < 0.2, "écart max $dev dB")
    }

    @Test
    fun retrouveLaReponseDUnSystemeConnu() {
        val system = listOf(
            EqFilter(FilterType.PEAKING, 60.0, 8.0, 4.0),
            EqFilter(FilterType.PEAKING, 2_500.0, -6.0, 1.5),
            EqFilter(FilterType.HIGH_SHELF, 10_000.0, -4.0, 0.7),
        )
        val rec = TestSignals.simulateRecording(x, system, fs, latencySamples = 7_000, noiseRms = 1e-4)
        val r = FrequencyResponse.fromImpulse(Deconvolution.impulseResponse(rec, sweep, x), grid)
        val expected = { f: Double -> system.sumOf { it.magnitudeDb(f, fs) } }
        val dev = maxDeviation(r, expected, 30.0, 18_000.0)
        assertTrue(dev < 0.5, "écart max $dev dB")
    }

    @Test
    fun ignoreLaDistorsionHarmonique() {
        // Non-linéarité douce : harmoniques 2 et 3 à environ −30 dB.
        val rec = TestSignals.simulateRecording(x, emptyList(), fs, latencySamples = 4_800) { s ->
            s + 0.5 * s * s + 2.0 * s * s * s
        }
        val r = FrequencyResponse.fromImpulse(Deconvolution.impulseResponse(rec, sweep, x), grid)
        // La partie linéaire du 3e ordre ajoute un léger gain ; on vérifie surtout la planéité.
        val ref = r.meanDb(500.0, 2_000.0)
        val dev = maxDeviation(r, { ref }, 30.0, 18_000.0)
        assertTrue(dev < 0.5, "écart max $dev dB")
    }
}
