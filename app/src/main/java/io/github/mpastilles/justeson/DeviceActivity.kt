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
import io.github.mpastilles.justeson.ui.ChipKind
import io.github.mpastilles.justeson.ui.add
import io.github.mpastilles.justeson.ui.asPrimary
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
 * Un appareil : nom, activation, profils et type d’appareil (US-12, D35). Extra `device_key` = « KIND|ADRESSE »
 * (aussi ouverte depuis les notifications du service).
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
    private var fixingType = false
    private lateinit var enabledSwitch: Switch
    private lateinit var profilesBox: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        key = DeviceActions.keyOf(intent) ?: run { finish(); return }
        val (sv, col) = screen()
        col.add(label(R.string.device_title, 14f))
        nameView = col.add(label(size = 26f, bold = true)) as TextView
        keyView = col.add(label(size = 12f)) as TextView
        col.add(button(R.string.device_rename) { rename() }, 8)
        // Appareil encore « nouveau » : rappel en haut, le choix du type est plus bas (après les profils).
        categoryNote = col.add(notice(ChipKind.WARN).also { it.setText(R.string.device_category_unset) }, 8) as TextView

        enabledSwitch = Switch(this).apply {
            setText(R.string.device_enabled)
            textSize = 16f
            setTextColor(getColor(R.color.js_text))
            minHeight = dp(48)
            setOnCheckedChangeListener { _, on -> if (!updating) setEnabled(on) }
        }
        val enabledCard = card()
        enabledCard.addView(enabledSwitch)
        col.add(enabledCard, 24)
        col.add(label(R.string.device_enabled_hint, 13f), 4)

        col.add(label(R.string.device_profiles, 18f, bold = true), 24)
        col.add(label(R.string.device_profiles_hint, 13f))
        profilesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.add(profilesBox, 8)

        col.add(button(R.string.device_measure) { newMeasure() }.also { it.asPrimary() }, 24)
        col.add(button(R.string.device_import) {
            startActivity(Intent(this, ImportActivity::class.java).putExtra(DeviceActions.EXTRA_DEVICE_KEY, DeviceLogic.keyString(key)))
        }, 8)

        // Type d'appareil (D35) : sons visés proposés et son visé par défaut des nouvelles mesures ; ne touche pas aux profils.
        col.add(label(R.string.device_category, 18f, bold = true), 24)
        categoryBox = card()
        col.add(categoryBox, 8)
        categoryHint = col.add(label(R.string.device_category_hint, 13f), 4) as TextView

        col.add(button(R.string.device_forget) { forget() }.also { it.asTextButton() }, 16)
        setContentView(sv)
    }

    override fun onResume() {
        super.onResume()
        if (::key.isInitialized) refresh()
    }

    private fun device(): KnownDevice? = registry.get(key)

    /** Modifie l'appareil puis demande au service de réappliquer. */
    private fun change(f: (KnownDevice) -> KnownDevice) {
        try {
            synchronized(registry) { registry.get(key)?.let { registry.save(f(it)) } }
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.result_apply_error, e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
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

        // Type fixé par l'enregistrement dès qu'il y a un profil (sprint 7) : affiché, non modifiable.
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
        categoryNote.visibility = if (d.category == null) View.VISIBLE else View.GONE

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

    private fun setEnabled(on: Boolean) = change { it.copy(enabled = on) }

    private fun deleteProfile(id: String, name: String) {
        AlertDialog.Builder(this)
            .setTitle(R.string.device_profile_delete_title)
            .setMessage(getString(R.string.device_profile_delete_body, name))
            .setPositiveButton(R.string.corr_delete_ok) { _, _ ->
                change { d -> d.copy(profiles = d.profiles.filter { it.id != id }, activeProfileId = if (d.activeProfileId == id) null else d.activeProfileId) }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun forget() {
        val d = device() ?: return
        AlertDialog.Builder(this)
            .setTitle(R.string.device_forget_title)
            .setMessage(getString(R.string.device_forget_body, d.name))
            .setPositiveButton(R.string.corr_delete_ok) { _, _ ->
                registry.remove(key)
                DeviceActions.requestRefresh(this)
                finish()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** La mesure se fait sur la sortie courante : l'appareil doit donc être celui-là. */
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
            .putExtra(DeviceActions.EXTRA_TARGET, DeviceLogic.defaultTarget(d.category).name))
    }
}
