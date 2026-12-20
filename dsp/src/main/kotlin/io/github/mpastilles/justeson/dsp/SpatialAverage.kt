// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.sqrt

/** Result of the spatial average: average response and standard deviation between points (dB). */
class SpatialAverageResult(val mean: FrequencyResponse, val stdDevDb: DoubleArray)

object SpatialAverage {
    /**
     * Energy average (average of powers, not of dB) of the measurements of several
     * points, weighted by [weights]. The standard deviation is computed on the dB values.
     */
    fun average(points: List<FrequencyResponse>, weights: List<Double> = List(points.size) { 1.0 }): SpatialAverageResult {
        require(points.isNotEmpty()) { "au moins un point de mesure" }
        require(weights.size == points.size && weights.all { it > 0.0 }) { "un poids positif par point" }
        val freqs = points.first().freqs
        for (p in points) require(p.freqs.contentEquals(freqs)) { "toutes les mesures doivent partager la même grille" }
        val wSum = weights.sum()
        val mean = DoubleArray(freqs.size)
        val std = DoubleArray(freqs.size)
        for (i in freqs.indices) {
            var p = 0.0
            var m = 0.0
            for (k in points.indices) {
                p += weights[k] * FrequencyResponse.dbToPower(points[k].db[i])
                m += weights[k] * points[k].db[i]
            }
            m /= wSum
            var v = 0.0
            for (k in points.indices) {
                val d = points[k].db[i] - m
                v += weights[k] * d * d
            }
            mean[i] = FrequencyResponse.powerToDb(p / wSum)
            std[i] = sqrt(v / wSum)
        }
        return SpatialAverageResult(FrequencyResponse(freqs, mean), std)
    }
}
