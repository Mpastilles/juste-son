// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.flow

import io.github.mpastilles.justeson.correction.Correction
import io.github.mpastilles.justeson.dsp.LevelConsistency
import io.github.mpastilles.justeson.measure.DefaultRoomAnalyzer
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.PointConfig
import io.github.mpastilles.justeson.measure.PointResult
import io.github.mpastilles.justeson.measure.RoomAnalyzer
import io.github.mpastilles.justeson.measure.TargetKind

/** Un point de la session : résultat (null = pas encore mesuré) et poids. */
class PointEntry(val slot: PointSlot) {
    var result: PointResult? = null
    var weight: Double = slot.defaultWeight
    val valid: Boolean get() = result?.ok == true
    val failed: Boolean get() = result?.ok == false
}

/** État de la mesure en cours, gardé en mémoire (pas de persistance au sprint 2). */
object MeasureSession {
    var mode: MeasureMode = MeasureMode.ROOM
    var target: TargetKind = TargetKind.ROOM
    var config: PointConfig = PointConfig()
    var entries: List<PointEntry> = emptyList()
    var analyzer: RoomAnalyzer = DefaultRoomAnalyzer()
    var demo: Boolean = false

    /** Correction en cours de vérification (sprint 3) ; null pour une mesure d'étalonnage normale. */
    var verification: Correction? = null

    fun start(mode: MeasureMode, target: TargetKind, roomPoints: Int) {
        this.mode = mode
        this.target = target
        config = PointConfig()
        analyzer = DefaultRoomAnalyzer()
        demo = false
        verification = null
        entries = MeasurePlan.slots(mode, roomPoints).map { PointEntry(it) }
    }

    /**
     * Réglages du point à mesurer. En vérification, la correction baisse le niveau (gain d'entrée
     * négatif, −6 dB environ) : le sweep est joué plus fort d'autant pour que l'enceinte reçoive le
     * même niveau qu'à l'étalonnage (sinon le RSB chute et des points sont refusés). La correction
     * ne dépasse jamais 0 dB, donc la sortie ne dépasse pas le niveau d'étalonnage. Plafond −6 dBFS.
     */
    fun pointConfig(): PointConfig {
        val c = verification ?: return config
        val inputGain = runCatching {
            io.github.mpastilles.justeson.correction.CorrectionHub.mapper.map(c.profile, c.intensity).inputGainDb.toDouble()
        }.getOrDefault(0.0)
        val peak = (config.sweepPeakDbfs - inputGain.coerceAtMost(0.0)).coerceAtMost(-6.0)
        return config.copy(sweepPeakDbfs = peak)
    }

    fun startDemo() {
        mode = MeasureMode.ROOM
        target = TargetKind.ROOM
        entries = emptyList()
        analyzer = DemoData.DemoAnalyzer()
        demo = true
        verification = null
    }

    val validCount: Int get() = entries.count { it.valid }

    /**
     * Contrôle de volume du point [index] (avertissement seulement, voir [LevelConsistency]) : écart signé (dB) de son
     * niveau brut à la médiane des AUTRES points valides de la session (ok, poids > 0, niveau connu). NaN : pas de
     * contrôle (point non mesuré, niveau inconnu, aucun autre point valide).
     */
    fun levelDeviationDb(index: Int, list: List<PointEntry> = entries): Double {
        val r = list.getOrNull(index)?.result ?: return Double.NaN
        val others = list.filterIndexed { i, e -> i != index && e.valid && e.weight > 0.0 }.mapNotNull { it.result?.rawLevelDb }
        return LevelConsistency.deviationDb(r.rawLevelDb, others)
    }
}
