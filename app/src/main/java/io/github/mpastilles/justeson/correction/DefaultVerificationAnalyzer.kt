// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.correction

import io.github.mpastilles.justeson.dsp.AndroidEqMapper
import io.github.mpastilles.justeson.dsp.DynamicsProcessingMapper
import io.github.mpastilles.justeson.dsp.FrequencyResponse
import io.github.mpastilles.justeson.dsp.LevelConsistency
import io.github.mpastilles.justeson.dsp.Smoothing
import io.github.mpastilles.justeson.dsp.SpatialAverage
import io.github.mpastilles.justeson.measure.PointIssue
import io.github.mpastilles.justeson.measure.WeightedPoint
import java.util.Locale
import kotlin.math.sqrt

/**
 * Analysis of the verification measurement (US-11), made with the correction active.
 *
 * - Average of the points exactly as in the multi-point analysis ([io.github.mpastilles.justeson.dsp.RoomAnalysis]):
 *   each point normalized 500 Hz–2 kHz, weighted energy average, 1/6-octave smoothing, normalization.
 * - The three deviations (before, expected, after) are computed the same way, on the same curves
 *   smoothed 1/6 octave, in the corrected band: rms of (curve − target) after removing the mean
 *   deviation (a simple level offset is not a correction error). The "before" deviation is
 *   therefore recomputed here and may differ a little from [Correction.rmsErrorBeforeDb] (computed by the
 *   EQ calculation on curves smoothed differently).
 * - Expected = original measurement + response that DynamicsProcessing actually produces (mapper model).
 */
class DefaultVerificationAnalyzer(
    private val mapper: AndroidEqMapper = DynamicsProcessingMapper(),
) : VerificationAnalyzer {

    override fun verify(correction: Correction, points: List<WeightedPoint>): VerificationResult {
        val usable = points.filter { PointIssue.NO_SIGNAL !in it.result.issues && it.weight > 0.0 }
        if (usable.isEmpty()) throw io.github.mpastilles.justeson.AppError(io.github.mpastilles.justeson.AppError.Reason.NO_USABLE_POINT)
        val freqs = correction.freqsHz
        val normalized = usable.map { FrequencyResponse(it.result.freqsHz, it.result.levelDb).normalized() }
        val mean = SpatialAverage.average(normalized, usable.map { it.weight }).mean
        val corrected = Smoothing.forDisplay(mean).normalized().let {
            if (it.freqs.contentEquals(freqs)) it.db else it.resample(freqs).db
        }

        val settings = mapper.map(correction.profile, correction.intensity)
        val realized = mapper.realizedDb(settings, freqs)
        val predicted = FrequencyResponse(freqs, DoubleArray(freqs.size) { correction.measuredDb[it] + realized[it] }).normalized()

        val lo = correction.correctionLowHz
        val hi = correction.correctionHighHz
        val gaps = correction.gapsHz.orEmpty()
        val before = rmsToTarget(freqs, correction.measuredDb, correction.targetDb, lo, hi, gaps)
        val expected = rmsToTarget(freqs, predicted.db, correction.targetDb, lo, hi, gaps)
        val after = rmsToTarget(freqs, corrected, correction.targetDb, lo, hi, gaps)
        val improved = after < before
        // Volume check against the original measurement, applied correction removed (warning only).
        val offset = VolumeCheck.correctionOffsetDb(mapper, settings, freqs)
        val volume = VolumeCheck.deviationDb(correction, usable, offset)
        runCatching {
            android.util.Log.i(
                "JusteSon/Measure",
                String.format(
                    Locale.ROOT, "vérification : niveauRéf=%.1f dB décalageCorrection=%.1f dB écartVolume=%.1f dB%s",
                    correction.referenceLevelDb ?: Double.NaN, offset, volume,
                    if (LevelConsistency.warns(volume)) " AVERTISSEMENT" else "",
                ),
            )
        }

        return VerificationResult(
            freqsHz = freqs,
            correctedDb = corrected,
            originalDb = correction.measuredDb,
            targetDb = correction.targetDb,
            rmsErrorBeforeDb = before,
            rmsErrorPredictedDb = expected,
            rmsErrorAfterDb = after,
            improved = improved,
            message = message(before, expected, after, improved, lo, hi),
            volumeDeviationDb = volume,
            volumeWarning = LevelConsistency.warns(volume),
        )
    }

    private fun message(before: Double, expected: Double, after: Double, improved: Boolean, lo: Double, hi: Double): String {
        val band = "de ${hz(lo)} à ${hz(hi)}"
        return when {
            !improved -> "La mesure corrigée n’est pas plus proche de la cible : écart ${db(before)} avant, " +
                "${db(after)} après ($band). Vérifiez que la correction est active, que l’enceinte, sa " +
                "position et le volume n’ont pas changé, puis refaites la mesure aux mêmes emplacements."
            after - expected > 1.0 -> "La correction rapproche le son de la cible : écart ${db(before)} avant, " +
                "${db(after)} après ($band), mais moins que prévu (${db(expected)}). La pièce, la position " +
                "de l’enceinte ou les emplacements de mesure ont peut-être changé depuis la première mesure."
            else -> "La correction fonctionne : l’écart à la cible passe de ${db(before)} à ${db(after)} " +
                "($band ; attendu : ${db(expected)})."
        }
    }

    private fun db(v: Double) = String.format(Locale.FRANCE, "%.1f dB", v)
    private fun hz(v: Double) = if (v >= 1000.0) String.format(Locale.FRANCE, "%.0f kHz", v / 1000.0)
    else String.format(Locale.FRANCE, "%.0f Hz", v)

    companion object {
        /** Rms deviation (dB) between [curve] and [target] over [lo]..[hi], after removing the mean deviation. */
        fun rmsToTarget(
            freqs: DoubleArray, curve: DoubleArray, target: DoubleArray, lo: Double, hi: Double,
            gaps: List<Pair<Double, Double>> = emptyList(),
        ): Double {
            // Crossed dips (D54) are not corrected: left out, as in the calculation of the EQ.
            val idx = freqs.indices.filter { i -> freqs[i] in lo..hi && gaps.none { freqs[i] >= it.first && freqs[i] <= it.second } }
            if (idx.isEmpty()) return 0.0
            val offset = idx.sumOf { curve[it] - target[it] } / idx.size
            return sqrt(idx.sumOf { val e = curve[it] - target[it] - offset; e * e } / idx.size)
        }
    }
}
