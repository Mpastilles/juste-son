// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log2
import kotlin.math.pow
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/** The smoothed curves use every FFT line of the response, not a few values picked on the grid (D64). */
class DenseSmoothingTest {
    private val fs = 48_000
    private val grid = LogGrid.create()

    /** Direct sound then a random reverberation tail (RT60 0.4 s): hundreds of independent lines per third of octave. */
    private fun room(seed: Int): ImpulseResponse {
        val rnd = Random(seed)
        val x = DoubleArray(24_000) { 0.05 * (rnd.nextDouble() + rnd.nextDouble() + rnd.nextDouble() - 1.5) * exp(-6.9 * it / (0.4 * fs)) }
        x[0] = 1.0
        return ImpulseResponse(x, fs, 0, 0)
    }

    @Test
    fun `smoothed curve equals the average of all the lines of the window`() {
        var worst = 0.0
        for (seed in 1..5) {
            val ir = room(seed)
            val n = 65_536
            val re = ir.samples.copyOf(n)
            val im = DoubleArray(n)
            Fft.transform(re, im)
            val response = FrequencyResponse.fromImpulse(ir, grid)
            for (fraction in listOf(3.0, 6.0)) {
                val smooth = Smoothing.fractionalOctave(response, fraction)
                for (i in grid.indices) if (grid[i] in 300.0..16_000.0) {
                    // Window really covered: the grid points Smoothing takes, each with its cell of 1/48 octave.
                    val points = grid.indices.filter { j -> abs(log2(grid[maxOf(i, j)] / grid[minOf(i, j)])) <= 0.5 / fraction }
                    val lo = grid[points.first()] * 2.0.pow(-1.0 / 96) * n / fs
                    val hi = grid[points.last()] * 2.0.pow(1.0 / 96) * n / fs
                    val lines = lo.toInt() + 1..hi.toInt()
                    val expected = FrequencyResponse.powerToDb(lines.sumOf { re[it] * re[it] + im[it] * im[it] } / lines.count())
                    worst = maxOf(worst, abs(smooth.db[i] - expected))
                }
            }
        }
        // What remains: each cell counts the same whatever its width in Hz, and near 300 Hz the lines cut by the edges.
        assertTrue(worst < 0.5, "écart au pire $worst dB")
        println("lissage / toutes les raies : écart au pire $worst dB")
    }

    @Test
    fun `no step where the cells become wider than a line`() {
        // A smooth response stays the same from 20 Hz (cell narrower than a line) to 20 kHz (hundreds of lines).
        val lowPass = BandLimiter.lowPass(1_000.0, 0.7, fs)
        val x = DoubleArray(24_000).also { it[0] = 1.0 }
        val r = FrequencyResponse.fromImpulse(ImpulseResponse(Biquad(lowPass).process(x), fs, 0, 0), grid)
        for (i in grid.indices) {
            val d = r.db[i] - lowPass.magnitudeDb(grid[i], fs)
            assertTrue(abs(d) < 0.02, "${grid[i]} Hz : écart $d dB")
        }
    }
}
