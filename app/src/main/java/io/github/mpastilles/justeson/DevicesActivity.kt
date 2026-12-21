// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.app.Activity
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import io.github.mpastilles.justeson.devices.DeviceActions
import io.github.mpastilles.justeson.devices.DeviceLogic
import io.github.mpastilles.justeson.devices.FileDeviceRegistry
import io.github.mpastilles.justeson.ui.withIcon
import io.github.mpastilles.justeson.ui.ChipKind
import io.github.mpastilles.justeson.ui.add
import io.github.mpastilles.justeson.ui.asPrimary
import io.github.mpastilles.justeson.ui.chip
import io.github.mpastilles.justeson.ui.listRow
import io.github.mpastilles.justeson.ui.notice
import io.github.mpastilles.justeson.ui.button
import io.github.mpastilles.justeson.ui.dp
import io.github.mpastilles.justeson.ui.label
import io.github.mpastilles.justeson.ui.labelRes
import io.github.mpastilles.justeson.ui.screen

/** "My devices": all known devices, with their category, their active profile and their state (US-12). */
class DevicesActivity : LocalizedActivity() {
    private lateinit var list: LinearLayout
    private lateinit var emptyView: TextView
    private lateinit var legacyView: TextView
    private lateinit var btBox: LinearLayout

    // Output connected or disconnected while the list is shown: read it again ("current" badge, new device). Once
    // right away, once 1.5 s later: the engine needs a moment to settle on the new output and save a new device.
    private val main = Handler(Looper.getMainLooper())
    private val reread = Runnable { if (!isFinishing && !isDestroyed) refresh() }
    private val devicesChanged = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = outputChanged()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = outputChanged()
    }

    private fun outputChanged() {
        main.removeCallbacks(reread)
        main.postDelayed(reread, 700)
        main.postDelayed({ if (!isFinishing && !isDestroyed) refresh() }, 2_200)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val (sv, col) = screen()
        col.add(GuideActivity.withHelp(label(R.string.dev_title, 26f, bold = true)) { Guide.DEVICES })
        col.add(label(R.string.dev_intro, 14f).expertOnly())

        btBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        btBox.addView(notice(ChipKind.WARN).also { it.setText(R.string.bt_perm_banner) })
        btBox.addView(button(R.string.bt_perm_ok) {
            DeviceActions.explainAndRequestBluetooth(this, REQ_BT) { }
        }.also { it.asPrimary() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        col.add(btBox, 16)

        // Tester feedback: a device just connected must be visible without leaving the screen.
        col.add(button(R.string.dev_refresh) { discoverAndRefresh() }.withIcon(R.drawable.ic_refresh), 8)
        legacyView = col.add(label(size = 14f), 8) as TextView
        emptyView = col.add(label(R.string.dev_empty), 16) as TextView
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.add(list, 8)
        setContentView(sv)
        // D50: what this screen is for, the first time.
        if (savedInstanceState == null) GuideActivity.showOnce(this, Guide.DEVICES)
    }

    override fun onResume() {
        super.onResume()
        refresh()
        // A device forgotten from its screen (D58): "Undo" here, where that screen returns.
        io.github.mpastilles.justeson.devices.DeviceActions.showPendingUndo(this, null) { refresh() }
        // Registering calls onAudioDevicesAdded at once with the current devices: one extra reading, harmless.
        getSystemService(AudioManager::class.java).registerAudioDeviceCallback(devicesChanged, main)
    }

    override fun onPause() {
        super.onPause()
        getSystemService(AudioManager::class.java).unregisterAudioDeviceCallback(devicesChanged)
        main.removeCallbacksAndMessages(null)
    }

    @Deprecated("API classique, pas d'AndroidX")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        @Suppress("DEPRECATION")
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_BT) {
            refresh()
            DeviceActions.requestRefresh(this)
            // The engine merges the masked-address entry into the real device: list read again once done.
            window.decorView.postDelayed({ if (!isFinishing && !isDestroyed) refresh() }, 1_500)
        }
    }

    /**
     * "Refresh" button: reads the current output now and saves it if it is unknown (as the engine does, even when the
     * main switch is paused), then asks the engine to apply its profile and reads the list again.
     */
    private fun discoverAndRefresh() {
        DeviceActions.currentOutput(this)?.let { DeviceLogic.discover(it, FileDeviceRegistry.of(this), System.currentTimeMillis()) }
        DeviceActions.requestRefresh(this)
        refresh()
        window.decorView.postDelayed({ if (!isFinishing && !isDestroyed) refresh() }, 1_500)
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
            val box = listRow {
                startActivity(Intent(this@DevicesActivity, DeviceActivity::class.java)
                    .putExtra(DeviceActions.EXTRA_DEVICE_KEY, DeviceLogic.keyString(d.key)))
            }
            box.addView(label(size = 18f, bold = true).apply { text = d.name })
            val cat = (DeviceLogic.lockedCategory(d) ?: d.category)?.let { getString(it.labelRes()) } ?: getString(R.string.dev_category_unset)
            val state = getString(if (d.enabled) R.string.dev_state_on else R.string.dev_state_off)
            val profile = d.activeProfile?.name ?: getString(R.string.dev_no_profile)
            box.addView(label(size = 14f).apply { text = getString(R.string.dev_row_info, cat, state, profile) })
            // EQ curve of the active profile (sprint 6)
            d.activeProfile?.let { ap -> box.addView(io.github.mpastilles.justeson.ui.MiniCurveView(this).apply { setCorrection(ap.correction) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }) }
            // State chips: always a text, never colour alone
            val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            if (d.category == null) chips.addView(chip(getString(R.string.dev_new_badge), ChipKind.ACCENT))
            if (d.key == current) chips.addView(chip(getString(R.string.dev_current_badge), ChipKind.OK),
                LinearLayout.LayoutParams(-2, -2).apply { if (chips.childCount > 0) marginStart = dp(8) })
            if (chips.childCount > 0) box.addView(chips, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8) })
            list.add(box, 8)
        }
    }

    private companion object {
        const val REQ_BT = 4
    }
}
