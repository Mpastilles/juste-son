// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Dérive d'horloge entre la lecture (horloge de l'enceinte Bluetooth) et la capture (horloge du
 * téléphone), risque R4.
 *
 * Méthode : les sweeps d'un point sont joués à un écart connu (en échantillons de lecture). Dans
 * l'enregistrement, l'écart entre les réponses impulsionnelles des sweeps vaut cet écart × (1 + ε).
 * Le retard entre deux réponses est mesuré à une fraction d'échantillon près par la pente de la
 * phase de leur interspectre (les deux réponses ont la même forme, seule leur position diffère).
 * Avec 7,5 s d'écart, 0,05 échantillon de précision donne 0,15 ppm.
 *
 * Effet d'une dérive ε sur un sweep exponentiel : l'enregistrement est le sweep étiré d'un facteur
 * 1 + ε. Chaque fréquence arrive alors en avance ou en retard d'environ ε × (instant où le sweep la
 * joue) : la réponse impulsionnelle s'étale en un petit « chirp » (1,2 ms de 20 Hz à 20 kHz pour
 * 200 ppm sur 6 s). Le module n'est presque pas touché, mais le pic se décale de l'aigu, que la
 * fenêtre d'extraction (fondu de 5 ms avant le pic) atténue. Compensation : déconvoluer par le sweep
 * étiré du même facteur, ce qui revient à rééchantillonner l'enregistrement, sans en avoir le coût.
 */
object ClockDrift {

    /**
     * Retard de [b] par rapport à [a] (en échantillons, fraction comprise), mesuré sur des extraits
     * de [length] échantillons commençant [pre] échantillons avant leurs pics [peakA] et [peakB].
     * Résultat : (peakB − peakA) + correction fractionnaire.
     */
    fun delaySamples(
        a: DoubleArray, peakA: Int,
        b: DoubleArray, peakB: Int,
        sampleRate: Int,
        length: Int = 2048,
        pre: Int = 256,
        loHz: Double = 200.0,
        hiHz: Double = 8_000.0,
    ): Double {
        val n = length
        require(n and (n - 1) == 0)
        val ar = DoubleArray(n); val ai = DoubleArray(n)
        val br = DoubleArray(n); val bi = DoubleArray(n)
        for (i in 0 until n) {
            // Fenêtre de Hann identique pour les deux extraits.
            val w = 0.5 * (1.0 - cos(2.0 * PI * (i + 0.5) / n))
            ar[i] = w * at(a, peakA - pre + i)
            br[i] = w * at(b, peakB - pre + i)
        }
        Fft.transform(ar, ai)
        Fft.transform(br, bi)
        // Pas entier éventuel (deux pics voisins de même hauteur) : on le cherche d'abord
        // sur l'intercorrélation, puis on affine par la phase.
        val integer = integerLag(ar, ai, br, bi)
        var num = 0.0
        var den = 0.0
        for (k in 1 until n / 2) {
            val f = k.toDouble() * sampleRate / n
            if (f < loHz || f > hiHz) continue
            // C = A · conj(B) ; si b(t) = a(t − τ), arg C = ω τ.
            val cr = ar[k] * br[k] + ai[k] * bi[k]
            val ci = ai[k] * br[k] - ar[k] * bi[k]
            val omega = 2.0 * PI * k / n
            // Retire la part entière avant de lire la phase (pas de repliement).
            val rot = omega * integer
            val rr = cr * cos(rot) + ci * kotlin.math.sin(rot)
            val ri = ci * cos(rot) - cr * kotlin.math.sin(rot)
            val phi = atan2(ri, rr)
            val w = sqrt(cr * cr + ci * ci)
            num += w * phi * omega
            den += w * omega * omega
        }
        val frac = if (den > 0.0) num / den else 0.0
        return (peakB - peakA) + integer + frac
    }

    /** Dérive en ppm, par moindres carrés sur les retards mesurés [delays] pour les écarts nominaux [spacings]. */
    fun driftPpm(spacings: DoubleArray, delays: DoubleArray): Double {
        require(spacings.size == delays.size && spacings.isNotEmpty())
        var num = 0.0
        var den = 0.0
        for (i in spacings.indices) {
            num += (delays[i] - spacings[i]) * spacings[i]
            den += spacings[i] * spacings[i]
        }
        return num / den * 1e6
    }

    /** Sweep tel qu'il est capté quand l'enregistrement est étiré d'un facteur 1 + ppm·10⁻⁶. */
    fun stretched(sweep: ExpSweep, ppm: Double): ExpSweep {
        val a = 1.0 + ppm * 1e-6
        return ExpSweep(
            sampleRate = sweep.sampleRate,
            durationS = sweep.durationS * a,
            startHz = sweep.startHz / a,
            endHz = sweep.endHz / a,
            fadeS = sweep.fadeS * a,
            peakDbfs = sweep.peakDbfs,
        )
    }

    private fun at(x: DoubleArray, i: Int) = if (i in x.indices) x[i] else 0.0

    /** Décalage entier (−8..8) qui maximise l'intercorrélation (calculée par la FFT inverse). */
    private fun integerLag(ar: DoubleArray, ai: DoubleArray, br: DoubleArray, bi: DoubleArray): Int {
        val n = ar.size
        val cr = DoubleArray(n)
        val ci = DoubleArray(n)
        for (k in 0 until n) {
            // conj(A) · B : pic de l'intercorrélation au retard de b sur a.
            cr[k] = ar[k] * br[k] + ai[k] * bi[k]
            ci[k] = ar[k] * bi[k] - ai[k] * br[k]
        }
        Fft.transform(cr, ci, inverse = true)
        var best = 0
        var bestV = Double.NEGATIVE_INFINITY
        for (lag in -8..8) {
            val v = cr[Math.floorMod(lag, n)]
            if (v > bestV) { bestV = v; best = lag }
        }
        return best
    }
}
