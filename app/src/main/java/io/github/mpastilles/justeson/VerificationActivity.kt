// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import io.github.mpastilles.justeson.correction.CorrectionHub
import io.github.mpastilles.justeson.correction.VerificationResult
import io.github.mpastilles.justeson.flow.MeasureSession
import io.github.mpastilles.justeson.measure.WeightedPoint
import io.github.mpastilles.justeson.ui.Curve
import io.github.mpastilles.justeson.ui.CurveChartView
import io.github.mpastilles.justeson.ui.add
import io.github.mpastilles.justeson.ui.button
import io.github.mpastilles.justeson.ui.label
import io.github.mpastilles.justeson.ui.screen
import java.util.Locale
import kotlin.concurrent.thread

/** Résultat de la mesure de vérification : courbes avant / cible / après et écarts à la cible (US-11). */
class VerificationActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var chart: CurveChartView
    private lateinit var statusView: TextView
    private lateinit var headView: TextView
    private lateinit var infoView: TextView
    private lateinit var legend: LinearLayout
    private var destroyed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        val (sv, col) = screen()
        col.add(label(R.string.verif_title, 26f, bold = true))
        statusView = col.add(label(R.string.verif_computing), 4) as TextView
        headView = col.add(label(size = 18f, bold = true), 4) as TextView
        chart = CurveChartView(this)
        col.add(chart, 4)
        legend = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        for ((cv, res) in listOf(Curve.AVERAGE to R.string.curve_before, Curve.TARGET to R.string.curve_target, Curve.AFTER to R.string.curve_after)) {
            legend.addView(TextView(this).apply { setText(res); setTextColor(chart.colorOf(cv)); textSize = 14f })
        }
        col.add(legend, 4)
        infoView = col.add(label(size = 15f), 8) as TextView
        col.add(button(R.string.verif_back) { finish() }, 16)
        setContentView(sv)
        compute()
    }

    private fun compute() {
        val c = MeasureSession.verification
        val points = MeasureSession.entries.filter { it.valid }.map { WeightedPoint(it.slot.id.name, it.result!!, it.weight) }
        if (c == null) { fail(IllegalStateException("aucune correction à vérifier")); return }
        thread(name = "verification") {
            val r = try { CorrectionHub.verifier.verify(c, points) } catch (e: Throwable) { e }
            main.post {
                if (destroyed) return@post
                if (r is VerificationResult) show(r) else fail(r as Throwable)
            }
        }
    }

    private fun fail(e: Throwable) {
        statusView.text = getString(R.string.verif_error, e.message ?: e.javaClass.simpleName)
        statusView.setTextColor(Color.rgb(0xE5, 0x39, 0x35))
    }

    private fun show(r: VerificationResult) {
        statusView.text = ""
        headView.setText(if (r.improved) R.string.verif_head_ok else R.string.verif_head_ko)
        headView.setTextColor(if (r.improved) Color.rgb(0x2E, 0x7D, 0x32) else Color.rgb(0xE6, 0x51, 0x00))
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
            r.message,
        ).joinToString("\n")
    }

    override fun onDestroy() {
        destroyed = true
        super.onDestroy()
    }
}
