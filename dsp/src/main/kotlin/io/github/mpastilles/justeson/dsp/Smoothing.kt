// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.log2

/** Lissage par fractions d'octave, en moyenne de puissance. */
object Smoothing {

    /**
     * Lisse [response] avec une fenêtre rectangulaire de 1/N octave centrée,
     * où N = [fractionAt] (fréquence). La grille doit être logarithmique.
     */
    fun fractionalOctave(response: FrequencyResponse, fractionAt: (Double) -> Double): FrequencyResponse {
        val f = response.freqs
        val p = DoubleArray(f.size) { FrequencyResponse.dbToPower(response.db[it]) }
        val out = DoubleArray(f.size) { i ->
            val halfWidth = 0.5 / fractionAt(f[i])
            var s = 0.0
            var c = 0
            var j = i
            while (j >= 0 && log2(f[i] / f[j]) <= halfWidth) { s += p[j]; c++; j-- }
            j = i + 1
            while (j < f.size && log2(f[j] / f[i]) <= halfWidth) { s += p[j]; c++; j++ }
            FrequencyResponse.powerToDb(s / c)
        }
        return FrequencyResponse(f, out)
    }

    fun fractionalOctave(response: FrequencyResponse, fraction: Double): FrequencyResponse =
        fractionalOctave(response) { fraction }

    /** Lissage d'affichage : 1/6 d'octave. */
    fun forDisplay(response: FrequencyResponse) = fractionalOctave(response, 6.0)

    /** Lissage pour le calcul de la correction : 1/12 d'octave sous 300 Hz, 1/3 au-dessus. */
    fun forCorrection(response: FrequencyResponse) = fractionalOctave(response, ::correctionFraction)

    /** Fraction d'octave (N de 1/N) du lissage pour la correction à [f]. */
    fun correctionFraction(f: Double): Double = if (f < 300.0) 12.0 else 3.0

    /** Moyenne glissante de valeurs en dB (pas en puissance), sur 1/N octave. Sert aux tendances larges. */
    fun dbAverage(freqs: DoubleArray, values: DoubleArray, fraction: Double): DoubleArray {
        val halfWidth = 0.5 / fraction
        return DoubleArray(freqs.size) { i ->
            var s = 0.0
            var c = 0
            for (j in freqs.indices) {
                if (kotlin.math.abs(log2(freqs[j] / freqs[i])) <= halfWidth) { s += values[j]; c++ }
            }
            s / c
        }
    }
}
