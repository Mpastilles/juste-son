// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import io.github.mpastilles.justeson.devices.DeviceActions
import io.github.mpastilles.justeson.devices.DeviceCategory
import io.github.mpastilles.justeson.devices.DeviceKey
import io.github.mpastilles.justeson.devices.DeviceLogic
import io.github.mpastilles.justeson.devices.FileDeviceRegistry
import io.github.mpastilles.justeson.devices.KnownDevice
import io.github.mpastilles.justeson.devices.OutputKind
import io.github.mpastilles.justeson.safety.OutputGuard
import io.github.mpastilles.justeson.ui.ChipKind
import io.github.mpastilles.justeson.ui.add
import io.github.mpastilles.justeson.ui.UndoBar
import io.github.mpastilles.justeson.ui.asPrimary
import io.github.mpastilles.justeson.ui.asSecondary
import io.github.mpastilles.justeson.ui.asTextButton
import io.github.mpastilles.justeson.ui.card
import io.github.mpastilles.justeson.ui.notice
import io.github.mpastilles.justeson.ui.button
import io.github.mpastilles.justeson.ui.dp
import io.github.mpastilles.justeson.ui.label
import io.github.mpastilles.justeson.ui.labelRes
import io.github.mpastilles.justeson.ui.promptText
import io.github.mpastilles.justeson.ui.screen
import java.text.DateFormat
import java.util.Date

/**
 * A device: name, enabling, profiles and device type (US-12, D35). Extra `device_key` = "KIND|ADDRESS"
 * (also opened from the service's notifications).
 */
class DeviceActivity : LocalizedActivity() {
    private lateinit var key: DeviceKey
    private val registry by lazy { FileDeviceRegistry.of(this) }
    private var updating = false

    private lateinit var nameView: TextView
    private lateinit var keyView: TextView
    private lateinit var categoryBox: LinearLayout
    private lateinit var categoryNote: TextView
    private lateinit var categoryHint: TextView
    private lateinit var confirmBtn: Button
    private lateinit var measureBtn: Button
    private lateinit var measureNote: TextView
    private lateinit var importBtn: Button
    private var fixingType = false
    private lateinit var enabledSwitch: Switch
    private lateinit var profilesBox: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        key = DeviceActions.keyOf(intent) ?: run { finish(); return }
        val (sv, col) = screen()
        col.add(label(R.string.device_title, 14f))
        nameView = col.add(label(size = 26f, bold = true)) as TextView
        keyView = col.add(label(size = 12f).expertOnly()) as TextView
        col.add(button(R.string.device_rename) { rename() }, 8)
        // Device still "new": reminder at the top, the type choice is further down (after the profiles).
        categoryNote = col.add(notice(ChipKind.WARN).also { it.setText(R.string.device_category_unset) }, 8) as TextView
        // Type declared by the Bluetooth device (D45): proposed, the user confirms it.
        confirmBtn = col.add(button(R.string.device_category_unset) {
            declaredCategory()?.let { c -> change { it.copy(category = c) } }
        }.also { it.visibility = View.GONE }, 8) as Button

        enabledSwitch = Switch(this).apply {
            setText(R.string.device_enabled)
            textSize = 16f
            setTextColor(getColor(R.color.js_text))
            minHeight = dp(48)
            // Not setEnabled(): inside apply it would be the Switch's own View.setEnabled (greyed out, device unchanged).
            setOnCheckedChangeListener { _, on -> if (!updating) setDeviceEnabled(on) }
        }
        val enabledCard = card()
        enabledCard.addView(enabledSwitch)
        col.add(enabledCard, 24)
        col.add(label(R.string.device_enabled_hint, 13f).expertOnly(), 4)

        col.add(GuideActivity.withHelp(label(R.string.device_profiles, 18f, bold = true)) { Guide.DEVICE }, 24)
        col.add(label(R.string.device_profiles_hint, 13f))
        profilesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.add(profilesBox, 8)

