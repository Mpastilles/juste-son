// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.TextView
import android.widget.Toast
import io.github.mpastilles.justeson.correction.Correction
import io.github.mpastilles.justeson.correction.ImportedCorrection
import io.github.mpastilles.justeson.devices.DeviceActions
import io.github.mpastilles.justeson.devices.DeviceCategory
import io.github.mpastilles.justeson.devices.DeviceKey
import io.github.mpastilles.justeson.devices.DeviceLogic
import io.github.mpastilles.justeson.devices.DeviceProfile
import io.github.mpastilles.justeson.devices.FileDeviceRegistry
import io.github.mpastilles.justeson.devices.KnownDevice
import io.github.mpastilles.justeson.devices.ProfileBackup
import io.github.mpastilles.justeson.dsp.EqProfile
import io.github.mpastilles.justeson.dsp.HeadphoneEqResult
import io.github.mpastilles.justeson.dsp.HeadphoneTarget
import io.github.mpastilles.justeson.dsp.ImportFormat
import io.github.mpastilles.justeson.dsp.ImportResult
import io.github.mpastilles.justeson.dsp.LogGrid
import io.github.mpastilles.justeson.imports.ImportFiles
import io.github.mpastilles.justeson.imports.ImportHub
import io.github.mpastilles.justeson.imports.ImportLogic
import io.github.mpastilles.justeson.imports.decodeImportedText
import io.github.mpastilles.justeson.ui.ChipKind
import io.github.mpastilles.justeson.ui.Curve
import io.github.mpastilles.justeson.ui.notice
import io.github.mpastilles.justeson.ui.CurveChartView
import io.github.mpastilles.justeson.ui.add
import io.github.mpastilles.justeson.ui.asPrimary
import io.github.mpastilles.justeson.ui.card
import io.github.mpastilles.justeson.ui.asTextButton
import io.github.mpastilles.justeson.ui.curveLegend
import io.github.mpastilles.justeson.ui.gridDp
import io.github.mpastilles.justeson.ui.button
import io.github.mpastilles.justeson.ui.describeFilters
import io.github.mpastilles.justeson.ui.dp
import io.github.mpastilles.justeson.ui.label
import io.github.mpastilles.justeson.ui.labelRes
import io.github.mpastilles.justeson.ui.screen
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Import of a file (US-14, US-15, US-16): earbud or headphone measurement (target then EQ calculation),
 * already computed profile (ParametricEQ.txt) or microphone calibration. Optional extra `device_key`: device
 * preselected for saving.
 */
class ImportActivity : LocalizedActivity() {
    private val main = Handler(Looper.getMainLooper())
    private val registry by lazy { FileDeviceRegistry.of(this) }
    private var destroyed = false
    // Live listening (sprint 5): the computed correction is applied to the current output without being saved.
    private var previewing = false
    private var saved = false
    private var job = 0

    // File and import result
    private var fileName = ""
    private var fileText = ""
    private var imported: ImportResult? = null
    private var designed: HeadphoneEqResult? = null
    private var target: HeadphoneTarget = HeadphoneTarget.HARMAN_IN_EAR_2019
    private var targetTouched = false

    // Saving
    private var selectedKey: DeviceKey? = null
    private var currentNew: DeviceKey? = null
    private var chosenCategory: DeviceCategory? = null

    private lateinit var chooseBtn: android.widget.Button
    private lateinit var statusView: TextView
    private lateinit var defaultColors: android.content.res.ColorStateList
    private lateinit var resultBox: LinearLayout
    private lateinit var targetBox: LinearLayout
    private lateinit var curvesBox: LinearLayout
    private lateinit var chart: CurveChartView
    private lateinit var rmsView: TextView
    private lateinit var liveView: TextView
    private lateinit var filtersView: TextView
    private lateinit var saveBox: LinearLayout
    private lateinit var devicesBox: LinearLayout
    private lateinit var categoryBox: LinearLayout
    private lateinit var nameInput: EditText
    private lateinit var activateCheck: CheckBox
    private lateinit var saveBtn: android.widget.Button
    private lateinit var micBox: LinearLayout
    private lateinit var micInfo: TextView

