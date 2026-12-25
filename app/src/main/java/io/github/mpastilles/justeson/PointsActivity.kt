// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import io.github.mpastilles.justeson.audio.ChimePlayer
import io.github.mpastilles.justeson.correction.CorrectionHub
import io.github.mpastilles.justeson.dsp.LevelConsistency
import io.github.mpastilles.justeson.flow.MeasurePlan
import io.github.mpastilles.justeson.flow.MeasureSession
import io.github.mpastilles.justeson.flow.PositionId
import io.github.mpastilles.justeson.measure.MeasureJournal
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.PointMeasurer
import io.github.mpastilles.justeson.measure.PointResult
import io.github.mpastilles.justeson.measure.SweepPointMeasurer
import io.github.mpastilles.justeson.safety.OutputChangeWatch
import io.github.mpastilles.justeson.safety.OutputGuard
import io.github.mpastilles.justeson.ui.withIcon
import io.github.mpastilles.justeson.ui.Haptic
import io.github.mpastilles.justeson.ui.haptic
import io.github.mpastilles.justeson.ui.JournalButton
import io.github.mpastilles.justeson.ui.PointState
import io.github.mpastilles.justeson.ui.PositionsView
import io.github.mpastilles.justeson.ui.add
import io.github.mpastilles.justeson.ui.ChipKind
import io.github.mpastilles.justeson.ui.Countdown
import io.github.mpastilles.justeson.ui.asPrimary
import io.github.mpastilles.justeson.ui.notice
import io.github.mpastilles.justeson.ui.asStop
import io.github.mpastilles.justeson.ui.asTextButton
import io.github.mpastilles.justeson.ui.button
import io.github.mpastilles.justeson.ui.dp
import io.github.mpastilles.justeson.ui.label
import io.github.mpastilles.justeson.ui.labelRes
import io.github.mpastilles.justeson.ui.nightBits
import io.github.mpastilles.justeson.ui.screen
import java.util.Locale

/** Taking the points one by one, guided by a diagram of the positions (US-05, US-06). */
class PointsActivity : LocalizedActivity(), PointMeasurer.Listener {
    private lateinit var measurer: PointMeasurer
    private lateinit var view: PositionsView
    private lateinit var header: TextView
    private lateinit var weightGroup: RadioGroup
    private val weightButtons = ArrayList<RadioButton>()
    private lateinit var stepView: TextView
    private lateinit var progress: ProgressBar
    private lateinit var measureBtn: Button
    private lateinit var stopBtn: Button
    private lateinit var nowBtn: Button
    private lateinit var hintView: TextView
    private lateinit var countdown: Countdown
    private lateinit var statusView: TextView
    private lateinit var detailsView: TextView
    private lateinit var marginTitle: TextView
    private lateinit var marginChart: io.github.mpastilles.justeson.ui.BandChartView
    /** Non-blocking warning: level of the point away from the others (volume changed?). */
    private lateinit var levelView: TextView
    private lateinit var levelOkBtn: Button
    private lateinit var redoBtn: Button
    private lateinit var nextBtn: Button
    private lateinit var resultBtn: Button
    private lateinit var journalBtn: View
    private lateinit var errorView: TextView

    private var current = 0
    private var measuring = false
    private val outputWatch by lazy { OutputChangeWatch(this) }
    private var shownNight = 0
    private val entries get() = MeasureSession.entries

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Process killed by the system during the measurement: the session (memory only) is gone.
        if (MeasureSession.lost) { MeasureSession.leaveLost(this); return }
        shownNight = nightBits(resources.configuration)
        measurer = SweepPointMeasurer(this)
        val (sv, col) = screen()
        header = label(size = 18f, bold = true)
        col.add(GuideActivity.withHelp(header) { pointsGuide() })
        hintView = col.add(label(size = 14f), 4) as TextView
        view = PositionsView(this)
        view.caption = getString(if (MeasureSession.mode == MeasureMode.ROOM) R.string.schema_room else R.string.schema_car)
        view.onSlotTapped = { i -> if (!measuring) select(i) }
        col.add(view, 8)

