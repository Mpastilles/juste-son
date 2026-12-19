// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min

/**
 * Filtre inverse d'un sweep, calculé une fois pour une taille de FFT donnée, puis appliqué à
 * plusieurs extraits d'enregistrement (un par sweep). Même méthode que
 * [Deconvolution.rawImpulseResponse] (décision D11) : division spectrale régularisée
 * H = Y·X* / (|X|² + ε), puis limitation de bande à phase minimale.
 *
 * La déconvolution circulaire est exacte si l'extrait contient le sweep et toute sa réponse et
 * tient dans [fftSize] : la taille n'a pas besoin de couvrir extrait + sweep. Les harmoniques
 * (temps négatifs) se replient en fin de tampon.
 */
class SweepInverse(
    val sweep: ExpSweep,
    val fftSize: Int,
    sweepSamples: DoubleArray = sweep.generate(),
    regularization: Double = 1e-4,
) {
    private val hr: DoubleArray
    private val hi: DoubleArray

    init {
        require(fftSize > 0 && fftSize and (fftSize - 1) == 0) { "taille de FFT : puissance de 2" }
        require(sweepSamples.size <= fftSize)
        val n = fftSize
        val half = n / 2
        val xr = sweepSamples.copyOf(n)
        val xi = DoubleArray(n)
        Fft.transform(xr, xi)
        val fs = sweep.sampleRate.toDouble()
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
        val (gr, gi) = Deconvolution.minimumPhaseBandLimit(n, fs, sweep.startHz, sweep.endHz)
        hr = DoubleArray(half + 1)
        hi = DoubleArray(half + 1)
        for (k in 0..half) {
            val d = xr[k] * xr[k] + xi[k] * xi[k] + eps
            // conj(X) / (|X|² + ε), multiplié par le gabarit de bande.
            val ir = xr[k] / d
            val ii = -xi[k] / d
            hr[k] = ir * gr[k] - ii * gi[k]
            hi[k] = ir * gi[k] + ii * gr[k]
        }
    }

    /** |H|² du filtre inverse (gabarit de bande compris) à la fréquence [f], interpolé entre les raies. */
    fun gainSquaredAt(f: Double): Double {
        val pos = (f * fftSize / sweep.sampleRate).coerceIn(0.0, (fftSize / 2).toDouble())
        val k = pos.toInt().coerceAtMost(fftSize / 2 - 1)
        val t = pos - k
        val a = hr[k] * hr[k] + hi[k] * hi[k]
        val b = hr[k + 1] * hr[k + 1] + hi[k + 1] * hi[k + 1]
        return a * (1 - t) + b * t
    }

    /**
     * Réponse impulsionnelle brute (longueur [fftSize]) de l'extrait [recording][start, start+length[ ;
     * les échantillons hors de l'enregistrement valent 0. Les deux bords de l'extrait reçoivent un
     * fondu de [taperS] pour éviter les clics de découpe.
     */
    fun deconvolve(recording: DoubleArray, start: Int, length: Int, taperS: Double = 0.01): DoubleArray {
        require(length in 1..fftSize)
        val n = fftSize
        val half = n / 2
        val yr = DoubleArray(n)
        val yi = DoubleArray(n)
        val from = maxOf(start, 0)
        val to = min(start + length, recording.size)
        for (i in from until to) yr[i - start] = recording[i]
        val taper = (taperS * sweep.sampleRate).toInt().coerceIn(1, length / 4)
        for (i in 0 until taper) {
            val w = 0.5 * (1.0 - cos(PI * i / taper))
            yr[i] *= w
            yr[length - 1 - i] *= w
        }
        Fft.transform(yr, yi)
        for (k in 0..half) {
            val r = yr[k] * hr[k] - yi[k] * hi[k]
            val m = yr[k] * hi[k] + yi[k] * hr[k]
            yr[k] = r
            yi[k] = m
            if (k in 1 until half) {
                yr[n - k] = r
                yi[n - k] = -m
            }
        }
        Fft.transform(yr, yi, inverse = true)
        return yr
    }

    /**
     * Deux extraits de même longueur déconvolués en une seule paire de FFT : le filtre est réel,
     * donc filtrer a + i·b donne filtre(a) + i·filtre(b). Mêmes conventions que [deconvolve].
     */
    fun deconvolvePair(recording: DoubleArray, startA: Int, startB: Int, length: Int, taperS: Double = 0.01): Pair<DoubleArray, DoubleArray> {
        require(length in 1..fftSize)
        val n = fftSize
        val half = n / 2
        val yr = DoubleArray(n)
        val yi = DoubleArray(n)
        for (i in maxOf(startA, 0) until min(startA + length, recording.size)) yr[i - startA] = recording[i]
        for (i in maxOf(startB, 0) until min(startB + length, recording.size)) yi[i - startB] = recording[i]
        val taper = (taperS * sweep.sampleRate).toInt().coerceIn(1, length / 4)
        for (i in 0 until taper) {
            val w = 0.5 * (1.0 - cos(PI * i / taper))
            yr[i] *= w; yr[length - 1 - i] *= w
            yi[i] *= w; yi[length - 1 - i] *= w
        }
        Fft.transform(yr, yi)
        // Filtre de réponse réelle : H(n−k) = conj(H(k)).
        for (k in 0 until n) {
            val m = if (k <= half) k else n - k
            val gr = hr[m]
            val gi = if (k <= half) hi[m] else -hi[m]
            val r = yr[k] * gr - yi[k] * gi
            val q = yr[k] * gi + yi[k] * gr
            yr[k] = r
            yi[k] = q
        }
        Fft.transform(yr, yi, inverse = true)
        return yr to yi
    }

    companion object {
        private val cache = LinkedHashMap<String, SweepInverse>()

        /**
         * Filtre inverse gardé en mémoire (2 entrées au plus, 4 Mo chacune pour 2¹⁹) : tous les points
         * d'une mesure utilisent le même sweep, le calcul (4 grandes FFT) n'est fait qu'une fois.
         */
        fun cached(sweep: ExpSweep, fftSize: Int): SweepInverse {
            val key = "${sweep.sampleRate}/${sweep.durationS}/${sweep.startHz}/${sweep.endHz}/${sweep.fadeS}/${sweep.peakDbfs}/$fftSize"
            synchronized(cache) { cache[key]?.let { return it } }
            val inv = SweepInverse(sweep, fftSize)
            synchronized(cache) {
                cache[key] = inv
                while (cache.size > 2) cache.remove(cache.keys.first())
            }
            return inv
        }
    }
}

