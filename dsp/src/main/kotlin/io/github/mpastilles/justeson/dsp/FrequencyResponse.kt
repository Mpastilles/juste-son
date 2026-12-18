// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.pow

/** Grille de fréquences logarithmique (1/48 d'octave par défaut, 20 Hz à 20 kHz). */
object LogGrid {
    fun create(startHz: Double = 20.0, endHz: Double = 20_000.0, pointsPerOctave: Int = 48): DoubleArray {
        require(startHz > 0 && endHz > startHz && pointsPerOctave > 0)
        val count = (log2(endHz / startHz) * pointsPerOctave).toInt() + 1
        return DoubleArray(count) { startHz * 2.0.pow(it.toDouble() / pointsPerOctave) }
    }
}

/** Réponse en fréquence en dB (pondération Z : aucune pondération) sur une grille de fréquences croissantes. */
class FrequencyResponse(val freqs: DoubleArray, val db: DoubleArray) {
    init {
        require(freqs.size == db.size) { "freqs et db doivent avoir la même taille" }
        require(freqs.isNotEmpty())
        for (i in 1 until freqs.size) require(freqs[i] > freqs[i - 1]) { "fréquences non croissantes" }
    }

    val size: Int get() = freqs.size

    /** Niveau interpolé à [f] (interpolation linéaire en log-fréquence, valeurs extrêmes prolongées). */
    fun valueAt(f: Double): Double {
        if (f <= freqs.first()) return db.first()
        if (f >= freqs.last()) return db.last()
        var lo = 0
        var hi = freqs.size - 1
        while (hi - lo > 1) {
            val mid = (lo + hi) ushr 1
            if (freqs[mid] <= f) lo = mid else hi = mid
        }
        val t = ln(f / freqs[lo]) / ln(freqs[hi] / freqs[lo])
        return db[lo] + t * (db[hi] - db[lo])
    }

    fun resample(grid: DoubleArray): FrequencyResponse =
        FrequencyResponse(grid.copyOf(), DoubleArray(grid.size) { valueAt(grid[it]) })

    /** Moyenne des dB entre [loHz] et [hiHz]. */
    fun meanDb(loHz: Double, hiHz: Double): Double {
        var s = 0.0
        var c = 0
        for (i in freqs.indices) if (freqs[i] in loHz..hiHz) { s += db[i]; c++ }
        require(c > 0) { "aucun point entre $loHz et $hiHz Hz" }
        return s / c
    }

    /** Décale la courbe pour que la moyenne 500 Hz–2 kHz soit à 0 dB (étape 7 de la chaîne de calcul). */
    fun normalized(loHz: Double = 500.0, hiHz: Double = 2_000.0): FrequencyResponse = offset(-meanDb(loHz, hiHz))

    fun offset(deltaDb: Double): FrequencyResponse =
        FrequencyResponse(freqs, DoubleArray(size) { db[it] + deltaDb })

    /** Soustrait une calibration de micro (écart du micro en dB par fréquence). */
    fun minusCalibration(calibration: FrequencyResponse): FrequencyResponse =
        FrequencyResponse(freqs, DoubleArray(size) { db[it] - calibration.valueAt(freqs[it]) })

    companion object {
        /** FFT de la réponse impulsionnelle, puis interpolation des puissances sur [grid]. */
        fun fromImpulse(ir: ImpulseResponse, grid: DoubleArray = LogGrid.create(), minFftSize: Int = 65_536): FrequencyResponse {
            val n = Fft.nextPowerOfTwo(max(minFftSize, ir.samples.size))
            val re = ir.samples.copyOf(n)
            val im = DoubleArray(n)
            Fft.transform(re, im)
            val half = n / 2
            val power = DoubleArray(half + 1) { re[it] * re[it] + im[it] * im[it] }
            val binHz = ir.sampleRate.toDouble() / n
            val out = DoubleArray(grid.size) { i ->
                val pos = (grid[i] / binHz).coerceIn(0.0, half.toDouble())
                val k = pos.toInt().coerceAtMost(half - 1)
                val t = pos - k
                val p = power[k] * (1 - t) + power[k + 1] * t
                powerToDb(p)
            }
            return FrequencyResponse(grid.copyOf(), out)
        }

        fun powerToDb(p: Double): Double = 10.0 * log10(max(p, 1e-30))
        fun dbToPower(db: Double): Double = 10.0.pow(db / 10.0)
    }
}
