// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import io.github.mpastilles.justeson.correction.Correction
import io.github.mpastilles.justeson.correction.CorrectionHub
import io.github.mpastilles.justeson.correction.CorrectionStore
import io.github.mpastilles.justeson.devices.DeviceActions
import io.github.mpastilles.justeson.devices.FileDeviceRegistry
import io.github.mpastilles.justeson.eq.EqEngine
import io.github.mpastilles.justeson.imports.ImportLogic
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.ui.Curve
import io.github.mpastilles.justeson.ui.CurveChartView
import io.github.mpastilles.justeson.ui.add
import io.github.mpastilles.justeson.ui.asPrimary
import io.github.mpastilles.justeson.ui.asTextButton
import io.github.mpastilles.justeson.ui.asValue
import io.github.mpastilles.justeson.ui.card
import io.github.mpastilles.justeson.ui.dp
import io.github.mpastilles.justeson.ui.curveLegend
import io.github.mpastilles.justeson.ui.button
import io.github.mpastilles.justeson.ui.describeFilters
import io.github.mpastilles.justeson.ui.label
import io.github.mpastilles.justeson.ui.screen
import java.text.DateFormat
import java.util.Date

/**
 * Réglage d'un profil d'un appareil (extras `device_key` et `profile_id`) : intensité, avant / après, courbes,
 * filtres, vérification, export, suppression (US-09, US-12).
 */
class CorrectionActivity : Activity() {
    private lateinit var store: CorrectionStore
    private var corr: Correction? = null
    /** Ce profil est celui qui est appliqué au son en ce moment (sortie courante, appareil activé, profil actif). */
    private var live = false

    private lateinit var infoView: TextView
    private lateinit var statusView: TextView
    private lateinit var intensityView: TextView
    private lateinit var seek: SeekBar
    private lateinit var holdBtn: Button
    private lateinit var chart: CurveChartView
    private lateinit var filtersView: TextView
    private lateinit var editedView: TextView
    private lateinit var verifyBtn: Button
    private lateinit var verifyNote: TextView
    private val legendBoxes = HashMap<Curve, CheckBox>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = DeviceActions.storeFor(this, intent) ?: run { finish(); return }
        val (sv, col) = screen()
        col.add(label(R.string.corr_title, 26f, bold = true))
        infoView = col.add(label(size = 14f)) as TextView

        statusView = col.add(label(size = 14f), 8) as TextView

