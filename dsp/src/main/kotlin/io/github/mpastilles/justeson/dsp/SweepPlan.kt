// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import java.util.Locale
import kotlin.math.roundToInt

/**
 * Déroulé sonore de la mesure d'un point (US-04).
 *
 * Lecture : [wakeS] de silence (réveil du lien Bluetooth A2DP), [noiseS] de silence pendant lesquels
 * on mesure le bruit de fond, puis [sweepsPerPoint] sweeps séparés par [gapS] de silence (queue de la
 * pièce), puis [decayS] + [noiseAfterS] de silence (bruit de fond après les sweeps).
 * L'enregistrement commence avant la lecture et continue [maxLatencyS] après elle : la latence
 * Bluetooth (390 à 970 ms mesurés au sprint 1) n'a pas besoin d'être connue, elle est cherchée
 * jusqu'à [maxLatencyS].
 *
 * Durée par défaut : 18,5 s de lecture, 20,75 s d'enregistrement.
 */
data class SweepPlan(
    val sampleRate: Int = 48_000,
    val sweepDurationS: Double = 6.0,
    val sweepPeakDbfs: Double = -18.0,
    val sweepsPerPoint: Int = 2,
    val wakeS: Double = 1.0,
    val noiseS: Double = 2.0,
    /** Silence entre deux sweeps : ≥ 1,1 s (fenêtre d'analyse de 1 s après chaque sweep). */
    val gapS: Double = 1.5,
    /** Attente après le dernier sweep avant de remesurer le bruit (queue de la pièce). */
    val decayS: Double = 0.5,
    val noiseAfterS: Double = 1.5,
    /** Plus grande latence cherchée, et durée d'enregistrement après la fin de la lecture. */
    val maxLatencyS: Double = 2.0,
) {
    init {
        require(sweepsPerPoint in 1..8) { "1 à 8 sweeps par point" }
        require(sweepDurationS in 1.0..20.0)
        require(wakeS >= 0.0 && noiseS >= 0.5 && gapS >= 1.1 && decayS >= 0.2 && noiseAfterS >= 0.5)
        require(maxLatencyS in 0.5..5.0)
        require(sweepDurationS + gapS > maxLatencyS) { "les sweeps doivent être plus espacés que la latence cherchée" }
    }

    val sweep: ExpSweep get() = ExpSweep(sampleRate = sampleRate, durationS = sweepDurationS, peakDbfs = sweepPeakDbfs)

    val sweepLength: Int get() = (sweepDurationS * sampleRate).roundToInt()

    private fun s(seconds: Double) = (seconds * sampleRate).roundToInt()

    /** Écart entre les débuts de deux sweeps successifs, en échantillons. */
    val sweepSpacing: Int get() = sweepLength + s(gapS)

    /** Début du sweep [k] dans le signal joué, en échantillons. */
    fun sweepStart(k: Int): Int {
        require(k in 0 until sweepsPerPoint)
        return s(wakeS + noiseS) + k * sweepSpacing
    }

    val playbackLength: Int get() = sweepStart(sweepsPerPoint - 1) + sweepLength + s(decayS + noiseAfterS)

    /** Durée d'enregistrement à garder après la fin de la lecture. */
    val recordAfterPlayback: Int get() = s(maxLatencyS)

    /** Signal à jouer, en flottants de −1 à 1. */
    fun playback(): DoubleArray {
        val out = DoubleArray(playbackLength)
        val x = sweep.generate()
        for (k in 0 until sweepsPerPoint) x.copyInto(out, sweepStart(k))
        return out
    }

    /** Description texte pour le commentaire du WAV, relue par [fromComment]. */
    fun toComment(playStartIndex: Int): String = String.format(
        Locale.ROOT,
        "juste-son point v1; fs=%d; sweepS=%s; peakDbfs=%s; sweeps=%d; wakeS=%s; noiseS=%s; gapS=%s; " +
            "decayS=%s; noiseAfterS=%s; maxLatencyS=%s; playStart=%d",
        sampleRate, sweepDurationS, sweepPeakDbfs, sweepsPerPoint, wakeS, noiseS, gapS,
        decayS, noiseAfterS, maxLatencyS, playStartIndex,
    )

    companion object {
        /** Relit le plan et l'index de début de lecture écrits par [toComment], ou null. */
        fun fromComment(comment: String?): Pair<SweepPlan, Int>? {
            if (comment == null || !comment.startsWith("juste-son point v1")) return null
            val kv = comment.split(';').drop(1).mapNotNull { part ->
                val i = part.indexOf('=')
                if (i < 0) null else part.substring(0, i).trim() to part.substring(i + 1).trim()
            }.toMap()
            return runCatching {
                SweepPlan(
                    sampleRate = kv.getValue("fs").toInt(),
                    sweepDurationS = kv.getValue("sweepS").toDouble(),
                    sweepPeakDbfs = kv.getValue("peakDbfs").toDouble(),
                    sweepsPerPoint = kv.getValue("sweeps").toInt(),
                    wakeS = kv.getValue("wakeS").toDouble(),
                    noiseS = kv.getValue("noiseS").toDouble(),
                    gapS = kv.getValue("gapS").toDouble(),
                    decayS = kv.getValue("decayS").toDouble(),
                    noiseAfterS = kv.getValue("noiseAfterS").toDouble(),
                    maxLatencyS = kv.getValue("maxLatencyS").toDouble(),
                ) to kv.getValue("playStart").toInt()
            }.getOrNull()
        }
    }
}
