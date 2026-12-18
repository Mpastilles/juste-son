// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/** Contrôles de qualité d'une mesure (spec : saturation, bruit, cohérence, limiteur du micro). */
object MeasurementChecks {

    fun peakDbfs(samples: DoubleArray): Double = 20.0 * log10(max(samples.maxOfOrNull { abs(it) } ?: 0.0, 1e-15))

    fun rmsDbfs(samples: DoubleArray, from: Int = 0, to: Int = samples.size): Double {
        require(to > from)
        var s = 0.0
        for (i in from until to) s += samples[i] * samples[i]
        return 20.0 * log10(max(sqrt(s / (to - from)), 1e-15))
    }

    /** Le pic enregistré doit rester sous −3 dBFS. */
    fun hasCaptureHeadroom(recording: DoubleArray, limitDbfs: Double = -3.0) = peakDbfs(recording) < limitDbfs

    /** Rapport signal sur bruit (dB) entre la partie sweep et le bruit de fond mesuré avant. Seuil spec : 40 dB. */
    fun snrDb(sweepPart: DoubleArray, noiseFloor: DoubleArray) = rmsDbfs(sweepPart) - rmsDbfs(noiseFloor)

    /**
     * Cohérence des deux sweeps d'un même point : plus grand écart (dB) entre leurs
     * réponses lissées, dans la bande donnée. Au-delà de ~1 dB, un bruit parasite est probable.
     */
    fun sweepMismatchDb(a: FrequencyResponse, b: FrequencyResponse, loHz: Double = 40.0, hiHz: Double = 16_000.0): Double {
        val sa = Smoothing.forDisplay(a)
        val sb = Smoothing.forDisplay(b.resample(a.freqs))
        var worst = 0.0
        for (i in sa.freqs.indices) if (sa.freqs[i] in loHz..hiHz) worst = max(worst, abs(sa.db[i] - sb.db[i]))
        return worst
    }

    /**
     * Test de linéarité : 1 kHz joué à −24 puis −12 dBFS, l'écart capté doit valoir 12 dB ± 0,5 dB.
     * Sinon un limiteur ou un contrôle automatique de gain est actif.
     */
    fun isLinear(capturedLowDb: Double, capturedHighDb: Double, expectedStepDb: Double = 12.0, toleranceDb: Double = 0.5) =
        abs((capturedHighDb - capturedLowDb) - expectedStepDb) <= toleranceDb

    /** Le bruit de fond a baissé de plus de 1 dB entre avant et après le sweep : le gain a bougé, point à refaire. */
    fun gainMoved(noiseBeforeDb: Double, noiseAfterDb: Double, limitDb: Double = 1.0) = noiseBeforeDb - noiseAfterDb > limitDb
}
