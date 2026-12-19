// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.tools

import io.github.mpastilles.justeson.correction.CorrectionCodec
import io.github.mpastilles.justeson.correction.FilterConversion
import io.github.mpastilles.justeson.dsp.PointAnalyzer
import io.github.mpastilles.justeson.dsp.SweepPlan
import io.github.mpastilles.justeson.dsp.Wav
import io.github.mpastilles.justeson.measure.DefaultRoomAnalyzer
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.PointIssue
import io.github.mpastilles.justeson.measure.PointResult
import io.github.mpastilles.justeson.measure.TargetKind
import io.github.mpastilles.justeson.measure.WeightedPoint
import java.io.File
import org.junit.Test

/**
 * Outil de développement (désactivé par défaut) : recalcule une correction à partir d'enregistrements
 * de points et écrit le fichier `correction.txt` de l'app, à pousser sur un téléphone en build debug.
 * JUSTESON_REANALYSE="a.wav,b.wav,..." (premier = point principal, poids 2) JUSTESON_OUT=fichier
 */
class ReanalyseTool {
    @Test fun reanalyse() {
        val list = System.getenv("JUSTESON_REANALYSE") ?: return
        val points = list.split(',').mapIndexed { i, path ->
            val wav = Wav.read(File(path).readBytes())
            val (plan, playStart) = SweepPlan.fromComment(wav.comment) ?: (SweepPlan() to 0)
            val a = PointAnalyzer(plan).analyse(wav.samples, playStart)
            val r = PointResult(a.ok, a.problems.map { PointIssue.valueOf(it.name) }, a.message, a.freqs, a.levelDb,
                a.snrDb, a.peakDbfs, a.sweepMismatchDb, a.latencyMs, a.clockDriftPpm)
            WeightedPoint(File(path).name, r, if (i == 0) 2.0 else 1.0)
        }
        val r = DefaultRoomAnalyzer().analyse(points, TargetKind.ROOM, MeasureMode.ROOM)
        println("REANALYSE préampli ${r.preampDb} rms ${r.rmsErrorBeforeDb} → ${r.rmsErrorAfterDb} bande ${r.correctionLowHz}–${r.correctionHighHz}")
        r.filters.forEach { println("REANALYSE $it") }
        val c = FilterConversion.correctionOf(r, MeasureMode.ROOM, TargetKind.ROOM, points.size, "Bose Solo system", System.currentTimeMillis())
        File(System.getenv("JUSTESON_OUT")!!).writeText(CorrectionCodec.encode(c))
    }
}