    private val targetRadios = LinkedHashMap<HeadphoneTarget, RadioButton>()
    private val deviceRadios = LinkedHashMap<DeviceKey, RadioButton>()
    private val categoryRadios = LinkedHashMap<DeviceCategory, RadioButton>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        selectedKey = DeviceActions.keyOf(intent)
        selectedKey?.let { k -> target = ImportLogic.defaultTarget(registry.get(k)?.category) }

        val (sv, col) = screen()
        col.add(label(R.string.imp_title, 26f, bold = true))
        // D50: this screen is first of all for earphones and headphones (they cannot be measured with the phone).
        col.add(notice(ChipKind.ACCENT).also { it.setText(R.string.imp_headphones_notice) }, 8)
        col.add(label(R.string.imp_intro, 14f), 8)
        col.add(GuideActivity.reviewButton(this) { Guide.IMPORT })
        chooseBtn = col.add(button(R.string.imp_choose) { pickFile() }.also { it.asPrimary() }, 12) as android.widget.Button
        // Help: where to find the measurement of one's headphones (sprint 7, Mathias's request). Collapsed by default.
        val helpCard = card().apply {
            visibility = View.GONE
            addView(label(R.string.imp_help_title, 16f, bold = true))
            addView(label(R.string.imp_help_body, 14f).apply { setTextIsSelectable(true); setPadding(0, dp(8), 0, 0) })
        }
        val helpBtn = button(R.string.imp_help_show) {}.also { it.asTextButton() }
        helpBtn.setOnClickListener {
            val open = helpCard.visibility != View.VISIBLE
            helpCard.visibility = if (open) View.VISIBLE else View.GONE
            helpBtn.setText(if (open) R.string.imp_help_hide else R.string.imp_help_show)
        }
        col.add(helpBtn, 4)
        col.add(helpCard, 4)
        statusView = col.add(label(size = 14f), 8) as TextView
        defaultColors = statusView.textColors

        resultBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        col.add(resultBox, 16)

        // Target (responses only)
        targetBox = card()
        targetBox.addView(label(R.string.imp_target_title, 18f, bold = true))
        targetBox.addView(label(R.string.imp_target_intro, 13f))
        resultBox.addView(targetBox, matchWrap(8))

        // Curves and filters
        curvesBox = card()
        curvesBox.addView(label(R.string.imp_result_title, 18f, bold = true))
        chart = CurveChartView(this)
        curvesBox.addView(chart, matchWrap(4))
        curvesBox.addView(curveLegend(
            listOf(Curve.AVERAGE to R.string.curve_average, Curve.TARGET to R.string.curve_target,
                Curve.CORRECTION to R.string.curve_correction, Curve.PREDICTED to R.string.curve_predicted),
            onToggle = { c, on -> chart.setVisible(c, on) },
        ))
        rmsView = label(size = 15f)
        curvesBox.addView(rmsView)
        liveView = label(size = 14f).apply { visibility = View.GONE }
        curvesBox.addView(liveView)
        curvesBox.addView(label(R.string.imp_filters_title, 18f, bold = true), matchWrap(8))
        filtersView = label(size = 15f)
        curvesBox.addView(filtersView)
        resultBox.addView(curvesBox, matchWrap(12))

        // Microphone calibration
        micBox = card()
        micBox.addView(label(R.string.imp_mic_title, 18f, bold = true))
        micInfo = label(size = 15f)
        micBox.addView(micInfo)
        micBox.addView(button(R.string.imp_mic_save) { saveMicCalibration() }.also { it.asPrimary() })
        resultBox.addView(micBox, matchWrap(12))

