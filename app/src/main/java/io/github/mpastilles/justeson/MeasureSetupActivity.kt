// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import io.github.mpastilles.justeson.correction.Correction
import io.github.mpastilles.justeson.devices.DeviceActions
import io.github.mpastilles.justeson.flow.MeasurePlan
import io.github.mpastilles.justeson.flow.MeasureSession
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.TargetKind
import io.github.mpastilles.justeson.safety.NoiseWarning
import io.github.mpastilles.justeson.safety.OutputGuard
import io.github.mpastilles.justeson.ui.ChipKind
import io.github.mpastilles.justeson.ui.add
import io.github.mpastilles.justeson.ui.asSecondary
import io.github.mpastilles.justeson.ui.asValue
import io.github.mpastilles.justeson.ui.card
import io.github.mpastilles.justeson.ui.notice
import io.github.mpastilles.justeson.ui.asPrimary
import io.github.mpastilles.justeson.ui.button
import io.github.mpastilles.justeson.ui.dp
import io.github.mpastilles.justeson.ui.label
import io.github.mpastilles.justeson.ui.screen

/** Preparation of a measurement: mode, target, number of points, instructions, safeguards. */
class MeasureSetupActivity : LocalizedActivity() {
    private var mode = MeasureMode.ROOM
    private var target = TargetKind.ROOM
    private var points = MeasurePlan.ROOM_DEFAULT_POINTS
    private var verifying: Correction? = null
    /** onCreate is over: a mode change now comes from the user. */
    private var ready = false

    private lateinit var targetGroup: RadioGroup
    private lateinit var pointsRow: LinearLayout
    private lateinit var pointsValue: TextView
    private lateinit var carBox: LinearLayout
    private lateinit var carCheck: CheckBox
    private lateinit var errorView: TextView
    private lateinit var warnView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val (sv, col) = screen()
        val verify = intent.getBooleanExtra(EXTRA_VERIFY, false)
        val verified = if (verify) DeviceActions.storeFor(this, intent)?.load() else null
        if (verify && verified == null) { finish(); return }
        verifying = verified
        val choices = ArrayList<View>()
        col.add(label(if (verify) R.string.verif_setup_title else R.string.setup_title, 26f, bold = true))
        if (verify) col.add(label(AppMode.text(this, R.string.verif_setup_intro_short, R.string.verif_setup_intro)))

        choices.add(col.add(label(R.string.setup_mode, 18f, bold = true), 16))
        val modeGroup = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val roomRb = RadioButton(this).apply { setText(R.string.mode_room); id = View.generateViewId() }
        val carRb = RadioButton(this).apply { setText(R.string.mode_car); id = View.generateViewId() }
        modeGroup.addView(roomRb)
        modeGroup.addView(carRb)
        roomRb.isChecked = true
        choices.add(col.add(card().also { it.addView(modeGroup) }, 8))

        choices.add(col.add(label(R.string.setup_target, 18f, bold = true), 16))
        targetGroup = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val ids = HashMap<TargetKind, Int>()
        for ((k, res) in listOf(TargetKind.ROOM to R.string.target_room, TargetKind.FLAT to R.string.target_flat, TargetKind.CAR to R.string.target_car)) {
            val rb = RadioButton(this).apply { setText(res); id = View.generateViewId() }
            ids[k] = rb.id
            targetGroup.addView(rb)
        }
        targetGroup.check(ids.getValue(TargetKind.ROOM))
        targetGroup.setOnCheckedChangeListener { _, id -> target = ids.entries.first { it.value == id }.key }
        choices.add(col.add(card().also { it.addView(targetGroup) }, 8))

