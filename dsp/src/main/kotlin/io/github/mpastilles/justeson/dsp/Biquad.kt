// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

enum class FilterType(val apoCode: String) {
    PEAKING("PK"),
    LOW_SHELF("LSC"),
    HIGH_SHELF("HSC"),
}

/** Filtre d'EQ paramétrique (formules RBJ « Audio EQ Cookbook »), à phase minimale. */
data class EqFilter(
    val type: FilterType,
    val freqHz: Double,
    val gainDb: Double,
    val q: Double,
) {
    init {
        require(freqHz > 0.0) { "fréquence invalide : $freqHz" }
        require(q > 0.0) { "Q invalide : $q" }
    }

    fun coefficients(sampleRate: Int): BiquadCoefficients {
        require(freqHz < sampleRate / 2.0) { "fréquence au-delà de Nyquist : $freqHz Hz" }
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * freqHz / sampleRate
        val cw = cos(w0)
        val alpha = sin(w0) / (2.0 * q)
        return when (type) {
            FilterType.PEAKING -> BiquadCoefficients.normalize(
                b0 = 1 + alpha * a, b1 = -2 * cw, b2 = 1 - alpha * a,
                a0 = 1 + alpha / a, a1 = -2 * cw, a2 = 1 - alpha / a,
            )
            FilterType.LOW_SHELF -> {
                val s = 2 * sqrt(a) * alpha
                BiquadCoefficients.normalize(
                    b0 = a * ((a + 1) - (a - 1) * cw + s),
                    b1 = 2 * a * ((a - 1) - (a + 1) * cw),
                    b2 = a * ((a + 1) - (a - 1) * cw - s),
                    a0 = (a + 1) + (a - 1) * cw + s,
                    a1 = -2 * ((a - 1) + (a + 1) * cw),
                    a2 = (a + 1) + (a - 1) * cw - s,
                )
            }
            FilterType.HIGH_SHELF -> {
                val s = 2 * sqrt(a) * alpha
                BiquadCoefficients.normalize(
                    b0 = a * ((a + 1) + (a - 1) * cw + s),
                    b1 = -2 * a * ((a - 1) + (a + 1) * cw),
                    b2 = a * ((a + 1) + (a - 1) * cw - s),
                    a0 = (a + 1) - (a - 1) * cw + s,
                    a1 = 2 * ((a - 1) - (a + 1) * cw),
                    a2 = (a + 1) - (a - 1) * cw - s,
                )
            }
        }
    }

    fun magnitudeDb(f: Double, sampleRate: Int): Double = coefficients(sampleRate).magnitudeDb(f, sampleRate)
}

/** Coefficients normalisés (a0 = 1). */
data class BiquadCoefficients(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {

    fun magnitudeDb(f: Double, sampleRate: Int): Double {
        val w = 2.0 * PI * f / sampleRate
        val c1 = cos(w); val s1 = sin(w)
        val c2 = cos(2 * w); val s2 = sin(2 * w)
        val nr = b0 + b1 * c1 + b2 * c2
        val ni = -(b1 * s1 + b2 * s2)
        val dr = 1 + a1 * c1 + a2 * c2
        val di = -(a1 * s1 + a2 * s2)
        return 10.0 * log10((nr * nr + ni * ni) / (dr * dr + di * di))
    }

    companion object {
        fun normalize(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double) =
            BiquadCoefficients(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
    }
}

/** Biquad en forme directe II transposée, pour traiter un signal (tests, simulation, rendu hors ligne). */
class Biquad(private val c: BiquadCoefficients) {
    private var z1 = 0.0
    private var z2 = 0.0

    fun reset() { z1 = 0.0; z2 = 0.0 }

    fun process(x: Double): Double {
        val y = c.b0 * x + z1
        z1 = c.b1 * x - c.a1 * y + z2
        z2 = c.b2 * x - c.a2 * y
        return y
    }

    fun process(input: DoubleArray): DoubleArray = DoubleArray(input.size) { process(input[it]) }
}
