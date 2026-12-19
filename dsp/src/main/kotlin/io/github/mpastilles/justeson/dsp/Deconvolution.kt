// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.roundToInt

/** Réponse impulsionnelle extraite, avec la position du pic dans l'enregistrement. */
class ImpulseResponse(
    val samples: DoubleArray,
    val sampleRate: Int,
    /** Index du pic dans [samples]. */
    val peakIndex: Int,
    /** Index du pic dans la réponse brute, c'est-à-dire la latence en échantillons. */
    val latencySamples: Int,
)

/**
 * Déconvolution d'un enregistrement par le sweep émis.
 *
 * L'enregistrement commence avant la lecture : la latence (Bluetooth comprise)
 * n'a pas besoin d'être connue, le pic de la réponse arrive là où il arrive.
 * Les produits de distorsion harmonique tombent avant le pic (temps négatifs,
 * donc en fin de buffer circulaire) et sont écartés par le fenêtrage.
 */
object Deconvolution {

    /**
     * Réponse impulsionnelle brute, de longueur puissance de 2, par division
     * spectrale régularisée H = Y·X* / (|X|² + ε), limitée à la bande du sweep.
     */
    fun rawImpulseResponse(
        recording: DoubleArray,
        sweep: ExpSweep,
        sweepSamples: DoubleArray = sweep.generate(),
        regularization: Double = 1e-4,
    ): DoubleArray {
        val n = Fft.nextPowerOfTwo(recording.size + sweepSamples.size)
        val xr = sweepSamples.copyOf(n)
        val xi = DoubleArray(n)
        val yr = recording.copyOf(n)
        val yi = DoubleArray(n)
        Fft.transform(xr, xi)
        Fft.transform(yr, yi)

        val fs = sweep.sampleRate.toDouble()
        val half = n / 2
        // Puissance moyenne du sweep dans sa bande, pour une régularisation relative.
        var sum = 0.0
        var count = 0
        for (k in 1..half) {
            val f = k * fs / n
            if (f >= sweep.startHz && f <= sweep.endHz) {
                sum += xr[k] * xr[k] + xi[k] * xi[k]
                count++
            }
        }
        val eps = regularization * sum / maxOf(count, 1)

        // Limitation de bande à phase minimale : pas de pré-oscillation avant le pic,
        // qui serait coupée par le fenêtrage et fausserait le bas du spectre.
        val (gr, gi) = minimumPhaseBandLimit(n, fs, sweep.startHz, sweep.endHz)

        val hr = DoubleArray(n)
        val hi = DoubleArray(n)
        for (k in 0..half) {
            val p = xr[k] * xr[k] + xi[k] * xi[k]
            // Y · conj(X) / (|X|² + ε)
            val nr = (yr[k] * xr[k] + yi[k] * xi[k]) / (p + eps)
            val ni = (yi[k] * xr[k] - yr[k] * xi[k]) / (p + eps)
            hr[k] = nr * gr[k] - ni * gi[k]
            hi[k] = nr * gi[k] + ni * gr[k]
            if (k in 1 until half) {
                hr[n - k] = hr[k]
                hi[n - k] = -hi[k]
            }
        }
        Fft.transform(hr, hi, inverse = true)
        return hr
    }

    /**
     * Extrait la réponse utile autour du pic : [preMs] avant (fondu d'entrée),
     * [lengthMs] au total, fondu de sortie sur la dernière fraction [fadeOutFraction].
     * La recherche du pic se limite à [searchLength] échantillons (par défaut la
     * longueur de l'enregistrement), pour ignorer la zone des harmoniques.
     */
    fun extract(
        raw: DoubleArray,
        sampleRate: Int,
        searchLength: Int = raw.size / 2,
        preMs: Double = 5.0,
        lengthMs: Double = 500.0,
        fadeOutFraction: Double = 0.2,
    ): ImpulseResponse {
        val n = raw.size
        var peak = 0
        var peakAbs = -1.0
        for (i in 0 until minOf(searchLength, n)) {
            val a = abs(raw[i])
            if (a > peakAbs) {
                peakAbs = a
                peak = i
            }
        }
        return extractAt(raw, sampleRate, peak, preMs, preMs, lengthMs, fadeOutFraction)
    }

