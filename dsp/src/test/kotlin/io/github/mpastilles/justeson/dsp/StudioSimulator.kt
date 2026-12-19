// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Une enceinte simulée : réponse (biquads), échos de la pièce, gain, retard acoustique, polarité. */
class SimSpeaker(
    val system: List<BiquadCoefficients>,
    val echoes: List<Pair<Double, Double>>,
    val gain: Double,
    /** Retard acoustique propre (s), en plus de la latence commune : distance / 343 m/s. */
    val delayS: Double,
    val inverted: Boolean = false,
) {
    fun trueDb(f: Double, fs: Int): Double {
        var re = 1.0
        var im = 0.0
        for ((d, g) in echoes) {
            val dd = (d * fs).roundToInt().toDouble() / fs
            re += g * cos(2 * PI * f * dd)
            im -= g * sin(2 * PI * f * dd)
        }
        return 20 * log10(gain) + system.sumOf { it.magnitudeDb(f, fs) } + 10 * log10(re * re + im * im)
    }
}

/**
 * Enregistrement simulé du fichier de balayage studio joué par un PC : le téléphone commence à écouter
 * [listenBeforeS] s avant la lecture (délai inconnu de l'analyse), la carte son du PC a une horloge décalée de
 * [driftPpm] (le fichier est rejoué en temps continu, calcul exact des balayages), chaque enceinte a sa réponse, sa
 * réverbération simple (échos), son gain et sa distance ; bruit blanc + grondement grave.
 * [swapped] : le canal gauche du fichier sort sur l'enceinte de droite et inversement.
 */
