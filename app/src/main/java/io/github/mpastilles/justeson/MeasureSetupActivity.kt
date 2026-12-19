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
import io.github.mpastilles.justeson.ui.add
import io.github.mpastilles.justeson.ui.asPrimary
import io.github.mpastilles.justeson.ui.button
import io.github.mpastilles.justeson.ui.dp
import io.github.mpastilles.justeson.ui.label
import io.github.mpastilles.justeson.ui.screen

/** Préparation d'une mesure : mode, cible, nombre de points, consignes, garde-fous. */
class MeasureSetupActivity : Activity() {
    private var mode = MeasureMode.ROOM
    private var target = TargetKind.ROOM
    private var points = MeasurePlan.ROOM_DEFAULT_POINTS
    private var verifying: Correction? = null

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
        if (verify) col.add(label(R.string.verif_setup_intro))

        choices.add(col.add(label(R.string.setup_mode, 18f, bold = true), 12))
        val modeGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val roomRb = RadioButton(this).apply { setText(R.string.mode_room); id = View.generateViewId() }
        val carRb = RadioButton(this).apply { setText(R.string.mode_car); id = View.generateViewId() }
        modeGroup.addView(roomRb)
        modeGroup.addView(carRb)
        roomRb.isChecked = true
        choices.add(col.add(modeGroup))

        choices.add(col.add(label(R.string.setup_target, 18f, bold = true), 12))
        targetGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val ids = HashMap<TargetKind, Int>()
        for ((k, res) in listOf(TargetKind.ROOM to R.string.target_room, TargetKind.FLAT to R.string.target_flat, TargetKind.CAR to R.string.target_car)) {
            val rb = RadioButton(this).apply { setText(res); id = View.generateViewId() }
            ids[k] = rb.id
            targetGroup.addView(rb)
        }
        targetGroup.check(ids.getValue(TargetKind.ROOM))
        targetGroup.setOnCheckedChangeListener { _, id -> target = ids.entries.first { it.value == id }.key }
        choices.add(col.add(targetGroup))

        pointsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        pointsRow.addView(TextView(this).apply { setText(R.string.setup_points); textSize = 16f }, LinearLayout.LayoutParams(0, -2, 1f))
        pointsValue = TextView(this).apply { textSize = 20f; gravity = Gravity.CENTER; minWidth = dp(40) }
        pointsRow.addView(Button(this).apply { text = "−"; setOnClickListener { setPoints(points - 1) } })
        pointsRow.addView(pointsValue)
        pointsRow.addView(Button(this).apply { text = "+"; setOnClickListener { setPoints(points + 1) } })
        choices.add(col.add(pointsRow, 12))
        setPoints(points)

        col.add(label(R.string.setup_placement_title, 18f, bold = true), 12)
        col.add(label(R.string.setup_placement))

        carBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        carBox.addView(label(R.string.car_title, 18f, bold = true))
        carBox.addView(label(R.string.car_conditions))
        carCheck = CheckBox(this).apply { setText(R.string.car_confirm) }
        carBox.addView(carCheck)
        col.add(carBox, 12)

        modeGroup.setOnCheckedChangeListener { _, id ->
            mode = if (id == carRb.id) MeasureMode.CAR else MeasureMode.ROOM
            val t = if (mode == MeasureMode.CAR) TargetKind.CAR else TargetKind.ROOM
            targetGroup.check(ids.getValue(t))
            carBox.visibility = if (mode == MeasureMode.CAR) View.VISIBLE else View.GONE
            pointsRow.visibility = if (mode == MeasureMode.CAR) View.GONE else View.VISIBLE
        }

        warnView = col.add(label(), 8) as TextView
        errorView = col.add(label(), 4) as TextView
        errorView.setTextColor(android.graphics.Color.rgb(0xE5, 0x39, 0x35))
        col.add(button(R.string.setup_continue) { onContinue() }.also { it.asPrimary() }, 16)
        if (verified != null) {
            // Vérification : même mode, même cible et même nombre de points que la mesure d'origine.
            if (verified.mode == MeasureMode.CAR) carRb.isChecked = true
            target = verified.target
            if (verified.pointCount > 0) setPoints(verified.pointCount)
            choices.forEach { it.visibility = View.GONE }
        }
        // Nouvelle mesure pour un appareil : la catégorie fixe la cible (voiture : mode voiture).
        if (verified == null) {
            val t = runCatching { TargetKind.valueOf(intent.getStringExtra(DeviceActions.EXTRA_TARGET) ?: "") }.getOrNull()
            if (t == TargetKind.CAR) carRb.isChecked = true else if (t != null) targetGroup.check(ids.getValue(t))
        }
        setContentView(sv)
    }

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
        val perms = buildList {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) add(Manifest.permission.RECORD_AUDIO)
            if (!OutputGuard.hasBluetoothPermission(this@MeasureSetupActivity)) add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (perms.isEmpty()) afterPermissions() else requestPermissions(perms.toTypedArray(), REQ_PERMS)
    }

    @Deprecated("API classique, pas d'AndroidX")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        @Suppress("DEPRECATION")
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_PERMS) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            errorView.setText(R.string.mic_err_permission)
        } else {
            afterPermissions()
        }
    }

    private fun afterPermissions() {
        val out = OutputGuard.current(this)
        if (out.decision == OutputGuard.Decision.BLOCKED_HEADPHONES) {
            errorView.text = getString(R.string.mic_err_headphones, out.name)
            return
        }
        warnView.text = if (out.decision == OutputGuard.Decision.ALLOWED_UNVERIFIED || out.btPermissionMissing)
            getString(R.string.mic_warn_unverified, out.name) else ""
        NoiseWarning.confirm(this) {
            MeasureSession.start(mode, target, points)
            MeasureSession.verification = verifying
            startActivity(Intent(this, LevelCheckActivity::class.java))
        }
    }

    companion object {
        const val REQ_PERMS = 1
        const val EXTRA_VERIFY = "verify"
    }
}
