// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.app.Activity
import android.os.Bundle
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
import io.github.mpastilles.justeson.correction.FilterEditing
import io.github.mpastilles.justeson.dsp.EqFilter
import io.github.mpastilles.justeson.dsp.FilterType
import io.github.mpastilles.justeson.eq.EqEngine
import io.github.mpastilles.justeson.ui.Curve
import io.github.mpastilles.justeson.ui.CurveChartView
import io.github.mpastilles.justeson.ui.add
import io.github.mpastilles.justeson.ui.asPrimary
import io.github.mpastilles.justeson.ui.asTextButton
import io.github.mpastilles.justeson.ui.asValue
import io.github.mpastilles.justeson.ui.card
import io.github.mpastilles.justeson.ui.curveLegend
import io.github.mpastilles.justeson.ui.button
import io.github.mpastilles.justeson.ui.dp
import io.github.mpastilles.justeson.ui.label
import io.github.mpastilles.justeson.ui.labelRes
import io.github.mpastilles.justeson.ui.screen
import java.util.Locale

/** Manual editing of the correction's filters: setting of each filter, adding, deleting, back to the calculation (US-10). */
class FilterEditActivity : LocalizedActivity() {
    private class Row(var filter: EqFilter, var enabled: Boolean = true)

    private lateinit var store: CorrectionStore
    private lateinit var corr: Correction
    private val rows = ArrayList<Row>()
    private lateinit var chart: CurveChartView
    private lateinit var preampView: TextView
    private lateinit var list: LinearLayout
    private lateinit var limitView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = DeviceActions.storeFor(this, intent) ?: run { finish(); return }
        val c = store.load()
        if (c == null) { finish(); return }
        corr = c
        c.profile.filters.forEach { rows.add(Row(it)) }

        val (sv, col) = screen()
        col.add(label(R.string.edit_title, 26f, bold = true))
        col.add(label(AppMode.text(this, R.string.edit_intro_short, R.string.edit_intro), 14f))
        chart = CurveChartView(this)
        col.add(chart, 8)
        col.add(curveLegend(listOf(Curve.AVERAGE to R.string.curve_average, Curve.TARGET to R.string.curve_target,
            Curve.CORRECTION to R.string.curve_correction, Curve.PREDICTED to R.string.curve_predicted)), 8)
        preampView = col.add(label(size = 15f, bold = true).also { it.asValue(16f) }, 16) as TextView

        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.add(list, 8)