        val wRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
        wRow.addView(label(R.string.weight))
        weightGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL; setPadding(dp(12), 0, 0, 0) }
        for (w in MeasurePlan.WEIGHTS) {
            val rb = RadioButton(this).apply {
                // Decimal separator of the app's language: "0,5" in French, "0.5" in English.
                text = java.text.NumberFormat.getInstance(Locale.getDefault()).format(w)
                id = View.generateViewId()
                setOnClickListener { if (!measuring) entries[current].weight = w }
            }
            weightButtons.add(rb)
            weightGroup.addView(rb)
        }
        wRow.addView(weightGroup)
        col.add(wRow, 8)
        // Fixed weights unless the expert option is on (D52); a verification keeps the weights of the original anyway.
        if (!AppMode.expert(this) || !ExpertSettings.weightsEditable(this)) wRow.visibility = View.GONE

        col.add(label(R.string.point_reminder, size = 14f), 8)
        stepView = col.add(label(size = 16f, bold = true), 8) as TextView
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000; visibility = View.GONE }
        col.add(progress)
        measureBtn = col.add(button(R.string.point_measure) { onMeasureClicked() }.also { it.asPrimary() }.withIcon(R.drawable.ic_mic), 8) as Button
        nowBtn = col.add(button(R.string.countdown_now) { countdown.finishNow() }.also { it.visibility = View.GONE }, 8) as Button
        stopBtn = col.add(button(R.string.mic_stop) { stopMeasure(true) }.also { it.asStop(); it.visibility = View.GONE }, 8) as Button
        countdown = Countdown(
            MeasurePlan.COUNTDOWN_S,
            onTick = { s -> stepView.text = getString(R.string.countdown_msg, s) },
            onDone = { startSound() },
        )
        statusView = col.add(label(size = 18f, bold = true), 8) as TextView
        detailsView = col.add(label(size = 14f)) as TextView
        // Expert mode (D55): the margin over the noise of this point, frequency by frequency.
        marginTitle = col.add(label(R.string.point_margin_title, 14f, bold = true).also { it.visibility = View.GONE }, 8) as TextView
        marginChart = io.github.mpastilles.justeson.ui.BandChartView(this).apply { mode = io.github.mpastilles.justeson.ui.BandChartView.Mode.MARGIN; visibility = View.GONE }
        col.add(marginChart, 4)
        levelView = col.add(notice(ChipKind.WARN), 8) as TextView
        // Level deviation due to the position only (further from the speaker…): the user says so, the warning goes.
        levelOkBtn = col.add(button(R.string.point_level_confirm) {
            entries.getOrNull(current)?.volumeConfirmed = true
            refresh()
        }.also { it.asTextButton(); it.visibility = View.GONE }) as Button
        errorView = col.add(notice(ChipKind.ERROR), 8) as TextView

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        redoBtn = button(R.string.point_redo) { onMeasureClicked() }
        nextBtn = button(R.string.point_next) { next() }.also { it.asPrimary() }
        row.addView(redoBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        row.addView(nextBtn, LinearLayout.LayoutParams(0, -2, 1f))
        col.add(row, 8)
        resultBtn = col.add(button(R.string.point_see_result) { stopMeasure(false); openResult() }, 16) as Button
        journalBtn = col.add(JournalButton.create(this), 8)
        setContentView(sv)
        // D50: how to measure point by point, the first time.
        if (savedInstanceState == null) GuideActivity.showOnce(this, pointsGuide())

        current = entries.indexOfFirst { !it.valid }.takeIf { it >= 0 } ?: 0
        refresh()
    }

    private fun labelRes(id: PositionId): Int = id.labelRes()

    private fun select(i: Int) {
        current = i
        errorView.text = ""
        refresh()
    }

    private fun pointsGuide() = if (MeasureSession.mode == MeasureMode.CAR) Guide.POINTS_CAR else Guide.POINTS_ROOM

    private fun next() {
        val n = entries.size
        val order = (1..n).map { (current + it) % n }
        current = order.firstOrNull { !entries[it].valid } ?: ((current + 1) % n)
        errorView.text = ""
        refresh()
    }

    /** Brings the whole display in line with the state. */
    private fun refresh() {
        val e = entries[current]
        header.text = getString(R.string.point_header, current + 1, entries.size, getString(labelRes(e.slot.id)))
        // Main listening spot: a fuller description (tester feedback); empty, hence hidden, for the other points.
        hintView.text = when (e.slot.id) {
            PositionId.CENTER -> getString(R.string.pos_center_hint)
            PositionId.DRIVER_CENTER -> getString(R.string.pos_driver_center_hint)
            else -> ""
        }
        hintView.visibility = if (hintView.text.isEmpty()) View.GONE else View.VISIBLE
        view.setData(
            MeasureSession.mode, entries.map { it.slot },
            entries.map { if (it.valid) PointState.OK else if (it.failed) PointState.FAILED else PointState.TODO }, current,
        )
        val wIdx = MeasurePlan.WEIGHTS.indexOfFirst { it == e.weight }.coerceAtLeast(1)
        weightButtons[wIdx].isChecked = true
        weightButtons.forEach { it.isEnabled = !measuring }
        val r = e.result
        measureBtn.visibility = if (!measuring && r == null) View.VISIBLE else View.GONE
        stopBtn.visibility = if (measuring) View.VISIBLE else View.GONE
        nowBtn.visibility = if (measuring && countdown.running) View.VISIBLE else View.GONE
        progress.visibility = if (measuring && !countdown.running) View.VISIBLE else View.GONE
        if (!measuring) stepView.text = ""
        val showResult = !measuring && r != null
        redoBtn.visibility = if (showResult) View.VISIBLE else View.GONE
        nextBtn.visibility = if (showResult) View.VISIBLE else View.GONE
        if (!measuring) {
            if (r == null) { statusView.text = ""; detailsView.text = ""; showMargin(null) } else showPointResult(r)
        }
        // Volume check (LevelConsistency): informs only, changes neither the point's state nor the calculation.
        val deviation = if (!measuring && r != null) MeasureSession.levelDeviationDb(current) else Double.NaN
        val levelWarn = LevelConsistency.warns(deviation) && entries.getOrNull(current)?.volumeConfirmed != true
        levelView.text = if (levelWarn) UiMessages.pointLevel(this, deviation) else ""
        levelOkBtn.visibility = if (levelWarn) View.VISIBLE else View.GONE
        journalBtn.visibility = if (!measuring && !MeasureJournal.isEmpty) View.VISIBLE else View.GONE
        resultBtn.isEnabled = !measuring && MeasurePlan.canViewResult(MeasureSession.mode, MeasureSession.validCount)
        resultBtn.text = getString(R.string.point_see_result_n, MeasureSession.validCount, MeasurePlan.minValidPoints(MeasureSession.mode))
    }

    private fun showPointResult(r: PointResult) {
        val l = Locale.getDefault()
        if (r.ok) {
            statusView.setTextColor(getColor(R.color.js_ok))
            statusView.setText(R.string.point_valid)
            // Figures of the point in Expert mode only (D55).
            detailsView.text = if (AppMode.expert(this)) getString(R.string.point_details, String.format(l, "%.0f", r.snrDb), String.format(l, "%.0f", r.latencyMs)) else ""
            // A dip of the sound crossed (D54): said here so that the point is not redone in vain.
            val dips = r.reliableGapsHz.joinToString(", ") {
                io.github.mpastilles.justeson.ui.BandChartView.hz(this, kotlin.math.sqrt(it.first * it.second))
            }
            if (dips.isNotEmpty()) {
                if (detailsView.text.isNotEmpty()) detailsView.append("\n")
                detailsView.append(getString(AppMode.text(this, R.string.point_room_dip_short, R.string.point_room_dip), dips))
            }
            showMargin(r)
        } else {
            statusView.setTextColor(getColor(R.color.js_error))
            statusView.setText(R.string.point_to_redo)
            detailsView.text = UiMessages.point(this, r)
            showMargin(r)
        }
    }

    /** Margin chart of the point (Expert mode, D55): hidden without data (demo, older result) or in Normal mode. */
    private fun showMargin(r: PointResult?) {
        val m = r?.snrByFreqDb
        val shown = r != null && m != null && m.size == r.freqsHz.size && AppMode.expert(this)
        marginTitle.visibility = if (shown) View.VISIBLE else View.GONE
        marginChart.visibility = if (shown) View.VISIBLE else View.GONE
        if (!shown) return
        val lo = r!!.reliableLowHz.takeIf { !it.isNaN() } ?: r.freqsHz.first()
        val hi = r.reliableHighHz.takeIf { !it.isNaN() } ?: r.freqsHz.last()
        marginChart.gaps = r.reliableGapsHz
        marginChart.set(r.freqsHz, r.levelDb, m!!, lo, hi)
    }

    private fun onMeasureClicked() {
        if (measuring) return
        errorView.text = ""
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            errorView.setText(R.string.mic_err_permission)
            return
        }
        val out = OutputGuard.current(this)
        if (out.blocked) {
            errorView.text = UiMessages.outputBlocked(this, out)
            return
        }
        measuring = true
        entries[current].result = null
        progress.progress = 0
        // The screen stays on: the person may leave the room, and a locked screen would stop the measurement.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        countdown.start()
        refresh()
    }

    /** End of the countdown: the measurement sound starts. */
    private fun startSound() {
        // The output may have changed during the countdown (earphones connected): no sweep in them.
        val out = OutputGuard.current(this)
        if (out.blocked) {
            stopMeasure(false)
            errorView.text = UiMessages.outputBlocked(this, out)
            return
        }
        entries[current].outputKey = io.github.mpastilles.justeson.devices.DeviceActions.currentKey(this)
        entries[current].outputName = out.name
        stepView.setText(R.string.step_preparing)
        refresh()
        CorrectionHub.beginMeasure(MeasureSession.verification != null)
        val config = MeasureSession.pointConfig()
        MeasureJournal.pointStarts(this, MeasureSession.verification != null, entries[current].slot.id.name, entries[current].weight, config)
        measurer.start(config, this)
        // Output changed while the sound plays (earphones taking over…): stopped at once, point to redo.
        outputWatch.start(out) { now ->
            stopMeasure(false)
            errorView.text = UiMessages.outputChanged(this, now)
        }
    }

    private fun endMeasuring() {
        outputWatch.stop()
        measuring = false
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun stopMeasure(user: Boolean) {
        outputWatch.stop()
        countdown.cancel()
        CorrectionHub.endMeasure()
        measurer.stop()
        if (measuring) {
            MeasureJournal.add("point stopped")
            endMeasuring()
            refresh()
            if (user) statusView.setText(R.string.mic_stopped)
        }
    }

    override fun onStep(step: PointMeasurer.Step, progress: Float) {
        stepView.setText(
            when (step) {
                PointMeasurer.Step.PREPARING -> R.string.step_preparing
                PointMeasurer.Step.NOISE_FLOOR -> R.string.step_noise
                PointMeasurer.Step.SWEEP -> R.string.step_sweep
                PointMeasurer.Step.ANALYSING -> R.string.step_analysing
            },
        )
        this.progress.progress = (progress.coerceIn(0f, 1f) * 1000).toInt()
    }

    override fun onResult(result: PointResult) {
        MeasureJournal.effect("after the sound")
        CorrectionHub.endMeasure()
        endMeasuring()
        entries[current].result = result
        MeasureSession.noteResult(result)
        refresh()
        // Person outside during the countdown: rising = point accepted, falling = point to redo.
        ChimePlayer.play(result.ok)
        window.decorView.haptic(if (result.ok) Haptic.CONFIRM else Haptic.REJECT)  // D58
    }

    override fun onError(message: String) {
        CorrectionHub.endMeasure()
        endMeasuring()
        refresh()
        errorView.text = message
        ChimePlayer.play(false)
        window.decorView.haptic(Haptic.REJECT)  // D58
    }

    private fun openResult() {
        val target = if (MeasureSession.verification != null) VerificationActivity::class.java else ResultActivity::class.java
        startActivity(Intent(this, target))
    }

    // Light/dark switch: new colours, but never by cutting a sound (uiMode is handled here, see nightBits).
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (nightBits(newConfig) != shownNight && !measuring) recreate()
    }

    @Deprecated("API classique, pas d'AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        JournalButton.onActivityResult(this, requestCode, resultCode, data)
    }

    override fun onPause() {
        super.onPause()
        if (measuring) stopMeasure(true)
    }

    override fun onDestroy() {
        outputWatch.stop()
        // Not initialized when the screen closed itself at creation (session lost).
        if (::countdown.isInitialized) countdown.cancel()
        CorrectionHub.endMeasure()
        if (::measurer.isInitialized) measurer.stop()
        super.onDestroy()
    }
}
