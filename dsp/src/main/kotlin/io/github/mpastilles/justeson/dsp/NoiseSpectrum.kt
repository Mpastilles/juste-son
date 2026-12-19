// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/**
 * Densité spectrale du bruit de fond par la méthode de Welch (segments de [segment] échantillons,
 * fenêtre de Hann, recouvrement de moitié). Unité : puissance par échantillon et par raie, telle
 * qu'un bruit blanc de variance σ² donne σ² à toutes les fréquences. C'est l'unité qu'il faut pour
 * prévoir le bruit d'une réponse déconvoluée (voir [PointAnalyzer]) : bruit filtré par le filtre
 * inverse G puis fenêtré par w ⇒ puissance attendue Σw² · S(f) · |G(f)|² à la fréquence f.
 */
class NoiseSpectrum private constructor(private val psd: DoubleArray, private val sampleRate: Int, private val segment: Int) {

    /** Densité à la fréquence [f] (interpolation linéaire entre raies). */
    fun at(f: Double): Double {
        val pos = (f * segment / sampleRate).coerceIn(0.0, (psd.size - 1).toDouble())
        val k = pos.toInt().coerceAtMost(psd.size - 2)
        val t = pos - k
        return psd[k] * (1 - t) + psd[k + 1] * t
    }

    companion object {
        /** Spectre de [x][from, to[ ; null si l'extrait fait moins d'un segment. */
        fun welch(x: DoubleArray, from: Int, to: Int, sampleRate: Int, segment: Int = 8_192): NoiseSpectrum? {
            val a = max(from, 0)
            val b = min(to, x.size)
            if (b - a < segment) return null
            val win = DoubleArray(segment) { 0.5 * (1.0 - cos(2.0 * PI * (it + 0.5) / segment)) }
            val winEnergy = win.sumOf { it * it }
            val half = segment / 2
            val acc = DoubleArray(half + 1)
            val re = DoubleArray(segment)
            val im = DoubleArray(segment)
            var count = 0
            var s = a
            while (s + segment <= b) {
                for (i in 0 until segment) { re[i] = x[s + i] * win[i]; im[i] = 0.0 }
                Fft.transform(re, im)
                for (k in 0..half) acc[k] += re[k] * re[k] + im[k] * im[k]
                count++
                s += segment / 2
            }
            for (k in 0..half) acc[k] /= count * winEnergy
            return NoiseSpectrum(acc, sampleRate, segment)
        }

        /** Le plus grand des deux spectres à chaque fréquence (bruit avant et après les sweeps). */
        fun louder(a: NoiseSpectrum?, b: NoiseSpectrum?): NoiseSpectrum? {
            if (a == null) return b
            if (b == null || b.segment != a.segment) return a
            return NoiseSpectrum(DoubleArray(a.psd.size) { max(a.psd[it], b.psd[it]) }, a.sampleRate, a.segment)
        }
    }
}