        pointsRow = card()
        val pointsLine = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        pointsLine.addView(label(R.string.setup_points).also { it.setPadding(0, 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        pointsValue = TextView(this).apply { asValue(20f); setTextColor(getColor(R.color.js_text)); gravity = Gravity.CENTER; minWidth = dp(48) }
        pointsLine.addView(Button(this).apply { text = "−"; asSecondary(); minWidth = dp(48); contentDescription = "−"; setOnClickListener { setPoints(points - 1) } })
        pointsLine.addView(pointsValue)
        pointsLine.addView(Button(this).apply { text = "+"; asSecondary(); minWidth = dp(48); contentDescription = "+"; setOnClickListener { setPoints(points + 1) } })
        pointsRow.addView(pointsLine)
        // Expert option (D52): weights of the points, set where the points are chosen (D55); hidden in a verification,
        // which keeps the weights of the original measurement.
        if (AppMode.expert(this)) {
            pointsRow.addView(android.widget.Switch(this).apply {
                setText(R.string.set_expert_weights)
                textSize = 16f
                setTextColor(getColor(R.color.js_text))
                minHeight = dp(48)
                isChecked = ExpertSettings.weightsEditable(this@MeasureSetupActivity)
                setOnCheckedChangeListener { _, on -> ExpertSettings.setWeightsEditable(this@MeasureSetupActivity, on) }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            pointsRow.addView(label(R.string.set_expert_weights_hint, 13f))
        }
        choices.add(col.add(pointsRow, 8))
        setPoints(points)

        col.add(GuideActivity.withHelp(label(R.string.setup_placement_title, 18f, bold = true)) { placementGuide() }, 24)
        col.add(label(AppMode.text(this, R.string.setup_placement_short, R.string.setup_placement), 14f))

        carBox = card()
        carBox.visibility = View.GONE
        carBox.addView(label(R.string.car_title, 18f, bold = true))
        carBox.addView(label(R.string.car_conditions, 14f))
        carCheck = CheckBox(this).apply { setText(R.string.car_confirm) }
        carBox.addView(carCheck)
        col.add(carBox, 16)

        modeGroup.setOnCheckedChangeListener { _, id ->
            mode = if (id == carRb.id) MeasureMode.CAR else MeasureMode.ROOM
            val t = if (mode == MeasureMode.CAR) TargetKind.CAR else TargetKind.ROOM
            targetGroup.check(ids.getValue(t))
            carBox.visibility = if (mode == MeasureMode.CAR) View.VISIBLE else View.GONE
            pointsRow.visibility = if (mode == MeasureMode.CAR) View.GONE else View.VISIBLE
            // D50: the car is placed differently; its guide the first time the user chooses it.
            if (ready) GuideActivity.showOnce(this, placementGuide())
        }

        warnView = col.add(notice(ChipKind.WARN), 16) as TextView
        warnView.visibility = View.GONE
        errorView = col.add(notice(ChipKind.ERROR), 8) as TextView
        errorView.visibility = View.GONE
        col.add(button(R.string.setup_continue) { onContinue() }.also { it.asPrimary() }, 16)
        if (verified != null) {
            // Verification: same mode, same target and same number of points as the original measurement.
            if (verified.mode == MeasureMode.CAR) carRb.isChecked = true
            target = verified.target
            if (verified.pointCount > 0) setPoints(verified.pointCount)
            choices.forEach { it.visibility = View.GONE }
        }
        // New measurement for a device: the category sets the target (car: car mode).
        if (verified == null) {
            val t = runCatching { TargetKind.valueOf(intent.getStringExtra(DeviceActions.EXTRA_TARGET) ?: "") }.getOrNull()
            if (t == TargetKind.CAR) carRb.isChecked = true else if (t != null) targetGroup.check(ids.getValue(t))
        }
        setContentView(sv)
        // D50: how to place the phone (room or car), the first time.
        if (savedInstanceState == null) GuideActivity.showOnce(this, placementGuide())
        ready = true
    }

    private fun placementGuide() = if (mode == MeasureMode.CAR) Guide.PLACEMENT_CAR else Guide.PLACEMENT_ROOM

    private fun setPoints(n: Int) {
        points = n.coerceIn(MeasurePlan.ROOM_MIN_POINTS, MeasurePlan.ROOM_MAX_POINTS)
        pointsValue.text = points.toString()
    }

    private fun onContinue() {
        errorView.text = ""
        if (mode == MeasureMode.CAR && !carCheck.isChecked) {
            errorView.setText(R.string.car_must_confirm)
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_PERMS)
        } else {
            askBluetoothIfNeeded()
        }
    }

    /**
     * Bluetooth access is only requested if the sound goes to Bluetooth (to check that it is not
     * headphones and to recognise the measured device), after an explanation. A refusal does not block the measurement.
     */
    private fun askBluetoothIfNeeded() {
        if (OutputGuard.current(this).btPermissionMissing) {
            DeviceActions.explainAndRequestBluetooth(this, REQ_BT) { afterPermissions() }
        } else {
            afterPermissions()
        }
    }

    @Deprecated("API classique, pas d'AndroidX")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        @Suppress("DEPRECATION")
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            REQ_PERMS ->
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    errorView.setText(R.string.mic_err_permission)
                } else {
                    askBluetoothIfNeeded()
                }
            REQ_BT -> afterPermissions()
        }
    }

    private fun afterPermissions() {
        val out = OutputGuard.current(this)
        if (out.blocked) {
            errorView.text = UiMessages.outputBlocked(this, out)
            return
        }
        warnView.text = when {
            out.decision == OutputGuard.Decision.ALLOWED_UNVERIFIED || out.btPermissionMissing ->
                getString(R.string.mic_warn_unverified, out.name)
            out.decision == OutputGuard.Decision.ALLOWED_HANDSFREE -> getString(R.string.mic_warn_handsfree, out.name)
            out.decision == OutputGuard.Decision.ALLOWED_USER_CHOICE -> getString(R.string.mic_warn_user_choice, out.name)
            else -> ""
        }
        NoiseWarning.confirm(this) {
            MeasureSession.start(mode, target, points)
            MeasureSession.verification = verifying
            MeasureSession.restoreWeights(verifying?.pointWeights)
            startActivity(Intent(this, LevelCheckActivity::class.java))
        }
    }

    companion object {
        const val REQ_PERMS = 1
        const val REQ_BT = 2
        const val EXTRA_VERIFY = "verify"
    }
}