    /**
     * Fenêtre de la réponse autour du pic [peak] de [raw] (indices circulaires) : [preMs] avant le
     * pic, dont un fondu d'entrée sur les [fadeInMs] premières, [lengthMs] au total, fondu de sortie
     * sur la dernière fraction [fadeOutFraction]. Un [preMs] plus grand que [fadeInMs] garde intacte
     * l'énergie qui arrive avant le pic (réponse étalée par un écart de cadence, voir [ClockDrift]).
     */
    fun extractAt(
        raw: DoubleArray,
        sampleRate: Int,
        peak: Int,
        preMs: Double = 5.0,
        fadeInMs: Double = preMs,
        lengthMs: Double = 500.0,
        fadeOutFraction: Double = 0.2,
    ): ImpulseResponse {
        val n = raw.size
        val w = window(sampleRate, preMs, fadeInMs, lengthMs, fadeOutFraction)
        val pre = (preMs * sampleRate / 1000.0).roundToInt()
        val out = DoubleArray(w.size) { i -> raw[Math.floorMod(peak - pre + i, n)] * w[i] }
        return ImpulseResponse(out, sampleRate, pre, peak)
    }

    /** Fenêtre appliquée par [extractAt] (pour calculer le bruit qu'elle laisse passer). */
    fun window(sampleRate: Int, preMs: Double, fadeInMs: Double, lengthMs: Double, fadeOutFraction: Double): DoubleArray {
        val pre = (preMs * sampleRate / 1000.0).roundToInt()
        val fadeIn = (fadeInMs * sampleRate / 1000.0).roundToInt().coerceIn(0, pre)
        val len = (lengthMs * sampleRate / 1000.0).roundToInt().coerceAtLeast(pre + 2)
        val fadeOut = (len * fadeOutFraction).roundToInt().coerceAtLeast(1)
        return DoubleArray(len) { i ->
            var w = 1.0
            if (i < fadeIn) w = 0.5 * (1.0 - cos(PI * i / fadeIn))
            val fromEnd = len - 1 - i
            if (fromEnd < fadeOut) w *= 0.5 * (1.0 - cos(PI * fromEnd / fadeOut))
            w
        }
    }

    /** Raccourci : enregistrement → réponse impulsionnelle fenêtrée. */
    fun impulseResponse(
        recording: DoubleArray,
        sweep: ExpSweep,
        sweepSamples: DoubleArray = sweep.generate(),
        lengthMs: Double = 500.0,
    ): ImpulseResponse {
        val raw = rawImpulseResponse(recording, sweep, sweepSamples)
        return extract(raw, sweep.sampleRate, searchLength = recording.size, lengthMs = lengthMs)
    }

    /**
     * Version à phase minimale du gabarit [bandTaper], par la méthode du cepstre :
     * même module, phase déduite du logarithme du module.
     */
    internal fun minimumPhaseBandLimit(n: Int, fs: Double, lo: Double, hi: Double): Pair<DoubleArray, DoubleArray> {
        val half = n / 2
        val floor = 1e-6 // −120 dB hors bande
        val cr = DoubleArray(n)
        val ci = DoubleArray(n)
        for (k in 0..half) {
            val g = maxOf(bandTaper(k * fs / n, lo, hi, fs / 2.0), floor)
            cr[k] = kotlin.math.ln(g)
            if (k in 1 until half) cr[n - k] = cr[k]
        }
        Fft.transform(cr, ci, inverse = true)
        // Repliement causal du cepstre.
        for (k in 1 until half) { cr[k] *= 2.0; ci[k] *= 2.0 }
        for (k in half + 1 until n) { cr[k] = 0.0; ci[k] = 0.0 }
        Fft.transform(cr, ci)
        val gr = DoubleArray(half + 1)
        val gi = DoubleArray(half + 1)
        for (k in 0..half) {
            val m = kotlin.math.exp(cr[k])
            gr[k] = m * cos(ci[k])
            gi[k] = m * kotlin.math.sin(ci[k])
        }
        return gr to gi
    }

    /** Gain 1 dans la bande, raccord en cosinus sur une demi-octave sous la bande et jusqu'à Nyquist au-dessus. */
    private fun bandTaper(f: Double, lo: Double, hi: Double, nyquist: Double): Double {
        if (f >= lo && f <= hi) return 1.0
        if (f < lo) {
            if (f <= 0.0) return 0.0
            val oct = log2(lo / f)
            if (oct >= 0.5) return 0.0
            return 0.5 * (1.0 + cos(PI * oct / 0.5))
        }
        val span = nyquist - hi
        if (span <= 0.0) return 0.0
        val x = (f - hi) / span
        if (x >= 1.0) return 0.0
        return 0.5 * (1.0 + cos(PI * x))
    }
}