class StudioScenario(
    val plan: StudioPlan = StudioPlan(),
    val listenBeforeS: Double = 3.217,
    val driftPpm: Double = 0.0,
    val left: SimSpeaker = defaultLeft(plan.sampleRate),
    val right: SimSpeaker = defaultRight(plan.sampleRate),
    val swapped: Boolean = false,
    val whiteNoiseRms: Double = 3e-5,
    val rumbleRms: Double = 3e-4,
    val seed: Int = 11,
    /** Arrêt de la lecture (s de fichier) : simule une lecture interrompue. */
    val stopAtS: Double = Double.MAX_VALUE,
    /** Durée d'écoute après la fin du fichier (s). */
    val afterS: Double = 1.5,
) {
    val fs = plan.sampleRate

    private class Seg(val start: Double, val sweep: ExpSweep, val reversed: Boolean, val channels: Int /* bits : 1 = G, 2 = D */)

    private val segs: List<Seg> = buildList {
        val f = fs.toDouble()
        add(Seg(plan.markerStart / f, plan.markerSweep, true, 3))
        add(Seg(plan.endMarkerStart / f, plan.markerSweep, true, 3))
        for (k in 0..1) {
            add(Seg(plan.sweepStart(0, k) / f, plan.sweep, false, 1))
            add(Seg(plan.sweepStart(1, k) / f, plan.sweep, false, 2))
        }
    }

    /** Valeur exacte du canal [ch] du fichier à l'instant [u] (s, horloge du PC). */
    fun fileValue(ch: Int, u: Double): Double {
        if (u > stopAtS) return 0.0
        for (s in segs) {
            if (s.channels and (1 shl ch) == 0) continue
            val sw = s.sweep
            val len = (sw.durationS * fs).roundToInt()
            val dur = (len - 1).toDouble() / fs
            var t = u - s.start
            if (t < 0 || t > dur) continue
            if (s.reversed) t = dur - t
            val rate = ln(sw.endHz / sw.startHz)
            val k = 2.0 * PI * sw.startHz * sw.durationS / rate
            val amp = 10.0.pow(sw.peakDbfs / 20.0)
            val pos = minOf(t, dur - t)
            val fade = if (pos >= sw.fadeS) 1.0 else 0.5 * (1 - cos(PI * pos / sw.fadeS))
            return amp * fade * sin(k * (exp(t / sw.durationS * rate) - 1.0))
        }
        return 0.0
    }

    fun record(): DoubleArray {
        val a = 1.0 + driftPpm * 1e-6
        val total = ((listenBeforeS + plan.durationS * a + afterS) * fs).roundToInt()
        val out = DoubleArray(total)
        for ((spk, speaker) in listOf(0 to left, 1 to right)) {
            val ch = if (swapped) 1 - spk else spk
            var y = DoubleArray(total) { i ->
                val u = (i.toDouble() / fs - listenBeforeS - speaker.delayS) / a
                if (u < 0) 0.0 else fileValue(ch, u)
            }
            for (c in speaker.system) y = Biquad(c).process(y)
            val dry = y.copyOf()
            for ((d, g) in speaker.echoes) {
                val n = (d * fs).roundToInt()
                for (i in n until y.size) y[i] += g * dry[i - n]
            }
            val sign = if (speaker.inverted) -1.0 else 1.0
            for (i in out.indices) out[i] += sign * speaker.gain * y[i]
        }
        val rnd = Random(seed)
        val rumble = DoubleArray(total) { PointScenario.gaussian(rnd) }
        val lp = Biquad(BandLimiter.lowPass(80.0, 0.7, fs)).process(rumble)
        val lpRms = sqrt(lp.sumOf { it * it } / lp.size)
        for (i in out.indices) out[i] += whiteNoiseRms * PointScenario.gaussian(rnd) + rumbleRms * lp[i] / lpRms
        return out
    }

    /** Recherche du repère comme pendant l'écoute : fenêtres glissantes au pas de 0,5 s. */
    fun detectLikeTheApp(rec: DoubleArray, detector: StudioMarkerDetector = StudioMarkerDetector(plan)): MarkerHit? {
        var end = detector.hop
        while (end <= rec.size) {
            val from = maxOf(0, end - detector.windowLength)
            // Le flux ne contient encore que [0, end[ : on travaille sur une copie tronquée.
            detector.scan(rec.copyOfRange(0, end), from)?.let { return it }
            end += detector.hop
        }
        return null
    }

    companion object {
        /** Moniteur de studio dans une pièce : coupure basse, mode, creux, aigu un peu atténué. */
        fun defaultLeft(fs: Int) = SimSpeaker(
            system = listOf(
                BandLimiter.highPass(48.0, 0.8, fs),
                EqFilter(FilterType.PEAKING, 52.0, 6.0, 5.0).coefficients(fs),
                EqFilter(FilterType.PEAKING, 130.0, -7.0, 4.0).coefficients(fs),
                EqFilter(FilterType.PEAKING, 900.0, 2.0, 1.4).coefficients(fs),
                EqFilter(FilterType.HIGH_SHELF, 6_000.0, -2.0, 0.7).coefficients(fs),
                BandLimiter.lowPass(19_000.0, 0.7, fs),
            ),
            echoes = listOf(0.0019 to 0.35, 0.0073 to -0.2),
            gain = 0.4,
            delayS = 0.0050,
        )

        /** Enceinte de droite : autre position dans la pièce (modes différents), 1 dB plus faible, plus loin. */
        fun defaultRight(fs: Int) = SimSpeaker(
            system = listOf(
                BandLimiter.highPass(48.0, 0.8, fs),
                EqFilter(FilterType.PEAKING, 70.0, 4.0, 4.0).coefficients(fs),
                EqFilter(FilterType.PEAKING, 210.0, -6.0, 3.0).coefficients(fs),
                EqFilter(FilterType.PEAKING, 900.0, 2.0, 1.4).coefficients(fs),
                EqFilter(FilterType.HIGH_SHELF, 6_000.0, -2.0, 0.7).coefficients(fs),
                BandLimiter.lowPass(19_000.0, 0.7, fs),
            ),
            echoes = listOf(0.0026 to 0.3, 0.0091 to -0.15),
            gain = 0.4 * 10.0.pow(-1.0 / 20),
            delayS = 0.0050 + 0.00035,
        )
    }
}
