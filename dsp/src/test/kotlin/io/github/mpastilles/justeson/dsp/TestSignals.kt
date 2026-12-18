// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.random.Random

/** Simulation d'une chaîne de mesure : enceinte + pièce (filtres), latence, bruit. */
object TestSignals {
    fun simulateRecording(
        sweep: DoubleArray,
        system: List<EqFilter>,
        sampleRate: Int,
        latencySamples: Int,
        tailSamples: Int = sampleRate,
        noiseRms: Double = 0.0,
        seed: Int = 42,
        nonlinearity: (Double) -> Double = { it },
    ): DoubleArray {
        val padded = DoubleArray(latencySamples + sweep.size + tailSamples)
        for (i in sweep.indices) padded[latencySamples + i] = nonlinearity(sweep[i])
        var y = padded
        for (f in system) y = Biquad(f.coefficients(sampleRate)).process(y)
        if (noiseRms > 0) {
            val rnd = Random(seed)
            for (i in y.indices) y[i] += noiseRms * gaussian(rnd)
        }
        return y
    }

    private fun gaussian(rnd: Random): Double {
        var u: Double
        do { u = rnd.nextDouble() } while (u == 0.0)
        return kotlin.math.sqrt(-2.0 * kotlin.math.ln(u)) * kotlin.math.cos(2 * Math.PI * rnd.nextDouble())
    }
}
