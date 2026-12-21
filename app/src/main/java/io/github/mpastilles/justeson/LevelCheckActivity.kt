// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import io.github.mpastilles.justeson.audio.ChimePlayer
import io.github.mpastilles.justeson.audio.MicLinearityResult
import io.github.mpastilles.justeson.audio.MicLinearityRunner
import io.github.mpastilles.justeson.audio.MicLinearityTester
import io.github.mpastilles.justeson.correction.CorrectionHub
import io.github.mpastilles.justeson.flow.LevelAdvice
import io.github.mpastilles.justeson.flow.LevelGuide
import io.github.mpastilles.justeson.flow.MeasurePlan
import io.github.mpastilles.justeson.flow.MeasureSession
import io.github.mpastilles.justeson.measure.PointConfig
import io.github.mpastilles.justeson.safety.OutputChangeWatch
import io.github.mpastilles.justeson.safety.OutputGuard
import io.github.mpastilles.justeson.ui.add
import io.github.mpastilles.justeson.ui.asPrimary
import io.github.mpastilles.justeson.ui.asSecondary
import io.github.mpastilles.justeson.ui.asStop
import io.github.mpastilles.justeson.ui.asTextButton
import io.github.mpastilles.justeson.ui.asValue
import io.github.mpastilles.justeson.ui.Countdown
import io.github.mpastilles.justeson.ui.button
import io.github.mpastilles.justeson.ui.label
import io.github.mpastilles.justeson.ui.nightBits
import io.github.mpastilles.justeson.ui.screen
import java.util.Locale

