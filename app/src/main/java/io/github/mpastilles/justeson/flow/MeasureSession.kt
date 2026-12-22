// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.flow

import io.github.mpastilles.justeson.correction.Correction
import io.github.mpastilles.justeson.devices.DeviceKey
import io.github.mpastilles.justeson.dsp.LevelConsistency
import io.github.mpastilles.justeson.measure.DefaultRoomAnalyzer
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.PointConfig
import io.github.mpastilles.justeson.measure.PointResult
import io.github.mpastilles.justeson.measure.RoomAnalyzer
import io.github.mpastilles.justeson.measure.TargetKind

/** A point of the session: result (null = not measured yet) and weight. */
class PointEntry(val slot: PointSlot) {
    /** A new result (point redone) clears [volumeConfirmed]. */
    var result: PointResult? = null
        set(v) { field = v; volumeConfirmed = false }

    /**
     * The user confirmed that the volume did not change for this point: its level deviation comes from its
     * position (further from the speaker…). Hides the volume warning only; never enters the calculation.
     */
    var volumeConfirmed: Boolean = false
    var weight: Double = slot.defaultWeight

    /** Audio output the point was played on (set when its sound starts); null = not identified. */
    var outputKey: DeviceKey? = null
    var outputName: String = ""
    val valid: Boolean get() = result?.ok == true
    val failed: Boolean get() = result?.ok == false
}

/** State of the current measurement, kept in memory (no persistence in sprint 2). */
object MeasureSession {
    var mode: MeasureMode = MeasureMode.ROOM
    var target: TargetKind = TargetKind.ROOM
    var config: PointConfig = PointConfig()

    /** One-sweep SNR of the last analysed point of the session (null: none yet): sweeps of the next one (D47). */
    var lastSweepSnrDb: Double? = null
    var entries: List<PointEntry> = emptyList()
    var analyzer: RoomAnalyzer = DefaultRoomAnalyzer()
    var demo: Boolean = false

    /** A profile was saved from the points of this session: leaving loses nothing. */
    var saved: Boolean = false

    /** Correction being verified (sprint 3); null for a normal calibration measurement. */
    var verification: Correction? = null

    fun start(mode: MeasureMode, target: TargetKind, roomPoints: Int) {
        this.mode = mode
        this.target = target
        config = PointConfig()
        lastSweepSnrDb = null
        analyzer = DefaultRoomAnalyzer()
        demo = false
        saved = false
        verification = null
        entries = MeasurePlan.slots(mode, roomPoints).map { PointEntry(it) }
    }

    /**
     * Verification (D52): the weights of the original measurement, so that "before" and "after" are averaged alike;
     * positions without a saved weight keep their default one.
     */
    fun restoreWeights(saved: Map<String, Double>?) {
        val w = PointWeights.restore(entries.map { it.slot }, saved)
        entries.forEachIndexed { i, e -> e.weight = w[i] }
    }

    /**
     * Settings of the point to measure. In verification, the correction lowers the level (negative input
     * gain, about −6 dB): the sweep is played louder by as much so that the speaker receives the
     * same level as in calibration (otherwise the SNR drops and points are refused). The correction
     * never exceeds 0 dB, so the output does not exceed the calibration level. Ceiling −6 dBFS.
     */
    fun pointConfig(): PointConfig {
        val base = config.copy(sweepsPerPoint = io.github.mpastilles.justeson.dsp.SweepCount.next(lastSweepSnrDb))
        val c = verification ?: return base
        val inputGain = runCatching {
            io.github.mpastilles.justeson.correction.CorrectionHub.mapper.map(c.profile, c.intensity).inputGainDb.toDouble()
        }.getOrDefault(0.0)
        val peak = (config.sweepPeakDbfs - inputGain.coerceAtMost(0.0)).coerceAtMost(-6.0)
        return base.copy(sweepPeakDbfs = peak)
    }

    /** Notes the SNR of an analysed point: 3 or 4 sweeps for the next one (D47). A point without signal changes nothing. */
    fun noteResult(result: PointResult) {
        if (!result.sweepSnrDb.isNaN()) lastSweepSnrDb = result.sweepSnrDb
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
     * The session only lives in memory: after the process was killed by the system (app in the background
     * during a measurement, one-time microphone permission withdrawn…) Android recreates the measurement
     * screens with no points. They then close themselves ([leaveLost]) instead of crashing.
     */
    val lost: Boolean get() = !demo && entries.isEmpty()

    /** Closes a measurement screen whose session is [lost], with a message; the screen below does the same. */
    fun leaveLost(activity: android.app.Activity) {
        android.widget.Toast.makeText(activity, io.github.mpastilles.justeson.R.string.measure_session_lost, android.widget.Toast.LENGTH_LONG).show()
        activity.finish()
    }

    /** Whether the computed correction may be saved on the current output (see [outputMatch]). */
    enum class OutputMatch { SAME, OTHER, MIXED }

    /**
     * Compares the outputs the valid points were played on with the [current] one, so that the correction
     * of a speaker is never saved on another device (speaker switched off between the measurement and
     * « Apply »). SAME when no point has an identified output: nothing to compare (previous behaviour).
     * [measuredName] gives the name of the measured output.
     */
    fun outputMatch(current: DeviceKey?): OutputMatch {
        val keys = entries.filter { it.valid }.mapNotNull { it.outputKey }.distinct()
        return when {
            keys.isEmpty() -> OutputMatch.SAME
            keys.size > 1 -> OutputMatch.MIXED
            keys.single() != current -> OutputMatch.OTHER
            else -> OutputMatch.SAME
        }
    }

    /** Name of the output the valid points were played on (the last one if several), or null. */
    fun measuredName(): String? = entries.lastOrNull { it.valid && it.outputKey != null }?.outputName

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

    /** Points used by the analysis (valid, weight > 0), as in [DefaultRoomAnalyzer]. */
    private fun used(list: List<PointEntry>) = list.filter { it.valid && it.weight > 0.0 }

    /** Points used whose level deviates beyond the threshold (same rule as the analysis, [DefaultRoomAnalyzer.levelCheck]). */
    private fun deviating(list: List<PointEntry>): List<PointEntry> {
        val u = used(list)
        val dev = LevelConsistency.deviations(u.map { it.result!!.rawLevelDb })
        return u.filterIndexed { i, _ -> LevelConsistency.warns(dev[i]) }
    }

    /** True if a point used deviates in level and the user has not confirmed that the volume did not change. */
    fun unconfirmedLevelWarning(list: List<PointEntry> = entries): Boolean = deviating(list).any { !it.volumeConfirmed }

    /** The user confirms that the volume did not change for all the deviating points (result screen). */
    fun confirmVolume(list: List<PointEntry> = entries) = deviating(list).forEach { it.volumeConfirmed = true }
}
