// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import io.github.mpastilles.justeson.correction.Correction
import io.github.mpastilles.justeson.correction.CorrectionHub
import io.github.mpastilles.justeson.correction.CorrectionRetarget
import io.github.mpastilles.justeson.correction.CorrectionStore
import io.github.mpastilles.justeson.devices.DeviceActions
import io.github.mpastilles.justeson.devices.DeviceCategory
import io.github.mpastilles.justeson.devices.FileDeviceRegistry
import io.github.mpastilles.justeson.eq.EqEngine
import io.github.mpastilles.justeson.imports.ImportLogic
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.TargetKind
import io.github.mpastilles.justeson.ui.ChipKind
import io.github.mpastilles.justeson.ui.notice
import io.github.mpastilles.justeson.ui.withIcon
import io.github.mpastilles.justeson.ui.caption
import io.github.mpastilles.justeson.ui.col
import io.github.mpastilles.justeson.ui.Haptic
import io.github.mpastilles.justeson.ui.haptic
import io.github.mpastilles.justeson.ui.Curve
import io.github.mpastilles.justeson.ui.HomeButton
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
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Settings of a device profile (extras `device_key` and `profile_id`): intensity, before / after, target sound (D35),
 * curves, filters, verification, export, deletion (US-09, US-12).
 *
 * Target sound: the profile is recalculated in the background from the saved measurement ([CorrectionRetarget]) and shown
 * as a preview (heard live if this profile is applied right now). Nothing is saved before "Save this
 * target sound"; "Cancel" or leaving the screen restores the saved profile.
 */
class CorrectionActivity : LocalizedActivity() {
    private lateinit var store: CorrectionStore
    /** Saved profile. */
    private var saved: Correction? = null
    /** Displayed profile: the saved one, or the preview of another target sound. */
    private var corr: Correction? = null
    /** This profile is the one applied to the sound right now (current output, device enabled, active profile). */
    private var live = false
    private var category: DeviceCategory? = null

    // Target sound: preview in progress, calculation requested (only the latest request counts), warning already given.
    private var previewing = false
    private var previewExact = true
    private var pendingTarget: TargetKind? = null
    private var job = 0
    private var warnedEdited = false
    private var destroyed = false
    private val main = Handler(Looper.getMainLooper())

    private lateinit var infoView: TextView
    private lateinit var statusView: TextView
    /** The phone only applies part of the correction (D79). */
    private lateinit var partlyView: TextView
    private lateinit var bassView: TextView
    private val partlyCheck = Runnable { if (!destroyed) refreshPartly() }
    private lateinit var intensityView: TextView
    private lateinit var seek: SeekBar
    private lateinit var holdBtn: Button
    private lateinit var chart: CurveChartView
    private lateinit var band: io.github.mpastilles.justeson.ui.BandCard
    private lateinit var filtersView: TextView
    private lateinit var editedView: TextView
    /** Weights of the points when they were changed (expert option, D52). */
    private lateinit var weightsView: TextView
    private lateinit var verifyBtn: Button
    private lateinit var verifyNote: TextView
    private val legendBoxes = HashMap<Curve, CheckBox>()

    private lateinit var targetCard: LinearLayout
    private lateinit var targetList: LinearLayout
    private lateinit var targetIntro: TextView
    private lateinit var targetNone: TextView
    private lateinit var targetRms: TextView
    private lateinit var targetState: TextView
    private lateinit var targetLegacy: TextView
    private lateinit var targetButtons: LinearLayout
    private val targetRadios = LinkedHashMap<TargetKind, RadioButton>()
    private var builtTargets: List<TargetKind>? = null

    /** Notification permission still to ask, and guide of this screen covering it on the first onResume (D70). */
    private var askNotifications = false
    private var guideOnTop = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = DeviceActions.storeFor(this, intent) ?: run { finish(); return }
        val (sv, col) = screen()
        val goHome = { if (!busy()) HomeButton.go(this) }
        col.add(HomeButton.beside(GuideActivity.withHelp(label(R.string.corr_title, 26f, bold = true)) { Guide.forProfile(store.load()) }, goHome))
        infoView = col.add(label(size = 14f)) as TextView

