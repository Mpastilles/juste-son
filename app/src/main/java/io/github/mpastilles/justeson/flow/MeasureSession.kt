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

/** A point of the session: result (null = not measured yet) and weight. */
class PointEntry(val slot: PointSlot) {
    var result: PointResult? = null
    var weight: Double = slot.defaultWeight
    val valid: Boolean get() = result?.ok == true
    val failed: Boolean get() = result?.ok == false
}

/** State of the current measurement, kept in memory (no persistence in sprint 2). */
object MeasureSession {
    var mode: MeasureMode = MeasureMode.ROOM
    var target: TargetKind = TargetKind.ROOM
    var config: PointConfig = PointConfig()
    var entries: List<PointEntry> = emptyList()
    var analyzer: RoomAnalyzer = DefaultRoomAnalyzer()
    var demo: Boolean = false

    /** Correction being verified (sprint 3); null for a normal calibration measurement. */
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
     * Settings of the point to measure. In verification, the correction lowers the level (negative input
     * gain, about −6 dB): the sweep is played louder by as much so that the speaker receives the
     * same level as in calibration (otherwise the SNR drops and points are refused). The correction
     * never exceeds 0 dB, so the output does not exceed the calibration level. Ceiling −6 dBFS.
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
     * Volume check of point [index] (warning only, see [LevelConsistency]): signed deviation (dB) of its
     * raw level from the median of the OTHER valid points of the session (ok, weight > 0, known level). NaN: no
     * check (point not measured, unknown level, no other valid point).
     */
    fun levelDeviationDb(index: Int, list: List<PointEntry> = entries): Double {
        val r = list.getOrNull(index)?.result ?: return Double.NaN
        val others = list.filterIndexed { i, e -> i != index && e.valid && e.weight > 0.0 }.mapNotNull { it.result?.rawLevelDb }
        return LevelConsistency.deviationDb(r.rawLevelDb, others)
    }
}
