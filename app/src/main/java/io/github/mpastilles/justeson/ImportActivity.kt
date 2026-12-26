// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.app.Activity
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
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
import io.github.mpastilles.justeson.ui.withIcon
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
    private var shownRows: List<Any?>? = null
    /** Opened for a device (D77): only its name is shown, the list on request. */
    private var listOpen = false

    // Headphones connected or disconnected while the screen is shown: device list read again, once the output has
    // settled, then once more after the engine has saved a new device (same delays as DevicesActivity).
    private val reread = Runnable { if (!destroyed && saveBox.visibility == View.VISIBLE) buildDevices(keep = true) }
    private val devicesChanged = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = rereadSoon()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = rereadSoon()
    }

    private fun rereadSoon() {
        main.removeCallbacks(reread)
        main.postDelayed(reread, 700)
        main.postDelayed(reread, 2_200)
    }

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
    private lateinit var connectNotice: TextView
    private lateinit var chosenBox: LinearLayout
    private lateinit var chosenName: TextView
    private lateinit var listBox: LinearLayout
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
        listOpen = selectedKey == null
        selectedKey?.let { k -> target = ImportLogic.defaultTarget(registry.get(k)?.category) }

        val (sv, col) = screen()
        col.add(GuideActivity.withHelp(label(R.string.imp_title, 26f, bold = true)) { resultGuide() ?: Guide.IMPORT })
        // D50: this screen is first of all for earphones and headphones (they cannot be measured with the phone).
        col.add(notice(ChipKind.ACCENT).also { it.setText(R.string.imp_headphones_notice) }, 8)
        col.add(label(R.string.imp_intro, 14f).expertOnly(), 8)
        chooseBtn = col.add(button(R.string.imp_choose) { pickFile() }.also { it.asPrimary() }, 12) as android.widget.Button
        // Help: where to find the measurement of one's headphones (sprint 7, Mathias's request). Collapsed by default.
        val helpCard = card().apply {
            visibility = View.GONE
            addView(label(R.string.imp_help_title, 16f, bold = true))
            addView(label(AppMode.text(this@ImportActivity, R.string.imp_help_body_short, R.string.imp_help_body), 14f).apply { setTextIsSelectable(true); setPadding(0, dp(8), 0, 0) })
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
        targetBox.addView(label(R.string.imp_target_intro, 13f).expertOnly())
        resultBox.addView(targetBox, matchWrap(8))

        // Curves and filters
        curvesBox = card()
        curvesBox.addView(label(R.string.imp_result_title, 18f, bold = true))
        chart = CurveChartView(this)
        curvesBox.addView(chart, matchWrap(4))
        UiMessages.bassLimit()?.let { id -> curvesBox.addView(notice(ChipKind.NEUTRAL).also { it.setText(id) }, matchWrap(8)) }  // D82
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
        // A calibration is loaded in a single place: the tools of the home screen, Expert mode (D55).
        micBox.addView(label(R.string.imp_mic_elsewhere, 14f).apply { setPadding(0, dp(8), 0, 0) })
        resultBox.addView(micBox, matchWrap(12))

        // Saving as a profile
        saveBox = card()
        saveBox.addView(label(R.string.imp_save_title, 18f, bold = true))
        chosenBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        chosenName = label(size = 16f, bold = true)
        chosenBox.addView(chosenName)
        chosenBox.addView(button(R.string.imp_save_change) { listOpen = true; showDeviceChoice() }.also { it.asTextButton() }, matchWrap(4))
        saveBox.addView(chosenBox, matchWrap(8))
        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        saveBox.addView(listBox, matchWrap(8))
        connectNotice = notice(ChipKind.WARN)
        listBox.addView(connectNotice, matchWrap(0))
        listBox.addView(button(R.string.dev_refresh) { refreshDevices() }.withIcon(R.drawable.ic_refresh), matchWrap(8))
        devicesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        listBox.addView(devicesBox, matchWrap(4))
        categoryBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        categoryBox.addView(label(R.string.imp_save_category, 14f))
        for (c in listOf(DeviceCategory.EARBUDS, DeviceCategory.HEADPHONES)) {
            val rb = RadioButton(this).apply {
                setText(c.labelRes())
                setOnClickListener { chosenCategory = c; syncCategory(); followCategory() }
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

    override fun onResume() {
        super.onResume()
        // Registering calls onAudioDevicesAdded at once: headphones connected from the system settings are seen on return.
        getSystemService(AudioManager::class.java).registerAudioDeviceCallback(devicesChanged, main)
    }

    override fun onPause() {
        super.onPause()
        getSystemService(AudioManager::class.java).unregisterAudioDeviceCallback(devicesChanged)
        main.removeCallbacks(reread)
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
        // What to do with this file, before saving it (first time, then behind the "?").
        resultGuide()?.let { GuideActivity.showOnce(this, it) }
    }

    /** Guide of the file on screen: headphone measurement or ready-made profile; null if neither. */
    private fun resultGuide(): Guide? = when (imported) {
        is ImportResult.Response -> Guide.HEADPHONES
        is ImportResult.Profile -> Guide.HEADPHONES_READY
        else -> null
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
            // Description of each target in Expert mode only (D55).
            if (AppMode.expert(this)) targetBox.addView(label(size = 13f).apply { setText(d); setPadding(dp(32), 0, 0, dp(4)) })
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

    // --- Device choice and saving --------------------------------------------------------------------

    /** Type of the chosen device: the saved one, otherwise the one being chosen on this screen. */
    private fun selectedCategory(): DeviceCategory? = selectedKey?.let { k -> registry.get(k)?.category ?: chosenCategory }

    /**
     * "Refresh" button: saves the current output if it is unknown (as in "My devices"), then reads the list again.
     * Bluetooth permission requested first if it is missing: without it the device cannot be identified reliably.
     */
    private fun refreshDevices() {
        if (DeviceActions.needsBluetoothPermission(this)) DeviceActions.explainAndRequestBluetooth(this, REQ_BT) { discoverAndBuild() }
        else discoverAndBuild()
    }

    private fun discoverAndBuild() {
        DeviceActions.currentOutput(this)?.let { DeviceLogic.discover(it, registry, System.currentTimeMillis()) }
        buildDevices(keep = true)
        rereadSoon()
    }

    @Deprecated("API classique, pas d'AndroidX")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        @Suppress("DEPRECATION")
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_BT) discoverAndBuild()
    }

    /** Device list. [keep]: read again on the same import, the choices already made are kept. */
    private fun buildDevices(keep: Boolean = false) {
        DeviceActions.ensureBuiltins(this)
        val known = registry.all()
        val cur = DeviceActions.currentOutput(this)
        currentNew = cur?.key?.takeIf { k -> known.none { it.key == k } }
        val fresh = known.filter { it.category == null }.sortedByDescending { it.firstSeenMs }
        val (phones, others) = known.filter { it.category != null }.partition { ImportLogic.isHeadphoneLike(it.category) }
        if (selectedKey != null && known.none { it.key == selectedKey } && selectedKey != currentNew) selectedKey = null
        val connected = ImportLogic.headphonesConnected(cur?.key?.kind, known.firstOrNull { it.key == cur?.key }?.category)
        connectNotice.text = if (connected) "" else getString(R.string.imp_save_connect)
        // Same list as on screen: views left alone (scroll position, screen reader focus).
        val rows = listOf(known.map { Triple(it.key, it.name, it.category) }, cur?.key, cur?.name)
        if (keep && rows == shownRows) { onDeviceChosen(keep = true); return }
        shownRows = rows
        devicesBox.removeAllViews()
        deviceRadios.clear()
        fun addRow(key: DeviceKey, text: String) {
            val rb = RadioButton(this).apply {
                this.text = text
                setOnClickListener { selectedKey = key; onDeviceChosen() }
            }
            deviceRadios[key] = rb
            devicesBox.addView(rb)
        }
        val newKey = currentNew
        fun rowText(d: KnownDevice) = deviceText(d) + if (d.key == cur?.key) " · " + getString(R.string.dev_current_badge) else ""
        // Devices without a type first: those are the headphones just connected, their type is chosen below the list.
        if (fresh.isNotEmpty() || newKey != null) devicesBox.addView(label(R.string.imp_save_devices_new, 14f, bold = true))
        if (newKey != null) addRow(newKey, getString(R.string.imp_save_current_new, cur!!.name))
        for (d in fresh) addRow(d.key, rowText(d))
        if (phones.isNotEmpty()) devicesBox.addView(label(R.string.imp_save_devices_headphones, 14f, bold = true))
        for (d in phones.sortedBy { it.name.lowercase() }) addRow(d.key, rowText(d))
        if (others.isNotEmpty()) devicesBox.addView(label(R.string.imp_save_devices_other, 14f, bold = true))
        for (d in others.sortedBy { it.name.lowercase() }) addRow(d.key, rowText(d))
        onDeviceChosen(initial = !keep, keep = keep)
    }

    private fun deviceText(d: KnownDevice): String = d.name + (d.category?.let { " · " + getString(it.labelRes()) } ?: "")

    /** One device, given by the screen that opened this one, or the whole list. */
    private fun showDeviceChoice() {
        val d = selectedKey?.let { registry.get(it) }
        if (d == null) listOpen = true
        chosenName.text = d?.let { deviceText(it) } ?: ""
        chosenBox.visibility = if (listOpen) View.GONE else View.VISIBLE
        listBox.visibility = if (listOpen) View.VISIBLE else View.GONE
    }

    /** After a device choice: default target according to its category (if the user has not chosen), category to offer. */
    private fun onDeviceChosen(initial: Boolean = false, keep: Boolean = false) {
        for ((k, rb) in deviceRadios) rb.isChecked = k == selectedKey
        showDeviceChoice()
        val noCategory = selectedKey != null && selectedKey?.let { registry.get(it)?.category } == null
        if (!keep || !noCategory) chosenCategory = null
        followCategory()
        categoryBox.visibility = if (noCategory) View.VISIBLE else View.GONE
        if (noCategory && chosenCategory == null)
            chosenCategory = ImportLogic.categoryToSave(null, (imported as? ImportResult.Response)?.let { target })
        syncCategory()
        // List read again during a calculation: the preview is updated at the end of the calculation.
        if (!initial && !(keep && correctionToSave() == null)) livePreview()
    }

    /** Default target of the chosen device's type, unless the user has chosen a target. */
    private fun followCategory() {
        if (imported !is ImportResult.Response || targetTouched) return
        val t = ImportLogic.defaultTarget(selectedCategory())
        val changed = t != target
        target = t
        if (changed || targetRadios.keys.firstOrNull() != t) buildTargets()
        if (changed) compute()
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
        if (key == null) { Toast.makeText(this, if (connectNotice.text.isEmpty()) R.string.imp_save_need_device else R.string.imp_save_need_connect, Toast.LENGTH_LONG).show(); return }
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
        startActivity(DeviceActions.profileIntent(this, CorrectionActivity::class.java, key, profile.id).putExtra(CorrectionActivity.EXTRA_JUST_SAVED, true))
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
        private const val REQ_BT = 22
    }
}
