// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import io.github.mpastilles.justeson.correction.CorrectionHub
import io.github.mpastilles.justeson.correction.VerificationResult
import io.github.mpastilles.justeson.flow.MeasureSession
import io.github.mpastilles.justeson.measure.MeasureJournal
import io.github.mpastilles.justeson.measure.WeightedPoint
import io.github.mpastilles.justeson.ui.JournalButton
import io.github.mpastilles.justeson.ui.ChipKind
import io.github.mpastilles.justeson.ui.Curve
import io.github.mpastilles.justeson.ui.CurveChartView
import io.github.mpastilles.justeson.ui.add
import io.github.mpastilles.justeson.ui.asPrimary
import io.github.mpastilles.justeson.ui.card
import io.github.mpastilles.justeson.ui.curveLegend
import io.github.mpastilles.justeson.ui.button
import io.github.mpastilles.justeson.ui.label
import io.github.mpastilles.justeson.ui.notice
import io.github.mpastilles.justeson.ui.HomeButton
import io.github.mpastilles.justeson.ui.screen
import java.util.Locale
import kotlin.concurrent.thread

/** Result of the verification measurement: before / target / after curves and deviations from the target (US-11). */
class VerificationActivity : LocalizedActivity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var chart: CurveChartView
    private lateinit var statusView: TextView
    private lateinit var headView: TextView
    /** Non-blocking warning: volume different from the original measurement (correction removed). */
    private lateinit var volumeView: TextView
    private lateinit var infoView: TextView
    private lateinit var legend: LinearLayout
    private var destroyed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Process killed by the system during the measurement: the session (memory only) is gone.
        if (MeasureSession.lost) { MeasureSession.leaveLost(this); return }
        val (sv, col) = screen()
        col.add(HomeButton.beside(label(R.string.verif_title, 26f, bold = true)) { HomeButton.go(this) })
        statusView = col.add(label(R.string.verif_computing), 4) as TextView
        headView = col.add(label(size = 18f, bold = true), 8) as TextView
        volumeView = col.add(notice(ChipKind.WARN), 8) as TextView
        // D79: read now, while the effect that was measured still exists.
        if (io.github.mpastilles.justeson.eq.EqEngine.partlyApplied) col.add(notice(ChipKind.WARN).also { it.setText(R.string.eq_partly_applied) }, 8)
        UiMessages.bassLimit()?.let { id -> col.add(notice(ChipKind.NEUTRAL).also { it.setText(id) }, 8) }  // D82
        chart = CurveChartView(this)
        col.add(chart, 4)
        legend = curveLegend(listOf(Curve.AVERAGE to R.string.curve_before, Curve.TARGET to R.string.curve_target, Curve.AFTER to R.string.curve_after))
        legend.visibility = View.GONE
        col.add(legend, 8)
        val infoCard = card()
        infoView = label(size = 15f)
        infoCard.addView(infoView)
        col.add(infoCard, 16)
        // The profile screen the verification was started from, still open below the measurement screens.
        col.add(button(R.string.verif_back) {
            startActivity(Intent(this, CorrectionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }.also { it.asPrimary() }, 16)
        if (!MeasureJournal.isEmpty) col.add(JournalButton.create(this), 8)
        col.add(HomeButton.atEnd(this) { HomeButton.go(this) }, 8)
        setContentView(sv)
        compute()
    }

    private fun compute() {
        val c = MeasureSession.verification
        val points = MeasureSession.entries.filter { it.valid }.map { WeightedPoint(it.slot.id.name, it.result!!, it.weight) }
        if (c == null) { fail(AppError(AppError.Reason.NOTHING_TO_VERIFY)); return }
        thread(name = "verification") {
            val r = try { CorrectionHub.verifier.verify(c, points) } catch (e: Throwable) { e }
            main.post {
                if (destroyed) return@post
                if (r is VerificationResult) show(r) else fail(r as Throwable)
            }
        }
    }

    private fun fail(e: Throwable) {
        statusView.text = getString(R.string.verif_error, UiMessages.error(this, e))
        statusView.setTextColor(getColor(R.color.js_error))
    }

    private fun show(r: VerificationResult) {
        MeasureSession.verification?.let { MeasureJournal.verification(r, it.profile.filters, it.intensity) }
        statusView.text = ""
        headView.setText(if (r.improved) R.string.verif_head_ok else R.string.verif_head_ko)
        headView.setTextColor(if (r.improved) getColor(R.color.js_ok) else getColor(R.color.js_warn))
        volumeView.text = if (r.volumeWarning) UiMessages.verificationVolume(this, r.volumeDeviationDb) else ""
        val c = MeasureSession.verification
        chart.setCurves(
            r.freqsHz,
            mapOf(Curve.AVERAGE to r.originalDb, Curve.TARGET to r.targetDb, Curve.AFTER to r.correctedDb),
            c?.correctionLowHz ?: 0.0, c?.correctionHighHz ?: 1e9,
        )
        legend.visibility = View.VISIBLE
        val l = Locale.getDefault()
        fun f(v: Double) = String.format(l, "%.1f", v)
        infoView.text = listOf(
            getString(R.string.verif_rms_before, f(r.rmsErrorBeforeDb)),
            getString(R.string.verif_rms_predicted, f(r.rmsErrorPredictedDb)),
            getString(R.string.verif_rms_after, f(r.rmsErrorAfterDb)),
            "",
            UiMessages.verification(this, r, c?.correctionLowHz ?: 0.0, c?.correctionHighHz ?: 0.0),
        ).joinToString("\n")
    }

    @Deprecated("API classique, pas d'AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        JournalButton.onActivityResult(this, requestCode, resultCode, data)
    }

    override fun onDestroy() {
        destroyed = true
        super.onDestroy()
    }
}