        // Saving as a profile
        saveBox = card()
        saveBox.addView(label(R.string.imp_save_title, 18f, bold = true))
        devicesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        saveBox.addView(devicesBox, matchWrap(4))
        categoryBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        categoryBox.addView(label(R.string.imp_save_category, 14f))
        for (c in listOf(DeviceCategory.EARBUDS, DeviceCategory.HEADPHONES)) {
            val rb = RadioButton(this).apply {
                setText(c.labelRes())
                setOnClickListener { chosenCategory = c; syncCategory() }
            }
            categoryRadios[c] = rb
            categoryBox.addView(rb)
        }
        saveBox.addView(categoryBox, matchWrap(8))
        saveBox.addView(label(R.string.imp_save_name, 14f), matchWrap(12))
        nameInput = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setSingleLine()
        }
        saveBox.addView(nameInput)
        activateCheck = CheckBox(this).apply { setText(R.string.imp_save_activate); isChecked = true }
        saveBox.addView(activateCheck, matchWrap(4))
        saveBtn = button(R.string.imp_save_button) { save() }.also { it.asPrimary() }
        saveBox.addView(saveBtn, matchWrap(12))
        resultBox.addView(saveBox, matchWrap(16))

        setContentView(sv)
        // D50: what this screen is for (earphones and headphones first), the first time.
        if (savedInstanceState == null) GuideActivity.showOnce(this, Guide.IMPORT)
    }

    override fun onDestroy() {
        destroyed = true
        // Left without saving: the service reapplies the saved profile of the current output.
        if (previewing && !saved) DeviceActions.requestRefresh(this)
        super.onDestroy()
    }

    private fun matchWrap(topDp: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(gridDp(topDp)) }

    // --- Choosing and reading the file --------------------------------------------------------------

    private fun pickFile() {
        val i = ImportFiles.pickIntent()
        try {
            @Suppress("DEPRECATION") startActivityForResult(i, REQ_PICK)
        } catch (e: Exception) {
            showError(getString(R.string.imp_err_read, UiMessages.error(this, e)))
        }
    }

    @Deprecated("API classique, pas d'AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (requestCode != REQ_PICK || resultCode != RESULT_OK) return
        load(uri)
    }

    private fun load(uri: Uri) {
        val my = ++job
        resultBox.visibility = View.GONE
        imported = null; designed = null
        setStatus(getString(R.string.imp_reading), false)
        chooseBtn.isEnabled = false
        thread(name = "import-read") {
            val outcome: Triple<String, String, String?> = try {
                val name = ImportFiles.displayName(this, uri)
                // Read up to the size of a backup (offered for restore below); any other file keeps its own
                // limit in the importer (TextFileImporter.MAX_CHARS, « file too big »).
                val bytes = ImportFiles.readLimited(this, uri, ImportLogic.MAX_BACKUP_BYTES)
                if (bytes == null) Triple(name, "", getString(R.string.imp_err_big, ImportLogic.MAX_FILE_BYTES / (1024 * 1024)))
                else Triple(name, decodeImportedText(bytes), null)
            } catch (e: Throwable) {
                Triple("", "", getString(R.string.imp_err_read, UiMessages.error(this, e)))
            }
            // Profile backup (Settings → Export) chosen here by mistake: offer to restore it.
            val backup = if (outcome.third == null) runCatching { ProfileBackup.read(outcome.second) }.getOrNull() else null
            if (backup != null) {
                main.post {
                    if (destroyed || my != job) return@post
                    chooseBtn.isEnabled = true
                    setStatus("", false)
                    DeviceActions.confirmRestore(this, backup) { finish() }
                }
                return@thread
            }
            val result = if (outcome.third == null) runCatching { ImportHub.importer.import(outcome.first, outcome.second) }
                .getOrElse { ImportResult.Failure(UiMessages.error(this, it)) } else null
            val detected = if (result != null && result !is ImportResult.Failure)
                runCatching { ImportHub.importer.detect(outcome.first, outcome.second) }.getOrNull() else null
            main.post {
                if (destroyed || my != job) return@post
                chooseBtn.isEnabled = true
                chooseBtn.setText(R.string.imp_choose_other)
                if (outcome.third != null) { showError(outcome.third!!); return@post }
                fileName = outcome.first; fileText = outcome.second
                onImported(result!!, detected)
            }
        }
    }

    // --- Showing the result --------------------------------------------------------------------------

    private fun setStatus(text: String, error: Boolean) {
        statusView.text = text
        if (error) statusView.setTextColor(getColor(R.color.js_error)) else statusView.setTextColor(defaultColors)
        statusView.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
    }


    private fun showError(msg: String) {
        chooseBtn.isEnabled = true
        resultBox.visibility = View.GONE
        setStatus(msg, true)
    }

    private fun formatLabel(f: ImportFormat?): Int = when (f) {
        ImportFormat.REW -> R.string.imp_format_rew
        ImportFormat.FRD -> R.string.imp_format_frd
        ImportFormat.PARAMETRIC_EQ -> R.string.imp_format_parametric
        ImportFormat.MIC_CALIBRATION -> R.string.imp_format_mic
        else -> R.string.imp_format_response
    }

    private fun onImported(r: ImportResult, detected: ImportFormat?) {
        imported = r
        if (r is ImportResult.Failure) {
            showError(getString(R.string.imp_err_import, UiMessages.importFailure(this, r)) + warningsText(UiMessages.importWarnings(this, r)))
            return
        }
        val format = when (r) {
            is ImportResult.Response -> r.format
            is ImportResult.Profile -> ImportFormat.PARAMETRIC_EQ
            is ImportResult.Calibration -> ImportFormat.MIC_CALIBRATION
            else -> detected
        }
        val head = getString(R.string.imp_file_line, fileName) + "\n" + getString(R.string.imp_format_line, getString(formatLabel(format)))
        val warn = warningsText(UiMessages.importWarnings(this, r))
        setStatus(head + warn, false)
        resultBox.visibility = View.VISIBLE

        val isResponse = r is ImportResult.Response
        val isProfile = r is ImportResult.Profile
        val isMic = r is ImportResult.Calibration
        targetBox.visibility = if (isResponse) View.VISIBLE else View.GONE
        curvesBox.visibility = if (isResponse || isProfile) View.VISIBLE else View.GONE
        micBox.visibility = if (isMic) View.VISIBLE else View.GONE
        saveBox.visibility = if (isResponse || isProfile) View.VISIBLE else View.GONE
        rmsView.visibility = if (isResponse) View.VISIBLE else View.GONE

        when (r) {
            is ImportResult.Response -> {
                buildTargets()
                compute()
            }
            is ImportResult.Profile -> showProfile(r.profile)
            is ImportResult.Calibration -> {
                var t = getString(R.string.imp_mic_info, r.response.size)
                r.sensitivityDb?.let { t += "\n" + getString(R.string.imp_mic_sens, String.format(Locale.getDefault(), "%.1f", it)) }
                micInfo.text = t
            }
            else -> {}
        }
        if (isResponse || isProfile) {
            nameInput.setText(ImportLogic.defaultProfileName(fileName, getString(R.string.imp_default_name)))
            buildDevices()
        }
    }

    private fun warningsText(w: List<String>): String =
        if (w.isEmpty()) "" else "\n\n" + getString(R.string.imp_warnings_title) + " :\n" + w.joinToString("\n") { "• $it" }

    // --- Target and calculation ----------------------------------------------------------------------

    private fun targetLabels(t: HeadphoneTarget): Pair<Int, Int> = when (t) {
        HeadphoneTarget.HARMAN_IN_EAR_2019 -> R.string.imp_t_in_ear to R.string.imp_t_in_ear_d
        HeadphoneTarget.HARMAN_IN_EAR_2019_NO_BASS -> R.string.imp_t_in_ear_nb to R.string.imp_t_in_ear_nb_d
        HeadphoneTarget.HARMAN_OVER_EAR_2018 -> R.string.imp_t_over_ear to R.string.imp_t_over_ear_d
        HeadphoneTarget.HARMAN_OVER_EAR_2018_NO_BASS -> R.string.imp_t_over_ear_nb to R.string.imp_t_over_ear_nb_d
        HeadphoneTarget.DIFFUSE_FIELD -> R.string.imp_t_diffuse to R.string.imp_t_diffuse_d
        HeadphoneTarget.FLAT -> R.string.imp_t_flat to R.string.imp_t_flat_d
    }

    private fun buildTargets() {
        // Remove the old buttons (beyond the title and the introduction).
        while (targetBox.childCount > 2) targetBox.removeViewAt(2)
        targetRadios.clear()
        val recommended = ImportLogic.defaultTarget(selectedCategory())
        for (t in ImportLogic.targetsFor(selectedCategory())) {
            val (l, d) = targetLabels(t)
            val rb = RadioButton(this).apply {
                text = getString(l) + if (t == recommended) " (" + getString(R.string.imp_target_recommended) + ")" else ""
                setOnClickListener { targetTouched = true; target = t; syncTargets(); compute() }
            }
            targetRadios[t] = rb
            targetBox.addView(rb, matchWrap(6))
            targetBox.addView(label(size = 13f).apply { setText(d); setPadding(dp(32), 0, 0, dp(4)) })
        }
        syncTargets()
    }

    private fun syncTargets() { for ((t, rb) in targetRadios) rb.isChecked = t == target }

    private fun compute() {
        val r = imported as? ImportResult.Response ?: return
        val my = ++job
        designed = null
        saveBtn.isEnabled = false
        rmsView.text = getString(R.string.imp_computing)
        filtersView.text = ""
        chart.clear()
        val t = target
        thread(name = "import-design") {
            val out = try { ImportHub.design.design(r.response, t, r.coveredLowHz, r.coveredHighHz) } catch (e: Throwable) { e }
            main.post {
                if (destroyed || my != job) return@post
                if (out is HeadphoneEqResult) showDesign(out) else {
                    val e = out as Throwable
                    rmsView.text = getString(R.string.imp_err_design, UiMessages.error(this, e))
                }
            }
        }
    }

    private fun showDesign(r: HeadphoneEqResult) {
        designed = r
        chart.setCurves(
            r.freqs,
            mapOf(Curve.AVERAGE to r.measuredDb, Curve.TARGET to r.targetDb,
                Curve.CORRECTION to r.profile.filtersResponseDb(r.freqs), Curve.PREDICTED to r.predictedDb),
            20.0, 20_000.0,
        )
        val l = Locale.getDefault()
        rmsView.text = getString(R.string.imp_rms, String.format(l, "%.1f", r.rmsErrorBeforeDb), String.format(l, "%.1f", r.rmsErrorAfterDb))
        showFilters(r.profile)
        saveBtn.isEnabled = true
        livePreview()
    }

    private fun showProfile(p: EqProfile) {
        val grid = LogGrid.create()
        val shown = p.filtersResponseDb(grid)
        chart.setCurves(grid, mapOf(Curve.CORRECTION to shown), 20.0, 20_000.0)
        showFilters(p)
        filtersView.append("\n\n" + getString(R.string.imp_profile_note))
        livePreview()
        saveBtn.isEnabled = true
    }

    private fun showFilters(p: EqProfile) {
        filtersView.text = getString(R.string.imp_preamp, String.format(Locale.getDefault(), "%+.1f", p.preampDb)) + "\n" + describeFilters(p.filters)
    }

    // --- Microphone calibration ----------------------------------------------------------------------

    private fun saveMicCalibration() {
        try {
            ImportHub.micCalibration(this).save(fileName, fileText)
            Toast.makeText(this, R.string.imp_mic_saved, Toast.LENGTH_LONG).show()
            finish()
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.imp_save_error, UiMessages.error(this, e)), Toast.LENGTH_LONG).show()
        }
    }

    // --- Device choice and saving --------------------------------------------------------------------

    private fun selectedCategory(): DeviceCategory? = selectedKey?.let { k -> registry.get(k)?.category }

    private fun buildDevices() {
        DeviceActions.ensureBuiltins(this)
        devicesBox.removeAllViews()
        deviceRadios.clear()
        val known = registry.all()
        val cur = DeviceActions.currentOutput(this)
        currentNew = cur?.key?.takeIf { k -> known.none { it.key == k } }
        val (phones, others) = known.partition { ImportLogic.isHeadphoneLike(it.category) }
        if (selectedKey != null && known.none { it.key == selectedKey } && selectedKey != currentNew) selectedKey = null
        if (known.isEmpty() && currentNew == null) {
            devicesBox.addView(label(R.string.imp_save_no_device, 14f))
        }
        fun addRow(key: DeviceKey, text: String) {
            val rb = RadioButton(this).apply {
                this.text = text
                setOnClickListener { selectedKey = key; onDeviceChosen() }
            }
            deviceRadios[key] = rb
            devicesBox.addView(rb)
        }
        val newKey = currentNew
        if (phones.isNotEmpty() || newKey != null) devicesBox.addView(label(R.string.imp_save_devices_headphones, 14f, bold = true))
        for (d in phones.sortedBy { it.name.lowercase() }) addRow(d.key, deviceText(d))
        if (newKey != null) addRow(newKey, getString(R.string.imp_save_current_new, cur!!.name))
        if (others.isNotEmpty()) devicesBox.addView(label(R.string.imp_save_devices_other, 14f, bold = true))
        for (d in others.sortedBy { it.name.lowercase() }) addRow(d.key, deviceText(d))
        onDeviceChosen(initial = true)
    }

    private fun deviceText(d: KnownDevice): String = d.name + (d.category?.let { " · " + getString(it.labelRes()) } ?: "")

    /** After a device choice: default target according to its category (if the user has not chosen), category to offer. */
    private fun onDeviceChosen(initial: Boolean = false) {
        for ((k, rb) in deviceRadios) rb.isChecked = k == selectedKey
        val category = selectedCategory()
        if (imported is ImportResult.Response && !targetTouched) {
            val t = ImportLogic.defaultTarget(category)
            val changed = t != target
            target = t
            buildTargets()
            if (changed && !initial) compute()
        }
        val noCategory = selectedKey != null && category == null
        categoryBox.visibility = if (noCategory) View.VISIBLE else View.GONE
        chosenCategory = if (noCategory) ImportLogic.categoryToSave(null, (imported as? ImportResult.Response)?.let { target }) else null
        syncCategory()
        if (!initial) livePreview()
    }

    private fun syncCategory() { for ((c, rb) in categoryRadios) rb.isChecked = c == chosenCategory }

    private fun correctionToSave(): Correction? {
        val now = System.currentTimeMillis()
        return when (val r = imported) {
            is ImportResult.Response -> designed?.let { ImportedCorrection.fromDesign(it, target, now) }
            is ImportResult.Profile -> ImportedCorrection.fromProfile(r.profile, now)
            else -> null
        }
    }

    private fun save() {
        val key = selectedKey
        if (key == null) { Toast.makeText(this, R.string.imp_save_need_device, Toast.LENGTH_SHORT).show(); return }
        val correction = correctionToSave() ?: return
        val name = nameInput.text.toString().trim().ifEmpty { getString(R.string.imp_default_name) }.take(60)
        val activate = activateCheck.isChecked
        val profile = DeviceProfile(DeviceLogic.newProfileId(), name, correction.copy(active = true))
        try {
            synchronized(registry) {
                val existing = registry.get(key)
                val device = existing ?: run {
                    val o = DeviceActions.currentOutput(this)?.takeIf { it.key == key } ?: throw AppError(AppError.Reason.DEVICE_NOT_FOUND)
                    KnownDevice(key, o.name, null, emptyList(), null, true, System.currentTimeMillis())
                }
                val category = device.category ?: chosenCategory ?: ImportLogic.categoryToSave(null, (imported as? ImportResult.Response)?.let { target })
                var next = device.copy(category = category, profiles = device.profiles + profile)
                if (activate) next = next.copy(activeProfileId = profile.id, enabled = true)
                registry.save(next)
            }
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.imp_save_error, UiMessages.error(this, e)), Toast.LENGTH_LONG).show()
            return
        }
        // Only once really saved: on failure, leaving the screen must still remove the preview.
        saved = true
        DeviceActions.requestRefresh(this)
        startActivity(DeviceActions.profileIntent(this, CorrectionActivity::class.java, key, profile.id))
        finish()
    }

    /** Applies the displayed correction to the sound if the chosen device is the current output; otherwise restores the saved profile. */
    private fun livePreview() {
        val c = correctionToSave()
        val here = selectedKey != null && DeviceActions.currentOutput(this)?.key == selectedKey
        if (c != null && here && io.github.mpastilles.justeson.eq.EqEngine.enabled) {
            io.github.mpastilles.justeson.correction.CorrectionHub.applyLive(c.copy(active = true))
            previewing = true
            liveView.setText(R.string.imp_live_on)
        } else {
            if (previewing) { DeviceActions.requestRefresh(this); previewing = false }
            liveView.setText(R.string.imp_live_off)
        }
        liveView.visibility = if (c != null) View.VISIBLE else View.GONE
    }

    companion object {
        private const val REQ_PICK = 21
    }
}
