// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.TextView
import io.github.mpastilles.justeson.audio.MicLinearityResult
import io.github.mpastilles.justeson.audio.MicLinearityRunner
import io.github.mpastilles.justeson.audio.MicLinearityTester
import io.github.mpastilles.justeson.audio.MicVerdict
import io.github.mpastilles.justeson.safety.NoiseWarning
import io.github.mpastilles.justeson.safety.OutputGuard
import io.github.mpastilles.justeson.ui.ChipKind
import io.github.mpastilles.justeson.ui.add
import io.github.mpastilles.justeson.ui.asPrimary
import io.github.mpastilles.justeson.ui.asStop
import io.github.mpastilles.justeson.ui.asValue
import io.github.mpastilles.justeson.ui.notice
import io.github.mpastilles.justeson.ui.setNoticeKind
import io.github.mpastilles.justeson.ui.button
import io.github.mpastilles.justeson.ui.dp
import io.github.mpastilles.justeson.ui.label
import io.github.mpastilles.justeson.ui.nightBits
import io.github.mpastilles.justeson.ui.screen
import java.util.Locale

class MicTestActivity : LocalizedActivity(), MicLinearityRunner.Listener {
    private lateinit var tester: MicLinearityRunner
    private lateinit var startBtn: Button
    private lateinit var stopBtn: Button
    private lateinit var stepView: TextView
    private lateinit var warnView: TextView
    private lateinit var verdictView: TextView
    private lateinit var explainView: TextView
    private lateinit var detailsView: TextView
    private var running = false
    private var shownNight = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        shownNight = nightBits(resources.configuration)
        tester = MicLinearityTester(this)
        val (sv, col) = screen()
        col.add(label(R.string.mic_title, 26f, bold = true))
        col.add(label(R.string.mic_intro))
        startBtn = col.add(button(R.string.mic_start) { onStartClicked() }.also { it.asPrimary() }, 16) as Button
        stopBtn = col.add(button(R.string.mic_stop) { stopTest() }.also { it.asStop(); it.visibility = View.GONE }, 16) as Button
        warnView = col.add(notice(ChipKind.WARN), 8) as TextView
        stepView = col.add(label(size = 18f, bold = true), 8) as TextView
        verdictView = col.add(notice(ChipKind.NEUTRAL).also { it.asValue(20f) }, 16) as TextView
        verdictView.setPadding(dp(16), dp(16), dp(16), dp(16))
        verdictView.visibility = View.GONE
        explainView = col.add(label(), 8) as TextView
        detailsView = col.add(label(size = 14f), 8) as TextView
        setContentView(sv)
    }

    private fun onStartClicked() {
        if (running) return
        val perms = buildList {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) add(Manifest.permission.RECORD_AUDIO)
            if (!OutputGuard.hasBluetoothPermission(this@MicTestActivity)) add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (perms.isEmpty()) afterPermissions() else requestPermissions(perms.toTypedArray(), REQ_PERMS)
    }

    @Deprecated("API classique, pas d'AndroidX")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        @Suppress("DEPRECATION")
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_PERMS) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            showError(getString(R.string.mic_err_permission))
        } else {
            afterPermissions()
        }
    }

    private fun afterPermissions() {
        val out = OutputGuard.current(this)
        if (out.blocked) {
            showError(UiMessages.outputBlocked(this, out))
            return
        }
        warnView.text = when {
            out.decision == OutputGuard.Decision.ALLOWED_UNVERIFIED || out.btPermissionMissing ->
                getString(R.string.mic_warn_unverified, out.name)
            out.decision == OutputGuard.Decision.ALLOWED_HANDSFREE -> getString(R.string.mic_warn_handsfree, out.name)
            out.decision == OutputGuard.Decision.ALLOWED_USER_CHOICE -> getString(R.string.mic_warn_user_choice, out.name)
            else -> ""
        }
        NoiseWarning.confirm(this) { beginTest() }
    }

    private fun beginTest() {
        running = true
        verdictView.visibility = View.GONE
        explainView.text = ""
        detailsView.text = ""
        stepView.text = getString(R.string.step_preparing)
        startBtn.visibility = View.GONE
        stopBtn.visibility = View.VISIBLE
        tester.start(this)
    }

    private fun stopTest() {
        tester.stop()
        if (running) {
            running = false
            stepView.text = getString(R.string.mic_stopped)
            startBtn.visibility = View.VISIBLE
            stopBtn.visibility = View.GONE
        }
    }

    private fun finished() {
        running = false
        startBtn.visibility = View.VISIBLE
        stopBtn.visibility = View.GONE
    }

    private fun showError(msg: String) {
        finished()
        stepView.text = ""
        verdictView.visibility = View.VISIBLE
        verdictView.setNoticeKind(ChipKind.NEUTRAL)
        verdictView.text = getString(R.string.mic_error)
        explainView.text = msg
    }

    override fun onStep(step: MicLinearityRunner.Step) {
        stepView.text = getString(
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
        finished()
        stepView.text = ""
        val (color, titleRes, explainRes) = when (result.verdict) {
            MicVerdict.LINEAR -> Triple(ChipKind.OK, R.string.verdict_linear, R.string.explain_linear)
            MicVerdict.LIMITER_DETECTED -> Triple(ChipKind.ERROR, R.string.verdict_limiter, R.string.explain_limiter)
            MicVerdict.TOO_QUIET -> Triple(ChipKind.WARN, R.string.verdict_quiet, R.string.explain_quiet)
            MicVerdict.CLIPPING -> Triple(ChipKind.WARN, R.string.verdict_clipping, R.string.explain_clipping)
            MicVerdict.INCONCLUSIVE -> Triple(ChipKind.NEUTRAL, R.string.verdict_inconclusive, R.string.explain_inconclusive)
        }
        verdictView.visibility = View.VISIBLE
        verdictView.setNoticeKind(color)
        verdictView.setText(titleRes)
        explainView.setText(explainRes)
        val l = Locale.getDefault()
        val effects = if (result.effectsDisabled.isEmpty()) getString(R.string.none) else result.effectsDisabled.joinToString(", ")
        detailsView.text = getString(
            R.string.mic_details,
            result.audioSource,
            getString(if (result.unprocessedSupported) R.string.yes else R.string.no),
            effects,
            String.format(l, "%.1f", result.levelLowDbfs),
            String.format(l, "%.1f", result.levelHighDbfs),
            String.format(l, "%.1f", result.deltaDb),
            String.format(l, "%.1f", result.noiseFloorDbfs),
            String.format(l, "%.1f", result.peakDbfs),
            result.outputDeviceName,
        )
    }

    override fun onError(message: String) {
        showError(message)
    }

    // Light/dark switch: new colours, but never by cutting a sound (uiMode is handled here, see nightBits).
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (nightBits(newConfig) != shownNight && !running) recreate()
    }

    override fun onPause() {
        super.onPause()
        if (running) stopTest()
    }

    override fun onDestroy() {
        tester.stop()
        super.onDestroy()
    }

    private companion object {
        const val REQ_PERMS = 1
    }
}
