// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.flow

import io.github.mpastilles.justeson.measure.FilterInfo
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.RoomAnalyzer
import io.github.mpastilles.justeson.measure.RoomResult
import io.github.mpastilles.justeson.measure.TargetKind
import io.github.mpastilles.justeson.measure.WeightedPoint
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin

/** Données de démonstration (build debug) : courbes plausibles, sans aucune mesure. */
object DemoData {
    private fun grid(): DoubleArray = DoubleArray(97) { 20.0 * 1000.0.pow(it / 96.0) }

    private fun bump(f: Double, fc: Double, db: Double, widthOct: Double): Double {
        val o = ln(f / fc) / ln(2.0)
        return db * exp(-(o * o) / (2 * widthOct * widthOct))
    }

    private fun target(kind: TargetKind, f: Double): Double = when (kind) {
        TargetKind.FLAT, TargetKind.HARMAN_IN_EAR_2019, TargetKind.HARMAN_OVER_EAR_2018, TargetKind.DIFFUSE_FIELD -> 0.0
        TargetKind.ROOM -> -1.5 * ln(f / 1000.0) / ln(2.0) * 0.6 + 0.0
        TargetKind.CAR -> bump(f, 60.0, 5.0, 1.5) - 1.0 * ln(f / 1000.0).coerceAtLeast(0.0)
    }.coerceIn(-12.0, 8.0)

    /** Réponse « mesurée » fictive : bosse grave, creux médium, aigu qui descend. */
    private fun measured(f: Double): Double {
        val rolloff = if (f < 70.0) -12.0 * ln(70.0 / f) / ln(2.0) / 1.0 else 0.0
        return bump(f, 110.0, 6.0, 0.6) + bump(f, 400.0, -4.0, 0.5) + bump(f, 3000.0, 3.0, 0.5) +
            (if (f > 5000.0) -3.0 * ln(f / 5000.0) / ln(2.0) else 0.0) + rolloff +
            1.2 * sin(ln(f) * 5.0)
    }

    fun roomResult(kind: TargetKind): RoomResult {
        val f = grid()
        val lo = 40.0
        val hi = 5000.0
        val avg = DoubleArray(f.size) { measured(f[it]) }
        val std = DoubleArray(f.size) { 1.0 + 3.0 * exp(-ln(f[it] / 60.0).let { x -> x * x } / 2.0) + 0.5 * abs(sin(f[it] / 300.0)) }
        val tgt = DoubleArray(f.size) { target(kind, f[it]) }
        // Cible alignée sur la moyenne autour de 1 kHz
        val offset = avg.indices.filter { f[it] in 500.0..2000.0 }.map { avg[it] - tgt[it] }.average()
        for (i in tgt.indices) tgt[i] += offset
        val corr = DoubleArray(f.size) { i ->
            if (f[i] in lo..hi) (tgt[i] - avg[i]).coerceIn(-8.0, 5.0) else 0.0
        }
        val pre = -(corr.max().coerceAtLeast(0.0)) - 0.5
        // Correction affichée sans le préampli (gain global, donné à part) : le résultat suit la cible.
        val shown = corr.copyOf()
        val pred = DoubleArray(f.size) { avg[it] + shown[it] }
        val filters = listOf(
            FilterInfo("PK", 110.0, -5.0, 1.4), FilterInfo("PK", 400.0, 3.5, 1.8),
            FilterInfo("PK", 3000.0, -2.5, 2.0), FilterInfo("LSC", 80.0, 2.0, 0.7),
        )
        fun rms(a: DoubleArray, shift: Double = 0.0) = kotlin.math.sqrt(f.indices.filter { f[it] in lo..hi }.map { (a[it] - shift - tgt[it]).pow(2) }.average())
        return RoomResult(
            freqsHz = f, averageDb = avg, stdDevDb = std, targetDb = tgt, correctionDb = shown, predictedDb = pred,
            preampDb = pre, filters = filters, correctionLowHz = lo, correctionHighHz = hi,
            speakerLowCutoffHz = 62.0, rmsErrorBeforeDb = rms(avg), rmsErrorAfterDb = rms(pred),
            equalizerApoText = apo(pre, filters),
        )
    }

    private fun apo(pre: Double, filters: List<FilterInfo>): String = buildString {
        append(String.format(Locale.US, "Preamp: %.1f dB\n", pre))
        filters.forEachIndexed { i, fl ->
            append(String.format(Locale.US, "Filter %d: ON %s Fc %.0f Hz Gain %.1f dB Q %.2f\n", i + 1, fl.type, fl.freqHz, fl.gainDb, fl.q))
        }
    }

    /** Analyseur de démonstration : ignore les points. */
    class DemoAnalyzer : RoomAnalyzer {
        override fun analyse(points: List<WeightedPoint>, target: TargetKind, mode: MeasureMode): RoomResult = roomResult(target)
    }
}
