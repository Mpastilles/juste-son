// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Sweep sinusoïdal exponentiel (méthode de Farina).
 *
 * Valeurs par défaut de la spec : 20 Hz à 20 kHz, 48 kHz, 6 s, fondus de 50 ms,
 * crête à −12 dBFS. L'interface limitera la durée à 3–10 s ; le cœur accepte
 * d'autres valeurs pour les tests.
 */
class ExpSweep(
    val sampleRate: Int = 48_000,
    val durationS: Double = 6.0,
    val startHz: Double = 20.0,
    val endHz: Double = 20_000.0,
    val fadeS: Double = 0.05,
    val peakDbfs: Double = -12.0,
) {
    init {
        require(sampleRate > 0)
        require(durationS > 0.0)
        require(startHz > 0.0 && endHz > startHz && endHz < sampleRate / 2.0) {
            "bande invalide : $startHz–$endHz Hz à $sampleRate Hz"
        }
        require(fadeS >= 0.0 && 2 * fadeS < durationS)
        require(peakDbfs <= 0.0)
    }

    val length: Int = (durationS * sampleRate).roundToInt()

    /** Fréquence instantanée (Hz) à l'instant [t] en secondes. */
    fun instantaneousFrequency(t: Double): Double =
        startHz * exp(t / durationS * ln(endHz / startHz))

    fun generate(): DoubleArray {
        val rate = ln(endHz / startHz)
        val k = 2.0 * PI * startHz * durationS / rate
        val amp = 10.0.pow(peakDbfs / 20.0)
        val fadeLen = (fadeS * sampleRate).roundToInt()
        return DoubleArray(length) { i ->
            val t = i.toDouble() / sampleRate
            val phase = k * (exp(t / durationS * rate) - 1.0)
            amp * sin(phase) * fade(i, fadeLen)
        }
    }

    private fun fade(i: Int, fadeLen: Int): Double {
        if (fadeLen == 0) return 1.0
        val fromEnd = length - 1 - i
        val pos = minOf(i, fromEnd)
        if (pos >= fadeLen) return 1.0
        return 0.5 * (1.0 - cos(PI * pos / fadeLen))
    }
}
