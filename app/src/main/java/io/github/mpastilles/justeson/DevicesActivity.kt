// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import io.github.mpastilles.justeson.devices.DeviceActions
import io.github.mpastilles.justeson.devices.DeviceLogic
import io.github.mpastilles.justeson.devices.FileDeviceRegistry
import io.github.mpastilles.justeson.ui.add
import io.github.mpastilles.justeson.ui.button
import io.github.mpastilles.justeson.ui.dp
import io.github.mpastilles.justeson.ui.label
import io.github.mpastilles.justeson.ui.labelRes
import io.github.mpastilles.justeson.ui.screen

/** « Mes appareils » : tous les appareils connus, avec leur catégorie, leur profil actif et leur état (US-12). */
class DevicesActivity : Activity() {
    private lateinit var list: LinearLayout
    private lateinit var emptyView: TextView
    private lateinit var legacyView: TextView
    private lateinit var btBox: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        val (sv, col) = screen()
        col.add(label(R.string.dev_title, 26f, bold = true))
        col.add(label(R.string.dev_intro, 14f))

        btBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        btBox.addView(label(R.string.bt_perm_banner, 14f).also { (it as TextView).setTextColor(Color.rgb(0xE6, 0x51, 0x00)) })
        btBox.addView(button(R.string.bt_perm_ok) {
            DeviceActions.explainAndRequestBluetooth(this, REQ_BT) { }
        })
        col.add(btBox, 12)

        legacyView = col.add(label(size = 14f), 8) as TextView
        emptyView = col.add(label(R.string.dev_empty), 16) as TextView
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.add(list, 8)
        setContentView(sv)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    @Deprecated("API classique, pas d'AndroidX")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        @Suppress("DEPRECATION")
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_BT) {
            refresh()
            DeviceActions.requestRefresh(this)
        }
    }

    private fun refresh() {
        DeviceActions.ensureBuiltins(this)
        val reg = FileDeviceRegistry.of(this)
        val current = DeviceActions.currentDevice(this)?.key ?: DeviceActions.currentKey(this)
        btBox.visibility = if (DeviceActions.needsBluetoothPermission(this)) View.VISIBLE else View.GONE
        val pending = reg.pendingLegacyName()
        legacyView.visibility = if (pending != null) View.VISIBLE else View.GONE
        if (pending != null) legacyView.text = getString(R.string.dev_legacy_pending, pending.ifBlank { "?" })

        list.removeAllViews()
        val devices = DeviceLogic.sortForList(reg.all())
        emptyView.visibility = if (devices.isEmpty()) View.VISIBLE else View.GONE
        for (d in devices) {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(12))
                setBackgroundColor(0x1A808080)
                isClickable = true
                setOnClickListener {
                    startActivity(Intent(this@DevicesActivity, DeviceActivity::class.java)
                        .putExtra(DeviceActions.EXTRA_DEVICE_KEY, DeviceLogic.keyString(d.key)))
                }
            }
            val head = StringBuilder(d.name)
            if (d.category == null) head.append("  ·  ").append(getString(R.string.dev_new_badge))
            box.addView(TextView(this).apply {
                text = head
                textSize = 18f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                if (d.category == null) setTextColor(Color.rgb(0x15, 0x65, 0xC0))
            })
            val cat = d.category?.let { getString(it.labelRes()) } ?: getString(R.string.dev_category_unset)
            val state = getString(if (d.enabled) R.string.dev_state_on else R.string.dev_state_off)
            val profile = d.activeProfile?.name ?: getString(R.string.dev_no_profile)
            box.addView(TextView(this).apply { text = getString(R.string.dev_row_info, cat, state, profile); textSize = 14f })
            if (d.key == current) box.addView(TextView(this).apply {
                text = getString(R.string.dev_current_badge)
                textSize = 13f
                setTextColor(Color.rgb(0x2E, 0x7D, 0x32))
            })
            list.add(box, 10)
        }
    }

    private companion object {
        const val REQ_BT = 4
    }
}
