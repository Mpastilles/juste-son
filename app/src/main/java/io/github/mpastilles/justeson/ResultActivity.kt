// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import io.github.mpastilles.justeson.devices.DeviceActions
import io.github.mpastilles.justeson.devices.DeviceLogic
import io.github.mpastilles.justeson.correction.FilterConversion
import io.github.mpastilles.justeson.dsp.LevelConsistency
import io.github.mpastilles.justeson.flow.MeasureSession
import io.github.mpastilles.justeson.safety.OutputGuard
import io.github.mpastilles.justeson.ui.withIcon
import io.github.mpastilles.justeson.ui.ChipKind
import io.github.mpastilles.justeson.ui.asPrimary
import io.github.mpastilles.justeson.ui.card
import io.github.mpastilles.justeson.ui.curveLegend
import io.github.mpastilles.justeson.ui.notice
import io.github.mpastilles.justeson.measure.RoomResult
import io.github.mpastilles.justeson.measure.TargetKind
import io.github.mpastilles.justeson.measure.MeasureJournal
import io.github.mpastilles.justeson.measure.WeightedPoint
import io.github.mpastilles.justeson.ui.JournalButton
import io.github.mpastilles.justeson.ui.Curve
import io.github.mpastilles.justeson.ui.CurveChartView
import io.github.mpastilles.justeson.ui.HomeButton
import io.github.mpastilles.justeson.ui.add
import io.github.mpastilles.justeson.ui.asTextButton
import io.github.mpastilles.justeson.ui.button
import io.github.mpastilles.justeson.ui.label
import io.github.mpastilles.justeson.ui.screen
import java.util.Locale
import kotlin.concurrent.thread