        limitView = col.add(label(R.string.edit_limit, 13f)) as TextView
        col.add(button(R.string.edit_add_peak) { add(FilterType.PEAKING) }, 16)
        col.add(button(R.string.edit_add_low) { add(FilterType.LOW_SHELF) }, 8)
        col.add(button(R.string.edit_add_high) { add(FilterType.HIGH_SHELF) }, 8)
        col.add(button(R.string.edit_reset) { reset() }.also { it.asTextButton() }, 8)
        col.add(button(R.string.edit_save) { save() }.also { it.asPrimary() }, 24)
        col.add(button(R.string.cancel) { finish() }.also { it.asTextButton() }, 8)
        setContentView(sv)
        rebuild()
        update()
    }

    private fun activeFilters() = rows.filter { it.enabled }.map { it.filter }

    private fun add(type: FilterType) {
        if (!FilterEditing.canAdd(rows.map { it.filter }, type)) return
        rows.add(Row(FilterEditing.newFilter(type)))
        rebuild()
        update()
    }

    private fun reset() {
        val orig = corr.originalProfile ?: corr.profile
        rows.clear()
        orig.filters.forEach { rows.add(Row(it)) }
        rebuild()
        update()
    }

    private fun save() {
        val filters = activeFilters()
        val orig = corr.originalProfile ?: corr.profile
        val edited = filters != orig.filters
        // Unchanged: keep exactly the original profile (preamp included).
        val profile = if (edited) FilterEditing.profileOf(filters, corr.profile.sampleRate) else orig
        val n = corr.copy(profile = profile, edited = edited, originalProfile = orig)
        try {
            store.save(n)
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.result_apply_error, UiMessages.error(this, e)), Toast.LENGTH_LONG).show()
            return
        }
        if (DeviceActions.isLive(this, intent) && EqEngine.enabled) CorrectionHub.applyLive(n)
        DeviceActions.requestRefresh(this)
        Toast.makeText(this, R.string.edit_saved, Toast.LENGTH_SHORT).show()
        finish()
    }

    /** Curves and preamp from the active filters. */
    private fun update() {
        val filters = activeFilters()
        val profile = FilterEditing.profileOf(filters, corr.profile.sampleRate)
        val shown = profile.filtersResponseDb(corr.freqsHz)
        val real = CorrectionHub.expectedDb(profile, corr.freqsHz)
        val predicted = DoubleArray(real.size) { corr.measuredDb[it] + real[it] }
        chart.setCurves(
            corr.freqsHz,
            mapOf(Curve.AVERAGE to corr.measuredDb, Curve.TARGET to corr.targetDb, Curve.CORRECTION to shown, Curve.PREDICTED to predicted),
            corr.correctionLowHz, corr.correctionHighHz,
        )
        preampView.text = getString(R.string.edit_preamp, String.format(Locale.getDefault(), "%.1f", profile.preampDb))
        val all = rows.map { it.filter }
        val full = !FilterEditing.canAdd(all, FilterType.PEAKING) || !FilterEditing.canAdd(all, FilterType.LOW_SHELF)
        limitView.visibility = if (full) View.VISIBLE else View.GONE
    }

    private fun rebuild() {
        list.removeAllViews()
        rows.forEachIndexed { i, row -> list.add(rowView(i, row), 12) }
    }

    private fun rowView(index: Int, row: Row): View {
        val box = card()
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
        head.addView(
            label(size = 16f, bold = true).apply {
                text = getString(R.string.edit_filter_title, index + 1, getString(row.filter.type.labelRes()))
            },
            LinearLayout.LayoutParams(0, -2, 1f),
        )
        head.addView(CheckBox(this).apply {
            setText(R.string.edit_enabled)
            isChecked = row.enabled
            setOnCheckedChangeListener { _, on -> row.enabled = on; update() }
        })
        box.addView(head)

        val l = Locale.getDefault()
        fun slider(max: Int, progress: Int, text: () -> String, onChange: (Int) -> Unit) {
            val tv = label(size = 14f).apply { this.text = text() }
            box.addView(tv)
            box.addView(SeekBar(this).apply {
                this.max = max
                this.progress = progress
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                        if (!fromUser) return
                        onChange(p)
                        tv.text = text()
                        update()
                    }
                    override fun onStartTrackingTouch(s: SeekBar) {}
                    override fun onStopTrackingTouch(s: SeekBar) {}
                })
            })
        }
        slider(FilterEditing.SLIDER_STEPS, FilterEditing.freqToProgress(row.filter.freqHz),
            { getString(R.string.edit_freq, String.format(l, "%.0f", row.filter.freqHz)) }) {
            row.filter = FilterEditing.clamp(row.filter.copy(freqHz = FilterEditing.progressToFreq(it)))
        }
        slider(FilterEditing.GAIN_STEPS, FilterEditing.gainToProgress(row.filter.gainDb),
            { getString(R.string.edit_gain, String.format(l, "%+.1f", row.filter.gainDb)) }) {
            row.filter = FilterEditing.clamp(row.filter.copy(gainDb = FilterEditing.progressToGain(it)))
        }
        slider(FilterEditing.SLIDER_STEPS, FilterEditing.qToProgress(row.filter.q),
            { getString(R.string.edit_q, String.format(l, "%.2f", row.filter.q)) }) {
            row.filter = FilterEditing.clamp(row.filter.copy(q = FilterEditing.progressToQ(it)))
        }
        box.addView(button(R.string.edit_remove) { rows.remove(row); rebuild(); update() }.also { it.asTextButton(); it.setTextColor(getColor(R.color.js_error)) })
        return box
    }
}