        val intensityCard = card()
        intensityView = label(size = 18f, bold = true).also { it.asValue(18f) }
        intensityCard.addView(intensityView)
        seek = SeekBar(this).apply {
            max = 100
            minimumHeight = dp(48)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, progress: Int, fromUser: Boolean) {
                    if (fromUser) onIntensity(progress)
                }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {
                    corr?.let { runCatching { store.save(it) } }
                    DeviceActions.requestRefresh(this@CorrectionActivity)
                }
            })
        }
        intensityCard.addView(seek)
        intensityCard.addView(label(R.string.corr_intensity_hint, 13f))
        col.add(intensityCard, 16)

        holdBtn = Button(this).apply {
            setText(R.string.corr_ab_hold)
            asPrimary()
            setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { v.isPressed = true; setBypass(true) }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { v.isPressed = false; setBypass(false) }
                }
                true
            }
        }
        col.add(holdBtn, 16)
        col.add(label(R.string.corr_ab_hint, 13f))

        chart = CurveChartView(this)
        col.add(chart, 16)
        col.add(curveLegend(
            listOf(Curve.AVERAGE to R.string.curve_average, Curve.TARGET to R.string.curve_target,
                Curve.CORRECTION to R.string.curve_correction, Curve.PREDICTED to R.string.curve_predicted),
            onToggle = { c, on -> chart.setVisible(c, on) },
            onBox = { c, box -> legendBoxes[c] = box },
        ), 8)
        col.add(label(R.string.curve_band_note, 13f))

        col.add(label(R.string.corr_filters_title, 18f, bold = true), 16)
        val filtersCard = card()
        filtersView = label(size = 15f)
        filtersCard.addView(filtersView)
        col.add(filtersCard, 8)
        editedView = col.add(label(R.string.corr_edited_note, 13f)) as TextView

        col.add(button(R.string.corr_edit) { startActivity(withProfile(Intent(this, FilterEditActivity::class.java))) }, 16)
        verifyBtn = col.add(button(R.string.corr_verify) { onVerify() }, 8) as Button
        verifyNote = col.add(label(R.string.corr_import_no_verify, 13f)) as TextView
        col.add(button(R.string.corr_export) { onExport() }, 8)
        col.add(button(R.string.corr_delete) { onDelete() }.also { it.asTextButton(); it.setTextColor(getColor(R.color.js_error)) }, 16)
        setContentView(sv)
    }

    override fun onResume() {
        super.onResume()
        val c = store.load()
        if (c == null) { finish(); return }
        corr = c
        live = DeviceActions.isLive(this, intent)
        refresh()
    }

    override fun onPause() {
        // Ne jamais laisser la correction contournée en quittant l'écran.
        if (live && EqEngine.enabled) CorrectionHub.player.setBypass(false)
        super.onPause()
    }

    private fun setBypass(on: Boolean) {
        if (live && EqEngine.enabled) CorrectionHub.player.setBypass(on)
    }

    private fun refresh() {
        val c = corr ?: return
        val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(c.createdAtMs))
        val imported = c.mode == MeasureMode.IMPORT
        infoView.text = if (imported) getString(R.string.corr_import_info, date)
        else if (c.outputName.isNullOrBlank()) getString(R.string.corr_info, date)
        else getString(R.string.corr_info_output, date, c.outputName)
        // Profil importé : pas de mesure de vérification ; sans mesure (ParametricEQ), pas de courbes de mesure ni de cible.
        verifyBtn.visibility = if (imported) View.GONE else View.VISIBLE
        verifyNote.visibility = if (imported) View.VISIBLE else View.GONE
        val profileOnly = ImportLogic.isProfileOnly(c)
        for (k in listOf(Curve.AVERAGE, Curve.TARGET)) {
            (legendBoxes[k]?.parent as? View)?.visibility = if (profileOnly) View.GONE else View.VISIBLE
            chart.setVisible(k, !profileOnly && legendBoxes[k]?.isChecked != false)
        }
        val dev = DeviceActions.keyOf(intent)?.let { FileDeviceRegistry.of(this).get(it) }
        val profileName = dev?.profiles?.firstOrNull { it.id == DeviceActions.profileIdOf(intent) }?.name ?: "?"
        infoView.text = getString(R.string.corr_device_profile, dev?.name ?: "?", profileName) + "\n" + infoView.text
        statusView.setText(if (live) R.string.corr_live else R.string.corr_idle)
        seek.progress = Math.round(c.intensity * 100).toInt()
        holdBtn.isEnabled = live
        intensityView.text = getString(R.string.corr_intensity, seek.progress)
        filtersView.text = describeFilters(c.profile.filters)
        editedView.visibility = if (c.edited) View.VISIBLE else View.GONE
        drawChart()
    }

    private fun drawChart() {
        val c = corr ?: return
        val shown = c.profile.withIntensity(c.intensity).filtersResponseDb(c.freqsHz)
        val predicted = DoubleArray(shown.size) { c.measuredDb[it] + shown[it] }
        chart.setCurves(
            c.freqsHz,
            mapOf(Curve.AVERAGE to c.measuredDb, Curve.TARGET to c.targetDb, Curve.CORRECTION to shown, Curve.PREDICTED to predicted),
            c.correctionLowHz, c.correctionHighHz,
        )
    }

    private fun withProfile(i: Intent): Intent = i
        .putExtra(DeviceActions.EXTRA_DEVICE_KEY, intent.getStringExtra(DeviceActions.EXTRA_DEVICE_KEY))
        .putExtra(DeviceActions.EXTRA_PROFILE_ID, intent.getStringExtra(DeviceActions.EXTRA_PROFILE_ID))

    private fun onIntensity(percent: Int) {
        val c = corr ?: return
        val n = c.copy(intensity = percent / 100.0)
        corr = n
        intensityView.text = getString(R.string.corr_intensity, percent)
        drawChart()
        // Application en direct, seulement si ce profil est celui qui est appliqué au son.
        if (live && EqEngine.enabled) CorrectionHub.applyLive(n)
    }

    private fun onVerify() {
        if (corr == null) return
        if (corr?.mode == MeasureMode.IMPORT) return
        if (!live) {
            Toast.makeText(this, R.string.corr_verify_need_active, Toast.LENGTH_LONG).show()
            return
        }
        startActivity(withProfile(Intent(this, MeasureSetupActivity::class.java)).putExtra(MeasureSetupActivity.EXTRA_VERIFY, true))
    }

    private fun onExport() {
        startActivityForResult(
            Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain").putExtra(Intent.EXTRA_TITLE, "ParametricEQ.txt"),
            REQ_EXPORT,
        )
    }

    @Deprecated("API classique, pas d'AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri: Uri = data?.data ?: return
        if (requestCode != REQ_EXPORT || resultCode != RESULT_OK) return
        val c = corr ?: return
        try {
            val text = c.profile.withIntensity(c.intensity).toEqualizerApo()
            contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            Toast.makeText(this, R.string.corr_exported, Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.corr_export_error, e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
        }
    }

    private fun onDelete() {
        AlertDialog.Builder(this)
            .setTitle(R.string.corr_delete_title)
            .setMessage(R.string.corr_delete_body)
            .setPositiveButton(R.string.corr_delete_ok) { _, _ ->
                store.clear()
                DeviceActions.requestRefresh(this)
                finish()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private companion object {
        const val REQ_EXPORT = 10
    }
}