        statusView = col.add(label(size = 14f), 8) as TextView
        partlyView = col.add(notice(ChipKind.WARN).also { it.setText(R.string.eq_partly_applied) }, 8) as TextView
        bassView = col.add(notice(ChipKind.NEUTRAL).also { it.visibility = View.GONE }, 8) as TextView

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
                    // The intensity is saved on the saved profile, even during a target sound preview.
                    saved?.let { runCatching { store.save(it) } }
                    if (!previewing) DeviceActions.requestRefresh(this@CorrectionActivity)
                }
            })
        }
        intensityCard.addView(seek)
        intensityCard.addView(label(R.string.corr_intensity_hint, 13f).expertOnly())
        col.add(intensityCard, 16)

        holdBtn = Button(this).apply {
            setText(R.string.corr_ab_hold)
            asPrimary()
            withIcon(R.drawable.ic_hearing)
            setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { v.isPressed = true; v.haptic(Haptic.PRESS); setBypass(true) }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { v.isPressed = false; v.haptic(Haptic.RELEASE); setBypass(false) }
                }
                true
            }
        }
        col.add(holdBtn, 16)
        col.add(label(R.string.corr_ab_hint, 13f).expertOnly())

        buildTargetCard(col)

        chart = CurveChartView(this)
        col.add(chart, 16)
        col.add(curveLegend(
            listOf(Curve.AVERAGE to R.string.curve_average, Curve.TARGET to R.string.curve_target,
                Curve.CORRECTION to R.string.curve_correction, Curve.PREDICTED to R.string.curve_predicted),
            onToggle = { c, on -> chart.setVisible(c, on) },
            onBox = { c, box -> legendBoxes[c] = box },
        ), 8)
        col.add(label(AppMode.text(this, R.string.curve_band_note_short, R.string.curve_band_note), 13f))
        // Why the correction stops where it stops (D51).
        band = io.github.mpastilles.justeson.ui.BandCard(this)
        col.add(band.view.expertOnly(), 16)

        // Next step of the path (D78): check the result, before the technical part.
        verifyBtn = col.add(button(R.string.corr_verify) { if (!busy()) onVerify() }.withIcon(R.drawable.ic_verified), 16) as Button
        verifyNote = col.add(label(R.string.corr_import_no_verify, 13f)) as TextView

        // Filters, export and technical notes in Expert mode only (D55); the filters stay editable in both.
        col.add(label(R.string.corr_filters_title, 18f, bold = true).expertOnly(), 16)
        val filtersCard = card()
        filtersView = label(size = 15f)
        filtersCard.addView(filtersView)
        col.add(filtersCard.expertOnly(), 8)
        editedView = col.add(label(R.string.corr_edited_note, 13f)) as TextView
        weightsView = col.add(label(size = 13f)) as TextView

        col.add(button(R.string.corr_edit) { if (!busy()) startActivity(withProfile(Intent(this, FilterEditActivity::class.java))) }.withIcon(R.drawable.ic_tune), 16)
        col.add(button(R.string.corr_export) { if (!busy()) onExport() }.withIcon(R.drawable.ic_share).expertOnly(), 8)
        col.add(caption(R.string.corr_export_hint).expertOnly())
        col.add(HomeButton.atEnd(this, goHome), 8)
        col.add(button(R.string.corr_delete) { if (!busy()) onDelete() }.also { it.asTextButton(); it.setTextColor(getColor(R.color.js_error)) }.withIcon(R.drawable.ic_delete), 16)
        setContentView(sv)
        // Imported (headphones): already explained on the import screen, before saving; its own guide stays behind the "?".
        if (savedInstanceState == null && Guide.forProfile(store.load()) == Guide.PROFILE && !GuideActivity.seen(this, Guide.PROFILE)) {
            guideOnTop = true
            GuideActivity.show(this, Guide.PROFILE)
        }
        askNotifications = savedInstanceState == null && intent.getBooleanExtra(EXTRA_JUST_SAVED, false)
    }

    private fun buildTargetCard(col: LinearLayout) {
        col.add(label(R.string.corr_target_title, 18f, bold = true), 24)
        targetCard = card()
        targetIntro = label(R.string.corr_target_intro, 14f)
        targetCard.addView(targetIntro)
        targetNone = label(R.string.corr_target_none, 14f)
        targetCard.addView(targetNone)
        targetList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        targetCard.addView(targetList)
        targetRms = label(size = 14f).also { it.setPadding(0, dp(8), 0, dp(4)) }
        targetCard.addView(targetRms)
        targetState = label(size = 14f).also { it.setTextColor(col(R.color.js_accent)) }
        targetCard.addView(targetState)
        targetLegacy = label(R.string.corr_target_legacy, 13f)
        targetCard.addView(targetLegacy)
        targetButtons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        targetButtons.addView(button(R.string.corr_target_save) { saveTarget() }, LinearLayout.LayoutParams(0, -2, 1f))
        targetButtons.addView(button(R.string.corr_target_cancel) { cancelPreview() }.also { it.asTextButton() },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        targetCard.addView(targetButtons, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        col.add(targetCard, 8)
    }

    override fun onResume() {
        super.onResume()
        // D70: a profile has just been saved (measured or imported): notifications asked here, once its guide is closed.
        if (askNotifications && !guideOnTop) {
            askNotifications = false
            io.github.mpastilles.justeson.ui.PermissionPrompts.requestNotifications(this, REQ_NOTIF)
        }
        guideOnTop = false
        val c = store.load()
        if (c == null) { finish(); return }
        saved = c
        // During a preview (back from another app), the preview stays displayed.
        corr = if (previewing) corr?.copy(intensity = c.intensity) ?: c else c
        live = DeviceActions.isLive(this, intent)
        category = DeviceActions.keyOf(intent)?.let { FileDeviceRegistry.of(this).get(it) }?.category
        buildTargets()
        refresh()
        // A profile just saved: the effect is created, then read back, a moment later.
        for (delay in longArrayOf(1_000, 2_500, 4_500)) main.postDelayed(partlyCheck, delay)
    }

    private fun refreshPartly() {
        partlyView.visibility = if (live && EqEngine.partlyApplied) View.VISIBLE else View.GONE
        val bass = if (live) UiMessages.bassLimit() else null
        bass?.let { bassView.setText(it) }
        bassView.visibility = if (bass != null) View.VISIBLE else View.GONE
    }

    override fun onPause() {
        main.removeCallbacks(partlyCheck)
        // Never leave the correction bypassed when leaving the screen.
        if (live && EqEngine.enabled) CorrectionHub.player.setBypass(false)
        super.onPause()
    }

    override fun onDestroy() {
        destroyed = true
        // Left without saving the new target sound: the service reapplies the saved profile.
        if (previewing) DeviceActions.requestRefresh(this)
        super.onDestroy()
    }

    private fun setBypass(on: Boolean) {
        if (live && EqEngine.enabled) CorrectionHub.player.setBypass(on)
    }

    /** During a target sound preview, the other actions would apply to the saved profile: ask to choose first. */
    private fun busy(): Boolean {
        if (!previewing && pendingTarget == null) return false
        Toast.makeText(this, R.string.corr_target_busy, Toast.LENGTH_LONG).show()
        return true
    }

    private fun refresh() {
        val c = corr ?: return
        val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(c.createdAtMs))
        val imported = c.mode == MeasureMode.IMPORT
        // Imported profile: no verification measurement; without a measurement (ParametricEQ), no measurement or target curves.
        verifyBtn.visibility = if (imported) View.GONE else View.VISIBLE
        verifyNote.visibility = if (imported) View.VISIBLE else View.GONE
        val profileOnly = ImportLogic.isProfileOnly(c)
        for (k in listOf(Curve.AVERAGE, Curve.TARGET)) {
            (legendBoxes[k]?.parent as? View)?.visibility = if (profileOnly) View.GONE else View.VISIBLE
            chart.setVisible(k, !profileOnly && legendBoxes[k]?.isChecked != false)
        }
        val dev = DeviceActions.keyOf(intent)?.let { FileDeviceRegistry.of(this).get(it) }
        val profileName = dev?.profiles?.firstOrNull { it.id == DeviceActions.profileIdOf(intent) }?.name ?: "?"
        // One line (D55): device · profile · date.
        infoView.text = getString(R.string.corr_header, dev?.name ?: "?", profileName,
            if (imported) getString(R.string.corr_header_imported, date) else date)
        statusView.setText(if (live) R.string.corr_live else R.string.corr_idle)
        refreshPartly()
        seek.progress = Math.round(c.intensity * 100).toInt()
        holdBtn.isEnabled = live
        intensityView.text = getString(R.string.corr_intensity, seek.progress)
        filtersView.text = describeFilters(c.profile.filters)
        editedView.visibility = if (c.edited) View.VISIBLE else View.GONE
        val w = c.pointWeights
        weightsView.visibility = if (w != null && !io.github.mpastilles.justeson.flow.PointWeights.allDefault(w) && AppMode.expert(this)) View.VISIBLE else View.GONE
        weightsView.setText(R.string.corr_weights_custom)
        refreshTargetState()
        drawChart()
    }

    private fun drawChart() {
        val c = corr ?: return
        band.set(c)
        val profile = c.profile.withIntensity(c.intensity)
        val shown = profile.filtersResponseDb(c.freqsHz)
        val real = CorrectionHub.expectedDb(profile, c.freqsHz)
        val predicted = DoubleArray(real.size) { c.measuredDb[it] + real[it] }
        chart.setCurves(
            c.freqsHz,
            mapOf(Curve.AVERAGE to c.measuredDb, Curve.TARGET to c.targetDb, Curve.CORRECTION to shown, Curve.PREDICTED to predicted),
            c.correctionLowHz, c.correctionHighHz,
        )
    }

    // --- Target sound (D35) --------------------------------------------------------------------------

    private fun targetLabels(t: TargetKind): Pair<Int, Int> = when (t) {
        TargetKind.ROOM -> R.string.corr_t_room to R.string.corr_t_room_d
        TargetKind.CAR -> R.string.corr_t_car to R.string.corr_t_car_d
        TargetKind.FLAT -> if (saved?.mode == MeasureMode.IMPORT) R.string.imp_t_flat to R.string.imp_t_flat_d
            else R.string.corr_t_flat to R.string.corr_t_flat_d
        TargetKind.HARMAN_IN_EAR_2019 -> R.string.imp_t_in_ear to R.string.imp_t_in_ear_d
        TargetKind.HARMAN_IN_EAR_2019_NO_BASS -> R.string.imp_t_in_ear_nb to R.string.imp_t_in_ear_nb_d
        TargetKind.HARMAN_OVER_EAR_2018 -> R.string.imp_t_over_ear to R.string.imp_t_over_ear_d
        TargetKind.HARMAN_OVER_EAR_2018_NO_BASS -> R.string.imp_t_over_ear_nb to R.string.imp_t_over_ear_nb_d
        TargetKind.DIFFUSE_FIELD -> R.string.imp_t_diffuse to R.string.imp_t_diffuse_d
    }

    /** List of target sounds according to the profile (room measurement or import) and the device type (recommended first). */
    private fun buildTargets() {
        val c = saved ?: return
        val possible = CorrectionRetarget.canRetarget(c)
        targetCard.alpha = if (possible) 1f else 0.6f
        targetIntro.visibility = if (possible && AppMode.expert(this)) View.VISIBLE else View.GONE
        targetNone.visibility = if (possible) View.GONE else View.VISIBLE
        val list = CorrectionRetarget.targetsFor(c, category)
        if (list == builtTargets) return
        builtTargets = list
        targetList.removeAllViews()
        targetRadios.clear()
        for ((i, t) in list.withIndex()) {
            val (l, d) = targetLabels(t)
            val rb = RadioButton(this).apply {
                text = getString(l) + if (i == 0) " (" + getString(R.string.imp_target_recommended) + ")" else ""
                minHeight = dp(48)
                setOnClickListener { onTarget(t) }
            }
            targetRadios[t] = rb
            targetList.addView(rb, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
            // Description of each target sound in Expert mode only (D55).
            if (AppMode.expert(this)) targetList.addView(label(size = 13f).apply { setText(d); setPadding(dp(32), 0, 0, dp(4)) })
        }
    }

    private fun shownTarget(): TargetKind? = pendingTarget ?: corr?.target

    private fun syncTargets() {
        val t = shownTarget()
        for ((k, rb) in targetRadios) rb.isChecked = k == t
    }

    private fun refreshTargetState() {
        val c = corr ?: return
        val possible = saved?.let { CorrectionRetarget.canRetarget(it) } == true
        syncTargets()
        val computing = pendingTarget != null
        val rms = if (possible && !computing) CorrectionRetarget.rmsErrors(c) else null
        val l = Locale.getDefault()
        targetRms.visibility = if (possible && AppMode.expert(this)) View.VISIBLE else View.GONE
        targetRms.text = when {
            computing -> getString(R.string.corr_target_computing)
            rms != null -> getString(R.string.corr_target_rms, String.format(l, "%.1f", rms.first), String.format(l, "%.1f", rms.second))
            else -> ""
        }
        targetState.visibility = if (previewing) View.VISIBLE else View.GONE
        targetState.setText(if (live) R.string.corr_target_preview_live else R.string.corr_target_preview_idle)
        targetLegacy.visibility = if (possible && AppMode.expert(this) && (saved?.designInputDb == null || (previewing && !previewExact))) View.VISIBLE else View.GONE
        targetButtons.visibility = if (previewing || computing) View.VISIBLE else View.GONE
        targetButtons.getChildAt(0).isEnabled = previewing && !computing
    }

    private fun onTarget(t: TargetKind) {
        val c = saved ?: return
        if (t == shownTarget()) return
        // Filters edited by hand: warn once before the first recalculation.
        if (c.edited && !warnedEdited) {
            AlertDialog.Builder(this)
                .setTitle(R.string.corr_target_edited_title)
                .setMessage(R.string.corr_target_edited_body)
                .setPositiveButton(R.string.corr_target_edited_ok) { _, _ -> warnedEdited = true; onTarget(t) }
                .setNegativeButton(R.string.cancel) { _, _ -> syncTargets() }
                .setOnCancelListener { syncTargets() }
                .show()
            return
        }
        // Back to the saved target sound: this cancels the preview (manual edits included).
        if (t == c.target) { cancelPreview(); return }
        val my = ++job
        pendingTarget = t
        refreshTargetState()
        thread(name = "retarget") {
            val out: Any = try { CorrectionRetarget.retarget(c, t) } catch (e: Throwable) { e }
            main.post {
                if (destroyed || my != job) return@post
                pendingTarget = null
                when (out) {
                    is CorrectionRetarget.Result -> showPreview(out)
                    is Throwable -> showTargetError(out.message ?: out.javaClass.simpleName)
                    else -> showTargetError(out.javaClass.simpleName)
                }
            }
        }
    }

    private fun showPreview(r: CorrectionRetarget.Result) {
        val base = saved ?: return
        val n = r.correction.copy(intensity = corr?.intensity ?: base.intensity, active = base.active)
        corr = n
        previewing = true
        previewExact = r.exactInput
        refresh()
        if (live && EqEngine.enabled) CorrectionHub.applyLive(n)
    }

    private fun showTargetError(msg: String) {
        refreshTargetState()
        Toast.makeText(this, getString(R.string.corr_target_error, msg), Toast.LENGTH_LONG).show()
    }

    private fun saveTarget() {
        val n = corr ?: return
        if (!previewing || pendingTarget != null) return
        try {
            store.save(n)
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.result_apply_error, UiMessages.error(this, e)), Toast.LENGTH_LONG).show()
            return
        }
        saved = n
        previewing = false
        warnedEdited = false
        DeviceActions.requestRefresh(this)
        Toast.makeText(this, R.string.corr_target_saved, Toast.LENGTH_SHORT).show()
        refresh()
    }

    /** Drops the preview (and a calculation in progress): saved profile displayed and reapplied. */
    private fun cancelPreview() {
        ++job
        pendingTarget = null
        val wasPreview = previewing
        previewing = false
        saved?.let { s -> corr = s.copy(intensity = corr?.intensity ?: s.intensity) }
        refresh()
        if (wasPreview) DeviceActions.requestRefresh(this)
    }

    // --- Other settings ------------------------------------------------------------------------------

    private fun withProfile(i: Intent): Intent = i
        .putExtra(DeviceActions.EXTRA_DEVICE_KEY, intent.getStringExtra(DeviceActions.EXTRA_DEVICE_KEY))
        .putExtra(DeviceActions.EXTRA_PROFILE_ID, intent.getStringExtra(DeviceActions.EXTRA_PROFILE_ID))

    private fun onIntensity(percent: Int) {
        val c = corr ?: return
        val n = c.copy(intensity = percent / 100.0)
        corr = n
        saved = saved?.copy(intensity = n.intensity)
        intensityView.text = getString(R.string.corr_intensity, percent)
        drawChart()
        refreshTargetState()
        // Live application, only if this profile is the one applied to the sound.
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
            Toast.makeText(this, getString(R.string.corr_export_error, UiMessages.error(this, e)), Toast.LENGTH_LONG).show()
        }
    }

    /** D58: deleted at once; "Undo" is offered on the device screen, where this screen returns. */
    private fun onDelete() {
        val key = DeviceActions.keyOf(intent)
        val before = key?.let { FileDeviceRegistry.of(this).get(it) }
        val name = before?.profiles?.firstOrNull { it.id == DeviceActions.profileIdOf(intent) }?.name ?: ""
        store.clear()
        if (before != null) io.github.mpastilles.justeson.devices.UndoDelete.offer(
            before, wholeDevice = false, getString(R.string.undo_profile_deleted, name), System.currentTimeMillis())
        DeviceActions.requestRefresh(this)
        finish()
    }

    companion object {
        /** The profile shown has just been saved by the previous screen. */
        const val EXTRA_JUST_SAVED = "just_saved"
        private const val REQ_NOTIF = 3
        private const val REQ_EXPORT = 10
    }
}
