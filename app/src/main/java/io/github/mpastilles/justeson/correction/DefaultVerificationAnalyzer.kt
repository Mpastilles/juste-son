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
 * Analyse de la mesure de vérification (US-11), faite correction active.
 *
 * - Moyenne des points exactement comme l'analyse multipoint ([io.github.mpastilles.justeson.dsp.RoomAnalysis]) :
 *   chaque point normalisé 500 Hz–2 kHz, moyenne en énergie pondérée, lissage 1/6 d'octave, normalisation.
 * - Les trois écarts (avant, attendu, après) sont calculés de la même façon, sur les mêmes courbes
 *   lissées 1/6 d'octave, dans la bande corrigée : rms de (courbe − cible) après retrait de l'écart
 *   moyen (un simple décalage de niveau n'est pas une erreur de correction). L'écart « avant » est
 *   donc recalculé ici et peut différer un peu de [Correction.rmsErrorBeforeDb] (calculé par le
 *   calcul de l'EQ sur des courbes lissées autrement).
 * - L'attendu = mesure d'origine + réponse que DynamicsProcessing produit réellement (modèle du mapper).
 */
class DefaultVerificationAnalyzer(
    private val mapper: AndroidEqMapper = DynamicsProcessingMapper(),
) : VerificationAnalyzer {

    override fun verify(correction: Correction, points: List<WeightedPoint>): VerificationResult {
        val usable = points.filter { PointIssue.NO_SIGNAL !in it.result.issues && it.weight > 0.0 }
        require(usable.isNotEmpty()) { "Aucun point exploitable" }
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
        val before = rmsToTarget(freqs, correction.measuredDb, correction.targetDb, lo, hi)
        val expected = rmsToTarget(freqs, predicted.db, correction.targetDb, lo, hi)
        val after = rmsToTarget(freqs, corrected, correction.targetDb, lo, hi)
        val improved = after < before
        // Contrôle de volume face à la mesure d'origine, correction appliquée déduite (avertissement seulement).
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
        /** Écart rms (dB) entre [curve] et [target] sur [lo]..[hi], après retrait de l'écart moyen. */
        fun rmsToTarget(freqs: DoubleArray, curve: DoubleArray, target: DoubleArray, lo: Double, hi: Double): Double {
            val idx = freqs.indices.filter { freqs[it] in lo..hi }
            if (idx.isEmpty()) return 0.0
            val offset = idx.sumOf { curve[it] - target[it] } / idx.size
            return sqrt(idx.sumOf { val e = curve[it] - target[it] - offset; e * e } / idx.size)
        }
    }
}
