// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.flow

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln

/**
 * Data ↔ pixels mapping of the chart: logarithmic frequency (x), linear dB (y).
 * Plot area in pixels: [left, right] × [top, bottom] (top = max dB).
 */
class ChartScale(
    val left: Float, val top: Float, val right: Float, val bottom: Float,
    val dbMin: Double, val dbMax: Double,
    val fMin: Double = 20.0, val fMax: Double = 20000.0,
) {
    fun xOf(freqHz: Double): Float {
        val t = (ln(freqHz.coerceIn(fMin, fMax)) - ln(fMin)) / (ln(fMax) - ln(fMin))
        return (left + t * (right - left)).toFloat()
    }

    fun freqOf(x: Float): Double {
        val t = ((x - left) / (right - left)).toDouble().coerceIn(0.0, 1.0)
        return Math.exp(ln(fMin) + t * (ln(fMax) - ln(fMin)))
    }

    fun yOf(db: Double): Float {
        val t = (db.coerceIn(dbMin, dbMax) - dbMin) / (dbMax - dbMin)
        return (bottom - t * (bottom - top)).toFloat()
    }

    fun dbOf(y: Float): Double = dbMin + ((bottom - y) / (bottom - top)).toDouble() * (dbMax - dbMin)

    companion object {
        val FREQ_TICKS = doubleArrayOf(20.0, 50.0, 100.0, 200.0, 500.0, 1000.0, 2000.0, 5000.0, 10000.0, 20000.0)

        /** dB axis: −20..+15 by default, widened (multiples of 5) if the data goes beyond. */
        const val MIN_DB = -30.0
        const val MAX_DB = 20.0

        fun dbRange(values: List<DoubleArray>): Pair<Double, Double> {
            var lo = -20.0
            var hi = 15.0
            for (a in values) for (v in a) {
                if (v.isNaN() || v.isInfinite()) continue
                if (v < lo) lo = floor(v / 5.0) * 5.0
                if (v > hi) hi = ceil(v / 5.0) * 5.0
            }
            // Capped (sprint 6): the bass below a speaker's cutoff (−60 dB) squashed the useful area;
            // what goes beyond is clipped by the chart.
            return lo.coerceAtLeast(MIN_DB) to hi.coerceAtMost(MAX_DB)
        }

        fun freqLabel(f: Double): String = if (f >= 1000.0) "${(f / 1000.0).toInt()}k" else "${f.toInt()}"
    }
}