/** Level check before the first point: the microphone must pick up loud enough, without compression. */
class LevelCheckActivity : LocalizedActivity(), MicLinearityRunner.Listener {
    private lateinit var tester: MicLinearityRunner
    private lateinit var startBtn: Button
    private lateinit var stopBtn: Button
    private lateinit var nowBtn: Button
    private lateinit var countdown: Countdown
    private lateinit var continueBtn: Button
    private lateinit var stepView: TextView
    private lateinit var levelView: TextView
    private lateinit var adviceView: TextView
    private var running = false
    private var shownNight = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        shownNight = nightBits(resources.configuration)
        tester = MicLinearityTester(this)
        val (sv, col) = screen()
        col.add(label(R.string.level_title, 26f, bold = true))
        col.add(label(AppMode.text(this, R.string.level_intro_short, R.string.level_intro)))
        col.add(GuideActivity.reviewButton(this) { Guide.LEVEL })
        startBtn = col.add(button(R.string.level_start) { begin() }.also { it.asPrimary() }, 16) as Button
        nowBtn = col.add(button(R.string.countdown_now) { countdown.finishNow() }.also { it.visibility = View.GONE }, 16) as Button
        stopBtn = col.add(button(R.string.mic_stop) { stopTest(true) }.also { it.asStop(); it.visibility = View.GONE }, 8) as Button
        countdown = Countdown(
            MeasurePlan.COUNTDOWN_S,
            onTick = { s -> stepView.text = getString(R.string.countdown_msg, s) },
            onDone = { startSound() },
        )
        stepView = col.add(label(size = 18f, bold = true), 16) as TextView
        levelView = col.add(label(size = 22f, bold = true).also { it.asValue(24f) }, 16) as TextView
        adviceView = col.add(label(), 4) as TextView
        continueBtn = col.add(button(R.string.level_continue) { goToPoints() }.also { it.asPrimary(); it.visibility = View.GONE }, 16) as Button
        col.add(button(R.string.level_skip) { goToPoints() }.also { it.asTextButton() }, 8)
        setContentView(sv)
        // D50: what the level check does, the first time.
        if (savedInstanceState == null) GuideActivity.showOnce(this, Guide.LEVEL)
    }

    /** Earphones or headphones on the output: no test sound (US-03, D45); message in the advice line. */
    private fun headphonesBlocked(): Boolean {
        val out = OutputGuard.current(this)
        if (out.decision != OutputGuard.Decision.BLOCKED_HEADPHONES) return false
        adviceView.text = getString(R.string.mic_err_headphones, out.name)
        return true
    }

    private val outputWatch by lazy { OutputChangeWatch(this) }

    private fun begin() {
        if (running) return
        if (headphonesBlocked()) return
        // Each test starts from the default sweep level: a previous « light limiter » result must not stay.
        // (Today both are −18 dBFS; this keeps it true if the default changes.)
        MeasureSession.config = PointConfig()
        startBtn.asPrimary()
        running = true
        levelView.text = ""
        adviceView.text = ""
        continueBtn.visibility = View.GONE
        startBtn.visibility = View.GONE
        stopBtn.visibility = View.VISIBLE
        nowBtn.visibility = View.VISIBLE
        // The screen stays on: the person may leave the room, and a locked screen would stop the test.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        countdown.start()
    }

    /** End of the countdown: the test sound starts. */
    private fun startSound() {
        // The output may have changed during the countdown.
        if (headphonesBlocked()) { stopTest(false); return }
        nowBtn.visibility = View.GONE
        stepView.setText(R.string.step_preparing)
        // The level test is always done without correction: it sets the speaker volume.
        CorrectionHub.beginMeasure(false)
        tester.start(this)
        // Output changed while the tones play (earphones taking over…): stopped at once.
        outputWatch.start(OutputGuard.current(this)) { now ->
            stopTest(false)
            adviceView.text = UiMessages.outputChanged(this, now)
        }
    }

    private fun stopTest(user: Boolean) {
        outputWatch.stop()
        countdown.cancel()
        nowBtn.visibility = View.GONE
        CorrectionHub.endMeasure()
        tester.stop()
        if (running) {
            running = false
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (user) stepView.setText(R.string.mic_stopped)
            startBtn.setText(R.string.level_retry)
            startBtn.visibility = View.VISIBLE
            stopBtn.visibility = View.GONE
        }
    }

    private fun goToPoints() {
        outputWatch.stop()
        countdown.cancel()
        CorrectionHub.endMeasure()
        tester.stop()
        startActivity(Intent(this, PointsActivity::class.java))
        finish()
    }

    override fun onStep(step: MicLinearityRunner.Step) {
        stepView.setText(
            when (step) {
                MicLinearityRunner.Step.PREPARING -> R.string.step_preparing
                MicLinearityRunner.Step.NOISE_FLOOR -> R.string.step_noise
                MicLinearityRunner.Step.TONE_LOW -> R.string.step_low
                MicLinearityRunner.Step.TONE_HIGH -> R.string.step_high
                MicLinearityRunner.Step.ANALYSING -> R.string.step_analysing
            },
        )
    }

    override fun onResult(result: MicLinearityResult) {
        stopTest(false)
        stepView.text = ""
        val advice = LevelGuide.advise(result.verdict, result.levelHighDbfs, result.deltaDb)
        val (color, textRes) = when (advice) {
            LevelAdvice.OK -> getColor(R.color.js_ok) to R.string.advice_ok
            LevelAdvice.RAISE -> getColor(R.color.js_warn) to R.string.advice_raise
            LevelAdvice.LOWER -> getColor(R.color.js_warn) to R.string.advice_lower
            LevelAdvice.LIMITER_LIGHT -> getColor(R.color.js_ok) to R.string.advice_limiter_light
            LevelAdvice.LIMITER_REDO -> getColor(R.color.js_error) to R.string.advice_limiter_redo
            LevelAdvice.INCONCLUSIVE -> getColor(R.color.js_text2) to R.string.explain_inconclusive
        }
        levelView.setTextColor(color)
        levelView.text = getString(R.string.level_value, String.format(Locale.getDefault(), "%.1f", result.levelHighDbfs))
        adviceView.setText(textRes)
        if (advice == LevelAdvice.LIMITER_LIGHT) {
            MeasureSession.config = PointConfig(sweepPeakDbfs = LIGHT_LIMITER_SWEEP_DBFS)
        }
        if (advice == LevelAdvice.OK || advice == LevelAdvice.LIMITER_LIGHT) { continueBtn.visibility = View.VISIBLE; startBtn.asSecondary() }
        // Person outside during the countdown: rising = we can go on, falling = come back and adjust the volume.
        ChimePlayer.play(advice == LevelAdvice.OK || advice == LevelAdvice.LIMITER_LIGHT)
    }

    override fun onError(message: String) {
        stopTest(false)
        stepView.text = ""
        levelView.setTextColor(getColor(R.color.js_error))
        levelView.setText(R.string.mic_error)
        adviceView.text = message
        ChimePlayer.play(false)
    }

    // Light/dark switch: new colours, but never by cutting a sound (uiMode is handled here, see nightBits).
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (nightBits(newConfig) != shownNight && !running) recreate()
    }

    override fun onPause() {
        super.onPause()
        if (running) stopTest(true)
    }

    override fun onDestroy() {
        outputWatch.stop()
        countdown.cancel()
        CorrectionHub.endMeasure()
        tester.stop()
        super.onDestroy()
    }

    private companion object {
        // Real measurements of sprint 2: at −24 dBFS the sweep is captured too low (the microphone gain drifts at
        // low level). The slight compression of the chain (0.6 dB at −12 dBFS) is negligible at −18 dBFS.
        const val LIGHT_LIMITER_SWEEP_DBFS = -18.0
    }
}