/** Measured curves, target, correction and filters (US-07). */
class ResultActivity : LocalizedActivity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var chart: CurveChartView
    private lateinit var band: io.github.mpastilles.justeson.ui.BandCard
    private lateinit var infoView: TextView
    private lateinit var statusView: TextView
    /** Non-blocking warning: level too variable between the points (volume changed?). */
    private lateinit var levelView: TextView
    private lateinit var levelOkBtn: Button
    private lateinit var copyBtn: View
    private lateinit var applyBtn: View
    private lateinit var applyNote: TextView
    private var result: RoomResult? = null
    private var target = TargetKind.ROOM
    private var job = 0
    private var destroyed = false
    private var btAsked = false

    override fun onResume() {
        super.onResume()
        // The profile just added was deleted from its screen (D58): "Undo" here, where that screen returns.
        io.github.mpastilles.justeson.devices.DeviceActions.showPendingUndo(this, null) {}
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Process killed by the system during the measurement: the session (memory only) is gone.
        if (MeasureSession.lost) { MeasureSession.leaveLost(this); return }
        target = MeasureSession.target
        val (sv, col) = screen()
        col.add(HomeButton.beside(label(R.string.result_title, 26f, bold = true)) { leaveHome() })
        if (MeasureSession.demo) {
            col.add(notice(ChipKind.WARN).also { it.setText(R.string.result_demo) }, 8)
        }
        statusView = col.add(label(), 4) as TextView
        levelView = col.add(notice(ChipKind.WARN), 8) as TextView
        // Level deviations due to the positions only (points further from the speaker…): the user says so, the
        // warning goes. Informs only: the correction does not change.
        levelOkBtn = col.add(button(R.string.point_level_confirm) {
            MeasureSession.confirmVolume()
            levelView.text = ""
            levelOkBtn.visibility = View.GONE
        }.also { it.asTextButton(); it.visibility = View.GONE }) as Button
        chart = CurveChartView(this)
        col.add(chart, 8)
        UiMessages.bassLimit()?.let { id -> col.add(notice(ChipKind.NEUTRAL).also { it.setText(id) }, 8) }  // D82

        col.add(curveLegend(
            listOf(Curve.AVERAGE to R.string.curve_average, Curve.TARGET to R.string.curve_target,
                Curve.CORRECTION to R.string.curve_correction, Curve.PREDICTED to R.string.curve_predicted),
            onToggle = { c, on -> chart.setVisible(c, on) },
        ), 8)
        col.add(label(AppMode.text(this, R.string.curve_band_note_short, R.string.curve_band_note), 13f))
        // Why the correction stops where it stops (D51).
        band = io.github.mpastilles.justeson.ui.BandCard(this)
        col.add(band.view, 16)

        col.add(label(R.string.setup_target, 18f, bold = true), 16)
        val group = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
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
        col.add(card().also { it.addView(group) }, 8)

        val infoCard = card()
        infoView = label(size = 15f)
        infoCard.addView(infoView)
        col.add(infoCard, 16)
        applyNote = col.add(label(R.string.result_apply_replace, 14f), 16) as TextView
        applyNote.visibility = View.GONE
        applyBtn = col.add(button(R.string.result_apply) { applyCorrection() }.also { it.asPrimary() }, 8)
        applyBtn.visibility = View.GONE
        copyBtn = col.add(button(R.string.result_copy) { copyProfile() }.withIcon(R.drawable.ic_share), 8)
        copyBtn.visibility = View.GONE
        if (!MeasureJournal.isEmpty) col.add(JournalButton.create(this), 8)
        col.add(HomeButton.atEnd(this) { leaveHome() }, 8)
        setContentView(sv)
        compute()
    }

    /** Home screen; asks first if nothing was saved, as the measured points only live in memory. */
    private fun leaveHome() {
        if (MeasureSession.demo || MeasureSession.saved) { HomeButton.go(this); return }
        android.app.AlertDialog.Builder(this)
            .setTitle(R.string.result_home_title)
            .setMessage(R.string.result_home_text)
            .setPositiveButton(R.string.back_home) { _, _ -> HomeButton.go(this) }
            .setNegativeButton(R.string.cancel, null)
            .show()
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
        band.set(null as RoomResult?)
        copyBtn.visibility = View.GONE
        applyBtn.visibility = View.GONE
        applyNote.visibility = View.GONE
        infoView.text = ""
        levelView.text = ""
        levelOkBtn.visibility = View.GONE
        statusView.text = getString(R.string.result_error, UiMessages.error(this, e))
        statusView.setTextColor(getColor(R.color.js_error))
    }

    private fun show(r: RoomResult) {
        if (!MeasureSession.demo) MeasureJournal.result(r)
        result = r
        statusView.text = ""
        // Volume check between points (DefaultRoomAnalyzer.levelCheck): informs only; hidden once the user has
        // confirmed that the volume did not change for every deviating point.
        val levelWarn = r.levelWarning && MeasureSession.unconfirmedLevelWarning()
        levelView.text = if (levelWarn)
            UiMessages.resultLevel(this, LevelConsistency.MAX_DEVIATION_DB, r.maxLevelDeviationDb) else ""
        levelOkBtn.visibility = if (levelWarn) View.VISIBLE else View.GONE
        chart.setData(r)
        band.set(r)
        // Export in Expert mode only (D55).
        copyBtn.visibility = if (AppMode.expert(this)) View.VISIBLE else View.GONE
        applyBtn.visibility = View.VISIBLE
        applyNote.text = getString(R.string.result_apply_replace, MeasureSession.measuredName() ?: OutputGuard.current(this).name)
        applyNote.visibility = View.VISIBLE
        // Normal mode (D55): only where the correction acts; the figures and the band card in Expert mode.
        if (!AppMode.expert(this)) {
            infoView.text = getString(R.string.result_band_short,
                io.github.mpastilles.justeson.ui.BandChartView.hz(this, r.correctionLowHz),
                io.github.mpastilles.justeson.ui.BandChartView.hz(this, r.correctionHighHz))
            return
        }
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
        // Band reduced by a too noisy measurement (reliable band of the points, see DefaultRoomAnalyzer).
        if (r.reliableBandRestricted) sb.append("\n").append(getString(
            if (r.reliableBandFallback) R.string.result_reliable_fallback else R.string.result_reliable_band,
            String.format(l, "%.0f", r.reliableLowHz), String.format(l, "%.0f", r.reliableHighHz),
        ))
        sb.append("\n\n").append(getString(if (r.micCalibrated) R.string.eng_mic_calibrated else R.string.result_uncalibrated, String.format(l, "%.0f", r.correctionLowHz), String.format(l, "%.0f", r.correctionHighHz)))
        infoView.text = sb.toString()
    }

    /**
     * Saves the computed correction as a new profile of the output device, makes it active, asks the
     * service to apply it, then opens the profile screen. For a Bluetooth device, the BLUETOOTH_CONNECT
     * permission is first explained and requested (refused: continue, in degraded mode).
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
        // The correction belongs to the measured output: never saved on another one (speaker switched off…).
        when (MeasureSession.outputMatch(DeviceActions.currentKey(this))) {
            MeasureSession.OutputMatch.SAME -> {}
            MeasureSession.OutputMatch.OTHER -> {
                Toast.makeText(this, getString(R.string.result_other_output, MeasureSession.measuredName().orEmpty(), OutputGuard.current(this).name), Toast.LENGTH_LONG).show()
                return
            }
            MeasureSession.OutputMatch.MIXED -> {
                Toast.makeText(this, R.string.result_mixed_outputs, Toast.LENGTH_LONG).show()
                return
            }
        }
        val added = try {
            val c = FilterConversion.correctionOf(
                r, MeasureSession.mode, target, MeasureSession.validCount,  // points measured, not planned
                MeasureSession.measuredName() ?: OutputGuard.current(this).name, System.currentTimeMillis(),
                io.github.mpastilles.justeson.flow.PointWeights.of(MeasureSession.entries),
            )
            DeviceActions.addProfileToCurrentOutput(this, c, getString(R.string.profile_default_name, 0).substringBeforeLast(" "), System.currentTimeMillis())
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.result_apply_error, UiMessages.error(this, e)), Toast.LENGTH_LONG).show()
            return
        }
        if (added == null) {
            Toast.makeText(this, R.string.result_unidentified, Toast.LENGTH_LONG).show()
            return
        }
        MeasureSession.saved = true
        DeviceActions.requestRefresh(this)
        startActivity(DeviceActions.profileIntent(this, CorrectionActivity::class.java, added.first, added.second.id).putExtra(CorrectionActivity.EXTRA_JUST_SAVED, true))
    }

    @Deprecated("API classique, pas d'AndroidX")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        @Suppress("DEPRECATION")
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_BT) saveAndOpen() // granted or refused: save in both cases
    }

    private fun copyProfile() {
        val r = result ?: return
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Equalizer APO", r.equalizerApoText))
        Toast.makeText(this, R.string.result_copied, Toast.LENGTH_SHORT).show()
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

    private companion object {
        const val REQ_BT = 4
    }
}