/** Filtre passe-bande de Butterworth d'ordre 4 + 4 (deux biquads passe-haut, deux passe-bas). */
class BandLimiter(loHz: Double, hiHz: Double, sampleRate: Int) {
    private val stages: List<BiquadCoefficients>

    init {
        require(loHz > 0 && hiHz > loHz && hiHz < sampleRate / 2.0)
        // Facteurs de qualité des deux cellules d'un Butterworth d'ordre 4.
        val qs = doubleArrayOf(0.5412, 1.3066)
        stages = qs.map { highPass(loHz, it, sampleRate) } + qs.map { lowPass(hiHz, it, sampleRate) }
    }

    fun process(x: DoubleArray): DoubleArray {
        var y = x
        for (c in stages) y = Biquad(c).process(y)
        return y
    }

    fun magnitudeDb(f: Double, sampleRate: Int): Double = stages.sumOf { it.magnitudeDb(f, sampleRate) }

    companion object {
        /** Passe-haut du second ordre (RBJ). */
        fun highPass(f0: Double, q: Double, sampleRate: Int): BiquadCoefficients {
            val w0 = 2.0 * PI * f0 / sampleRate
            val cw = cos(w0)
            val alpha = kotlin.math.sin(w0) / (2.0 * q)
            return BiquadCoefficients.normalize(
                b0 = (1 + cw) / 2, b1 = -(1 + cw), b2 = (1 + cw) / 2,
                a0 = 1 + alpha, a1 = -2 * cw, a2 = 1 - alpha,
            )
        }

        /** Passe-bas du second ordre (RBJ). */
        fun lowPass(f0: Double, q: Double, sampleRate: Int): BiquadCoefficients {
            val w0 = 2.0 * PI * f0 / sampleRate
            val cw = cos(w0)
            val alpha = kotlin.math.sin(w0) / (2.0 * q)
            return BiquadCoefficients.normalize(
                b0 = (1 - cw) / 2, b1 = 1 - cw, b2 = (1 - cw) / 2,
                a0 = 1 + alpha, a1 = -2 * cw, a2 = 1 - alpha,
            )
        }
    }
}
