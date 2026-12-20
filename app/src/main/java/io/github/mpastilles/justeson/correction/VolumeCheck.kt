// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.correction

import io.github.mpastilles.justeson.dsp.AndroidEqMapper
import io.github.mpastilles.justeson.dsp.DpEqSettings
import io.github.mpastilles.justeson.dsp.LevelConsistency
import io.github.mpastilles.justeson.measure.WeightedPoint

/**
 * Volume check of the verification measurement against the original measurement (warning only: no
 * effect on the computed deviations or on the correction).
 *
 * The verification is made with the correction ACTIVE: the level captured over 500 Hz–2 kHz is shifted by the correction
 * itself (negative input gain, gains of the filters in this band). The sweep is played louder
 * ([io.github.mpastilles.justeson.flow.MeasureSession.pointConfig]) but without effect on this level: the response
 * is deconvolved by the sweep actually played. So we compare:
 *
 *   deviation = median(raw levels of the verification points) − (reference + C)
 *
 * where reference = [Correction.referenceLevelDb] (median of the raw levels of the original measurement) and C the
 * mean in dB, on the grid between 500 Hz and 2 kHz (same mean as the normalization), of the response that
 * DynamicsProcessing actually produces with the correction at the applied intensity, input gain included
 * ([AndroidEqMapper.realizedDb] of [AndroidEqMapper.map] (profile, intensity)). Warning if |deviation| >
 * [LevelConsistency.MAX_DEVIATION_DB].
 */
object VolumeCheck {

    /** Offset C (dB) of the 500 Hz–2 kHz level due to the applied correction ([settings]), on the grid [freqsHz]. */
    fun correctionOffsetDb(mapper: AndroidEqMapper, settings: DpEqSettings, freqsHz: DoubleArray): Double {
        val realized = mapper.realizedDb(settings, freqsHz)
        val idx = freqsHz.indices.filter { freqsHz[it] in LevelConsistency.LEVEL_LO_HZ..LevelConsistency.LEVEL_HI_HZ }
        if (idx.isEmpty()) return 0.0
        return idx.sumOf { realized[it] } / idx.size
    }

    /**
     * Signed deviation (dB) of the verification [points] from the reference of [correction], offset [correctionOffsetDb]
     * removed; NaN if the reference or the levels of the points are unknown.
     */
    fun deviationDb(correction: Correction, points: List<WeightedPoint>, correctionOffsetDb: Double): Double {
        val ref = correction.referenceLevelDb ?: return Double.NaN
        if (!ref.isFinite()) return Double.NaN
        val measured = LevelConsistency.median(points.map { it.result.rawLevelDb })
        return if (measured.isNaN()) Double.NaN else measured - (ref + correctionOffsetDb)
    }
}