        measureBtn = col.add(button(R.string.device_measure) { newMeasure() }.also { it.asPrimary() }, 24) as Button
        // Earbuds / headphones: no measurement button, the reason instead; importing becomes the main action.
        measureNote = col.add(label(R.string.device_measure_headphones, 14f).also { it.visibility = View.GONE }, 24) as TextView
        importBtn = col.add(button(R.string.device_import) {
            startActivity(Intent(this, ImportActivity::class.java).putExtra(DeviceActions.EXTRA_DEVICE_KEY, DeviceLogic.keyString(key)))
        }, 8) as Button

        // Device type (D35): target sounds offered and default target sound of new measurements; does not touch the profiles.
        col.add(label(R.string.device_category, 18f, bold = true), 24)
        categoryBox = card()
        col.add(categoryBox, 8)
        categoryHint = col.add(label(R.string.device_category_hint, 13f).expertOnly(), 4) as TextView

        col.add(button(R.string.device_forget) { forget() }.also { it.asTextButton() }, 16)
        setContentView(sv)
        if (savedInstanceState == null) GuideActivity.showOnce(this, Guide.DEVICE)
    }

    override fun onResume() {
        super.onResume()
        if (::key.isInitialized) {
            refresh()
            // A profile deleted from its own screen (D58): "Undo" here, where that screen returns.
            DeviceActions.showPendingUndo(this, key) { refresh() }
        }
    }

    private fun device(): KnownDevice? = registry.get(key)

    /** Class declared by this device if it is Bluetooth and readable (permission granted, real address). */
    private fun declaredClass(): Int? =
        if (key.kind == OutputKind.BLUETOOTH) OutputGuard.bluetoothClass(this, key.address) else null

    private fun declaredCategory(): DeviceCategory? = DeviceLogic.declaredCategory(declaredClass())

    /** Modifies the device then asks the service to reapply. */
    private fun change(f: (KnownDevice) -> KnownDevice) {
        try {
            synchronized(registry) { registry.get(key)?.let { registry.save(f(it)) } }
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.result_apply_error, UiMessages.error(this, e)), Toast.LENGTH_LONG).show()
        }
        DeviceActions.requestRefresh(this)
        refresh()
    }

    private fun refresh() {
        val d = device()
        if (d == null) {
            Toast.makeText(this, R.string.device_missing, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        nameView.text = d.name
        keyView.text = DeviceLogic.keyString(d.key)

        // Type fixed by the recording as soon as there is a profile (sprint 7): shown, not editable.
        val locked = DeviceLogic.lockedCategory(d)
        if (locked != null && locked != d.category && !fixingType) {
            fixingType = true
            try { change { it.copy(category = locked) } } finally { fixingType = false }
            return
        }
        categoryBox.removeAllViews()
        for (c in DeviceCategory.values()) {
            categoryBox.addView(RadioButton(this).apply {
                setText(c.labelRes())
                isChecked = d.category == c
                isEnabled = locked == null
                if (locked == null) setOnClickListener { change { it.copy(category = c) } }
            })
        }
        categoryHint.setText(if (locked != null) R.string.device_category_locked else R.string.device_category_hint)
        // Normal mode (D55): only the reason why the type can no longer be changed.
        categoryHint.visibility = if (locked != null || AppMode.expert(this)) View.VISIBLE else View.GONE
        val btClass = declaredClass()
        val declared = DeviceLogic.declaredCategory(btClass)
        if (d.category == null && declared != null) {
            val name = getString(declared.labelRes())
            categoryNote.text = getString(R.string.device_category_declared, name)
            confirmBtn.text = getString(R.string.device_category_confirm, name)
            confirmBtn.visibility = View.VISIBLE
        } else {
            categoryNote.setText(R.string.device_category_unset)
            confirmBtn.visibility = View.GONE
        }
        categoryNote.visibility = if (d.category == null) View.VISIBLE else View.GONE

        // Same rule as the measurement (OutputGuard, D45): the chosen type or the declared class forbids the measurement.
        val headset = OutputGuard.isHeadsetCategory(d.category ?: declared) || (btClass != null && OutputGuard.isHeadsetClass(btClass))
        // D56: neither can the phone measure its own loudspeaker.
        val phone = key.kind == io.github.mpastilles.justeson.devices.OutputKind.BUILTIN_SPEAKER
        val noMeasure = headset || phone
        measureNote.setText(if (phone) R.string.device_measure_phone_speaker else R.string.device_measure_headphones)
        measureBtn.visibility = if (noMeasure) View.GONE else View.VISIBLE
        measureNote.visibility = if (noMeasure) View.VISIBLE else View.GONE
        if (noMeasure) importBtn.asPrimary() else importBtn.asSecondary()

        updating = true
        enabledSwitch.isChecked = d.enabled
        updating = false

        profilesBox.removeAllViews()
        profilesBox.addView(RadioButton(this).apply {
            setText(R.string.device_profile_none)
            isChecked = d.activeProfileId == null || d.activeProfile == null
            setOnClickListener { change { it.copy(activeProfileId = null) } }
        })
        if (d.profiles.isEmpty()) profilesBox.addView(label(R.string.device_profiles_empty, 14f))
        for (p in d.profiles) {
            val box = card().apply { setPadding(dp(8), dp(4), dp(8), dp(8)) }
            box.addView(RadioButton(this).apply {
                text = p.name
                isChecked = d.activeProfileId == p.id
                setOnClickListener { change { it.copy(activeProfileId = p.id) } }
            })
            val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(p.correction.createdAtMs))
            box.addView(label(size = 13f).apply { text = getString(R.string.device_profile_date, date); setPadding(dp(32), 0, 0, dp(4)) })
            box.addView(io.github.mpastilles.justeson.ui.MiniCurveView(this).apply { setCorrection(p.correction) }, LinearLayout.LayoutParams(-1, -2).apply { marginStart = dp(8); marginEnd = dp(8); bottomMargin = dp(4) })
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            fun small(res: Int, onClick: () -> Unit) = Button(this).apply {
                setText(res)
                asTextButton()
                setPadding(dp(4), dp(8), dp(4), dp(8))
                setOnClickListener { onClick() }
            }.also { row.addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
            small(R.string.device_profile_open) {
                startActivity(DeviceActions.profileIntent(this, CorrectionActivity::class.java, key, p.id))
            }
            small(R.string.device_profile_rename) {
                promptText(R.string.device_profile_rename_title, p.name) { n ->
                    change { dev -> dev.copy(profiles = dev.profiles.map { if (it.id == p.id) it.copy(name = n) else it }) }
                }
            }
            small(R.string.device_profile_delete) { deleteProfile(p.id, p.name) }
            box.addView(row)
            profilesBox.add(box, 8)
        }
    }

    private fun rename() {
        val d = device() ?: return
        promptText(R.string.device_rename_title, d.name) { n -> change { it.copy(name = n) } }
    }

    private fun setDeviceEnabled(on: Boolean) = change { it.copy(enabled = on) }

    /** D58: deleted at once, with "Undo" at the bottom of the screen instead of a confirmation dialog. */
    private fun deleteProfile(id: String, name: String) {
        val before = device() ?: return
        change { d -> d.copy(profiles = d.profiles.filter { it.id != id }, activeProfileId = if (d.activeProfileId == id) null else d.activeProfileId) }
        UndoBar.show(this, getString(R.string.undo_profile_deleted, name)) {
            io.github.mpastilles.justeson.devices.UndoDelete.restore(registry, before, wholeDevice = false)
            DeviceActions.requestRefresh(this)
            refresh()
        }
    }

    /** D58: forgotten at once; "Undo" is offered on the list of devices, where this screen returns. */
    private fun forget() {
        val d = device() ?: return
        registry.remove(key)
        io.github.mpastilles.justeson.devices.UndoDelete.offer(d, wholeDevice = true, getString(R.string.undo_device_forgotten, d.name), System.currentTimeMillis())
        DeviceActions.requestRefresh(this)
        finish()
    }

    /** The measurement is made on the current output: the device must therefore be that one. */
    private fun newMeasure() {
        val d = device() ?: return
        if (DeviceActions.currentKey(this) != key) {
            AlertDialog.Builder(this)
                .setMessage(R.string.device_not_current)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        startActivity(Intent(this, MeasureSetupActivity::class.java)
            .putExtra(DeviceActions.EXTRA_TARGET, DeviceLogic.defaultTarget(d.category ?: declaredCategory()).name))
    }
}
