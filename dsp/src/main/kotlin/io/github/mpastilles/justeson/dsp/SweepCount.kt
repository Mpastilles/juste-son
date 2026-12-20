// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

/**
 * Number of sweeps of the next point of a measurement (D47).
 *
 * [NORMAL] 3 sweeps: compared with 2, the average gains 1.8 dB of SNR ([PointAnalyzer.averagingGainDb]) and, above
 * all, a single sweep disturbed by a transient noise can be set aside ([PointAnalyzer.keptSweeps]) instead of refusing
 * the point. [NOISY] 4 sweeps (+3 dB compared with 2) when the previous point of the session showed a one-sweep SNR
 * ([PointAnalysis.sweepSnrDb]) less than [MARGIN_DB] above what 3 sweeps need: the background noise is close to
 * making the point fail. The level of the sweep is never raised for this: at −12 dBFS the Bose speaker already
 * compresses (sprint 1), and a louder sweep would trade a refused point for a wrong one.
 *
 * [MARGIN_DB] 3 dB: on the real measurements of one session (19/12, same room, same level), the one-sweep SNR of
 * successive points varies from 19.7 to 29.4 dB; a point a few dB above the threshold can fail at the next one.
 */
object SweepCount {
    const val NORMAL = 3
    const val NOISY = 4
    const val MARGIN_DB = 3.0

    /** One-sweep SNR needed with [sweeps] sweeps averaged: [minSnrDb] − 10·log10(N/2). */
    fun requiredSweepSnrDb(sweeps: Int, minSnrDb: Double = 20.0): Double = minSnrDb - PointAnalyzer.averagingGainDb(sweeps)

    /** Sweeps of the next point, from the one-sweep SNR of the last analysed point (null or NaN: none yet). */
    fun next(lastSweepSnrDb: Double?, minSnrDb: Double = 20.0): Int = when {
        lastSweepSnrDb == null || lastSweepSnrDb.isNaN() -> NORMAL
        lastSweepSnrDb < requiredSweepSnrDb(NORMAL, minSnrDb) + MARGIN_DB -> NOISY
        else -> NORMAL
    }
}
