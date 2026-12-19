// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import io.github.mpastilles.justeson.devices.DeviceActions
import io.github.mpastilles.justeson.devices.DeviceLogic
import io.github.mpastilles.justeson.correction.FilterConversion
import io.github.mpastilles.justeson.flow.MeasureSession
import io.github.mpastilles.justeson.safety.OutputGuard
import io.github.mpastilles.justeson.ui.asPrimary
import io.github.mpastilles.justeson.measure.RoomResult
import io.github.mpastilles.justeson.measure.TargetKind
import io.github.mpastilles.justeson.measure.WeightedPoint
import io.github.mpastilles.justeson.ui.Curve
import io.github.mpastilles.justeson.ui.CurveChartView
import io.github.mpastilles.justeson.ui.add
import io.github.mpastilles.justeson.ui.button
import io.github.mpastilles.justeson.ui.label
import io.github.mpastilles.justeson.ui.screen
import java.util.Locale
import kotlin.concurrent.thread

/** Courbes mesurées, cible, correction et filtres (US-07). */
class ResultActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var chart: CurveChartView
    private lateinit var infoView: TextView
    private lateinit var statusView: TextView
    private lateinit var copyBtn: View
    private lateinit var applyBtn: View
    private lateinit var applyNote: TextView
    private var result: RoomResult? = null
    private var target = TargetKind.ROOM
    private var job = 0
    private var destroyed = false
    private var btAsked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        target = MeasureSession.target
        val (sv, col) = screen()
        col.add(label(R.string.result_title, 26f, bold = true))
        if (MeasureSession.demo) {
            col.add(label(R.string.result_demo, 16f, bold = true).also { (it as TextView).setTextColor(Color.rgb(0xE6, 0x51, 0x00)) })
        }
        col.add(label(R.string.setup_target, 16f, bold = true), 4)
        val group = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val ids = HashMap<TargetKind, Int>()
        for ((k, res) in listOf(TargetKind.ROOM to R.string.target_room, TargetKind.FLAT to R.string.target_flat, TargetKind.CAR to R.string.target_car)) {
            val rb = RadioButton(this).apply { setText(res); id = View.generateViewId() }
            ids[k] = rb.id
            group.addView(rb)
        }
        group.check(ids.getValue(target))
        group.setOnCheckedChangeListener { _, id ->
            target = ids.entries.first { it.value == id }.key
            MeasureSession.target = target
            compute()
        }
        col.add(group)

        statusView = col.add(label(), 4) as TextView
        chart = CurveChartView(this)
        col.add(chart, 4)

        val legend = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for ((c, res) in listOf(Curve.AVERAGE to R.string.curve_average, Curve.TARGET to R.string.curve_target,
            Curve.CORRECTION to R.string.curve_correction, Curve.PREDICTED to R.string.curve_predicted)) {
            legend.addView(CheckBox(this).apply {
                setText(res)
                setTextColor(chart.colorOf(c))
                isChecked = true
                setOnCheckedChangeListener { _, on -> chart.setVisible(c, on) }
            })
        }
        col.add(legend, 4)
        col.add(label(R.string.curve_band_note, 13f))

        infoView = col.add(label(size = 15f), 8) as TextView
        applyNote = col.add(label(R.string.result_apply_replace, 14f), 12) as TextView
        applyNote.visibility = View.GONE
        applyBtn = col.add(button(R.string.result_apply) { applyCorrection() }.also { it.asPrimary() }, 4)
        applyBtn.visibility = View.GONE
        copyBtn = col.add(button(R.string.result_copy) { copyProfile() }, 12)
        copyBtn.visibility = View.GONE
        applyBtn.visibility = View.GONE
        applyNote.visibility = View.GONE
        setContentView(sv)
        compute()
    }

    private fun compute() {
        val my = ++job
        statusView.setTextColor(infoView.textColors)
        statusView.setText(R.string.result_computing)
        val points = MeasureSession.entries.filter { it.valid }.map { WeightedPoint(it.slot.id.name, it.result!!, it.weight) }
        val mode = MeasureSession.mode
        val analyzer = MeasureSession.analyzer
        val t = target
        thread(name = "analyse") {
            val r = try { analyzer.analyse(points, t, mode) } catch (e: Throwable) { e }
            main.post {
                if (destroyed || my != job) return@post
                if (r is RoomResult) show(r) else fail(r as Throwable)
            }
        }
    }

    private fun fail(e: Throwable) {
        result = null
        chart.setData(null)
        copyBtn.visibility = View.GONE
        applyBtn.visibility = View.GONE
        applyNote.visibility = View.GONE
        infoView.text = ""
        statusView.text = getString(R.string.result_error, e.message ?: e.javaClass.simpleName)
        statusView.setTextColor(Color.rgb(0xE5, 0x39, 0x35))
    }

    private fun show(r: RoomResult) {
        result = r
        statusView.text = ""
        chart.setData(r)
        copyBtn.visibility = View.VISIBLE
        applyBtn.visibility = View.VISIBLE
        applyNote.text = getString(R.string.result_apply_replace, OutputGuard.current(this).name)
        applyNote.visibility = View.VISIBLE
        val l = Locale.getDefault()
        fun f(v: Double) = String.format(l, "%.1f", v)
        val sb = StringBuilder()
        sb.append(getString(R.string.result_preamp, f(r.preampDb))).append("\n\n")
        sb.append(getString(R.string.result_filters)).append('\n')
        if (r.filters.isEmpty()) sb.append(getString(R.string.none)).append('\n')
        r.filters.forEachIndexed { i, fl ->
            sb.append(String.format(l, "%d. %s  %.0f Hz  %+.1f dB  Q %.2f\n", i + 1, fl.type, fl.freqHz, fl.gainDb, fl.q))
        }
        sb.append('\n').append(getString(R.string.result_rms, f(r.rmsErrorBeforeDb), f(r.rmsErrorAfterDb)))
        r.speakerLowCutoffHz?.let { sb.append("\n").append(getString(R.string.result_cutoff, String.format(l, "%.0f", it))) }
        sb.append("\n\n").append(getString(if (r.micCalibrated) R.string.eng_mic_calibrated else R.string.result_uncalibrated, String.format(l, "%.0f", r.correctionLowHz), String.format(l, "%.0f", r.correctionHighHz)))
        infoView.text = sb.toString()
    }

    /**
     * Enregistre la correction calculée comme nouveau profil de l'appareil en sortie, le rend actif, demande au
     * service de l'appliquer, puis ouvre l'écran du profil. Pour un appareil Bluetooth, l'autorisation
     * BLUETOOTH_CONNECT est d'abord expliquée et demandée (refusée : on continue, en mode dégradé).
     */
    private fun applyCorrection() {
        if (result == null) return
        val o = OutputGuard.current(this)
        val bluetooth = DeviceLogic.keyOf(o.type, o.address)?.kind == io.github.mpastilles.justeson.devices.OutputKind.BLUETOOTH ||
            o.btPermissionMissing
        if (bluetooth && DeviceActions.needsBluetoothPermission(this) && !btAsked) {
            btAsked = true
            DeviceActions.explainAndRequestBluetooth(this, REQ_BT) { saveAndOpen() }
        } else {
            saveAndOpen()
        }
    }

    private fun saveAndOpen() {
        val r = result ?: return
        val added = try {
            val c = FilterConversion.correctionOf(
                r, MeasureSession.mode, target, MeasureSession.entries.size,
                OutputGuard.current(this).name, System.currentTimeMillis(),
            )
            DeviceActions.addProfileToCurrentOutput(this, c, getString(R.string.profile_default_name, 0).substringBeforeLast(" "), System.currentTimeMillis())
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.result_apply_error, e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
            return
        }
        if (added == null) {
            Toast.makeText(this, R.string.result_unidentified, Toast.LENGTH_LONG).show()
            return
        }
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 3)
        }
        DeviceActions.requestRefresh(this)
        startActivity(DeviceActions.profileIntent(this, CorrectionActivity::class.java, added.first, added.second.id))
    }

    @Deprecated("API classique, pas d'AndroidX")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        @Suppress("DEPRECATION")
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_BT) saveAndOpen() // accordée ou refusée : on enregistre dans les deux cas
    }

    private fun copyProfile() {
        val r = result ?: return
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Equalizer APO", r.equalizerApoText))
        Toast.makeText(this, R.string.result_copied, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        destroyed = true
        super.onDestroy()
    }

    private companion object {
        const val REQ_BT = 4
    }
}
