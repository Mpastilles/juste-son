// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.max
import kotlin.math.min

/**
 * Bande de correction permise par une calibration du micro qui ne couvre qu'une partie de 20 Hz–20 kHz.
 *
 * Hors de la plage du fichier, la calibration ne fait que prolonger la valeur du bord : elle ne sait rien du
 * micro. La bande élargie ([EqDesignConfig] par défaut, 20 Hz–20 kHz) est donc limitée à la plage couverte,
 * sans jamais être plus étroite que la bande du micro non calibré
 * ([EqDesignConfig.uncalibratedInternalMic], 40 Hz–5 kHz) : une calibration partielle n'ôte rien.
 * Exemple : fichier 100 Hz–5 kHz → 40 Hz–5 kHz ; fichier 10 Hz–20 kHz → 20 Hz–20 kHz ; 30 Hz–12 kHz → idem.
 */
object MicCalibrationBand {
    /** (bas, haut) de la bande de correction pour une calibration couvrant [coverageLowHz]–[coverageHighHz]. */
    fun limits(coverageLowHz: Double, coverageHighHz: Double): Pair<Double, Double> {
        val wide = EqDesignConfig()
        val narrow = EqDesignConfig.uncalibratedInternalMic()
        val lo = if (coverageLowHz.isFinite()) coverageLowHz else wide.correctionLowHz
        val hi = if (coverageHighHz.isFinite()) coverageHighHz else wide.correctionHighHz
        return max(wide.correctionLowHz, min(lo, narrow.correctionLowHz)) to
            min(wide.correctionHighHz, max(hi, narrow.correctionHighHz))
    }

    /** Règles de l'EQ élargies, limitées à la couverture de la calibration. */
    fun config(coverageLowHz: Double, coverageHighHz: Double): EqDesignConfig {
        val (lo, hi) = limits(coverageLowHz, coverageHighHz)
        return EqDesignConfig().copy(correctionLowHz = lo, correctionHighHz = hi)
    }
}
