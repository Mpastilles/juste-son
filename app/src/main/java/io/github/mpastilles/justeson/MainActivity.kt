// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.app.Activity
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.widget.TextView
import io.github.mpastilles.justeson.devices.DeviceActions
import io.github.mpastilles.justeson.devices.DeviceCategory
import io.github.mpastilles.justeson.devices.DeviceLogic
import io.github.mpastilles.justeson.devices.FileDeviceRegistry
import io.github.mpastilles.justeson.devices.KnownDevice
import io.github.mpastilles.justeson.devices.OutputKind
import io.github.mpastilles.justeson.eq.EqEngine
import io.github.mpastilles.justeson.flow.MeasureSession
import io.github.mpastilles.justeson.safety.OutputGuard
import io.github.mpastilles.justeson.ui.ChipKind
import io.github.mpastilles.justeson.ui.DeviceTypePrompts
import io.github.mpastilles.justeson.ui.labelRes
import io.github.mpastilles.justeson.ui.PermissionPrompts
import io.github.mpastilles.justeson.ui.notice
import io.github.mpastilles.justeson.ui.withIcon
import io.github.mpastilles.justeson.ui.haptic
import io.github.mpastilles.justeson.ui.mixColor
import io.github.mpastilles.justeson.ui.asPrimary
import io.github.mpastilles.justeson.ui.asSecondary
import io.github.mpastilles.justeson.ui.caption
import io.github.mpastilles.justeson.ui.dp
import io.github.mpastilles.justeson.ui.card
import io.github.mpastilles.justeson.ui.add
import io.github.mpastilles.justeson.ui.button
import io.github.mpastilles.justeson.ui.label
import io.github.mpastilles.justeson.ui.screen

class MainActivity : LocalizedActivity() {
    private lateinit var output: TextView
    private lateinit var mainSwitch: android.widget.Switch
    private lateinit var switchHint: TextView
    private var syncing = false
    /** Reminder shown while the Bluetooth permission is missing (D70). */
    private lateinit var btBox: android.widget.LinearLayout
    /** The intro has just been started from onCreate: it covers this screen on the first onResume. */
    private var introOnTop = false
    private var btRequestedAt = 0L
    /** Output just connected and not known yet: its type is confirmed or chosen here (D73). */
    private lateinit var newBox: android.widget.LinearLayout

    // Output connected or disconnected while this screen is shown. Read twice, as in DevicesActivity: the engine needs
    // a moment to settle on the new output and save a new device.
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val devicesChanged = object : android.media.AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out android.media.AudioDeviceInfo>) = outputChanged()
        override fun onAudioDevicesRemoved(removed: Array<out android.media.AudioDeviceInfo>) = outputChanged()
    }

    private fun outputChanged() {
        main.removeCallbacksAndMessages(null)
        for (delay in longArrayOf(700, 2_200)) main.postDelayed({ if (!isFinishing && !isDestroyed) refreshState() }, delay)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        publishShortcuts()
        val (sv, col) = screen()
        val title = label(R.string.app_name, 32f, bold = true)
        // D59: the app's logo beside its name. The launcher icon itself (adaptive icon): it draws in the device's
        // icon shape, as on the home screen. Decorative: the name next to it is read out.
        val logo = android.widget.ImageView(this).apply {
            setImageDrawable(getDrawable(R.mipmap.ic_launcher))
            importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        col.add(android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(logo, android.widget.LinearLayout.LayoutParams(dp(52), dp(52)).apply { marginEnd = dp(14) })
            addView(title, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
        })
        // Hidden access (debug build only): Result screen with demo data.
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            title.setOnLongClickListener {
                MeasureSession.startDemo()
                startActivity(Intent(this, ResultActivity::class.java))
                true
            }
        }
        val expert = AppMode.expert(this)
        col.add(modeSelector(expert), 12)
        // One state card: the main switch (sprint 7: pauses the whole correction, without restart),
        // then one line with the current output and its profile.
        val sw = card()
        mainSwitch = android.widget.Switch(this).apply {
            setText(R.string.home_switch)
            textSize = 18f
            setOnCheckedChangeListener { _, on ->
                if (syncing) return@setOnCheckedChangeListener
                this.haptic(if (on) io.github.mpastilles.justeson.ui.Haptic.TOGGLE_ON else io.github.mpastilles.justeson.ui.Haptic.TOGGLE_OFF)  // D58
                if (on) io.github.mpastilles.justeson.eq.EqService.resume(this@MainActivity)
                else io.github.mpastilles.justeson.eq.EqService.shutdown(this@MainActivity)
                // The service applies the pause asynchronously: refresh after a short delay.
                output.postDelayed({ refreshState() }, 400)
                refreshState(paused = !on)
            }
        }
        sw.addView(mainSwitch)
        output = label(size = 15f) as TextView
        sw.addView(output)
        switchHint = label(size = 13f) as TextView
        sw.addView(switchHint)
        col.add(sw, 16)
        newBox = card()
        newBox.visibility = android.view.View.GONE
        col.add(newBox, 16)
        btBox = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL; visibility = android.view.View.GONE }
        btBox.addView(notice(ChipKind.WARN).also { it.setText(R.string.bt_perm_banner) })
        btBox.addView(
            button(R.string.bt_perm_ok) { btRequestedAt = PermissionPrompts.requestBluetooth(this, REQ_BT) }.also { glideSecondary += it },
            android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) },
        )
        col.add(btBox, 16)
        // D55: what the person wants to correct, then what is saved; the tools only in Expert mode.
        col.add(label(R.string.home_fix_title, 18f, bold = true), 24)
        col.add(button(R.string.home_fix_speaker) { startActivity(Intent(this, MeasureSetupActivity::class.java)) }.also { it.asPrimary(); glidePrimary += it }.withIcon(R.drawable.ic_speaker), 8)
        col.add(caption(R.string.home_fix_speaker_hint))
        col.add(button(R.string.home_fix_headphones) { startActivity(Intent(this, ImportActivity::class.java)) }.also { glideSecondary += it }.withIcon(R.drawable.ic_headphones), 8)
        col.add(caption(R.string.home_fix_headphones_hint))
        col.add(label(R.string.home_devices, 18f, bold = true), 24)
        col.add(button(R.string.home_devices_open) { startActivity(Intent(this, DevicesActivity::class.java)) }.also { glideSecondary += it }.withIcon(R.drawable.ic_format_list_bulleted), 8)
        if (expert) {
            // D55 (replaces D32): the technical tools, also in the published version, in Expert mode only.
            col.add(label(R.string.home_tools, 18f, bold = true).withIcon(R.drawable.ic_build), 24)
            col.add(button(R.string.home_mic_calibration) { startActivity(Intent(this, MicCalibrationActivity::class.java)) }.also { glideSecondary += it }, 8)
            col.add(button(R.string.home_method) { startActivity(Intent(this, MethodActivity::class.java)) }.also { glideSecondary += it }, 8)
            col.add(button(R.string.home_mic) { startActivity(Intent(this, MicTestActivity::class.java)) }.also { glideSecondary += it }, 8)
            col.add(button(R.string.home_eq) { startActivity(Intent(this, EqTestActivity::class.java)) }.also { glideSecondary += it }, 8)
        }
        col.add(button(R.string.home_settings) { startActivity(Intent(this, SettingsActivity::class.java)) }.also { glideSecondary += it }.withIcon(R.drawable.ic_settings), 24)
        if (expert) {
            val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "?"
            col.add(label(size = 13f).apply { text = getString(R.string.home_version, version) }, 8)
        }
        setContentView(sv)
        // D49: the intro, once (also after an update from a version without it); again from Settings.
        if (savedInstanceState == null && !GuideActivity.seen(this)) { introOnTop = true; GuideActivity.show(this) }
    }

    override fun onResume() {
        super.onResume()
        // Default names of the speaker and the wired output in the current language (if it changed).
        io.github.mpastilles.justeson.devices.DeviceActions.ensureBuiltins(this)
        // Switching runs permanently once the app has been opened (a device connected later is
        // handled), unless the main switch is paused: start() then does nothing.
        runCatching { io.github.mpastilles.justeson.eq.EqService.start(this) }
        refreshState()
        // A profile deleted from a screen that returns here (D58): "Undo" at the bottom.
        io.github.mpastilles.justeson.devices.DeviceActions.showPendingUndo(this, null) { refreshState() }
        // D70: Bluetooth permission asked here, once, when the person comes back from the intro (or after an update).
        if (PermissionPrompts.askAtHome(DeviceActions.needsBluetoothPermission(this), PermissionPrompts.bluetoothAsked(this), introOnTop)) {
            PermissionPrompts.markBluetoothAsked(this)
            DeviceActions.explainAndRequestBluetooth(this, REQ_BT) { }
        }
        introOnTop = false
        // Registering calls onAudioDevicesAdded at once with the current devices: one extra reading, harmless.
        getSystemService(android.media.AudioManager::class.java).registerAudioDeviceCallback(devicesChanged, main)
    }

    override fun onPause() {
        super.onPause()
        getSystemService(android.media.AudioManager::class.java).unregisterAudioDeviceCallback(devicesChanged)
        main.removeCallbacksAndMessages(null)
    }

    @Deprecated("API classique, pas d'AndroidX")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        @Suppress("DEPRECATION")
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_BT) return
        val granted = !DeviceActions.needsBluetoothPermission(this)
        // Only after the button of the reminder: the first question never sends the person to the system settings.
        val elapsed = if (btRequestedAt == 0L) Long.MAX_VALUE else android.os.SystemClock.elapsedRealtime() - btRequestedAt
        btRequestedAt = 0L
        if (PermissionPrompts.refusedSilently(granted, elapsed)) PermissionPrompts.openAppSettings(this)
        if (granted) DeviceActions.requestRefresh(this)
        refreshState()
        // The engine merges the masked-address entry into the real device: state read again once done.
        if (granted) output.postDelayed({ if (!isFinishing && !isDestroyed) refreshState() }, 1_500)
    }

    private fun refreshState(paused: Boolean = io.github.mpastilles.justeson.eq.EqService.isPaused(this)) {
        btBox.visibility = if (DeviceActions.needsBluetoothPermission(this)) android.view.View.VISIBLE else android.view.View.GONE
        val o = OutputGuard.current(this)
        // Paused, the engine does not save new devices: done here, so that the type can be chosen all the same.
        val dev = DeviceActions.currentDevice(this) ?: if (!paused) null else DeviceActions.currentOutput(this)?.let {
            DeviceLogic.discover(it, FileDeviceRegistry.of(this), System.currentTimeMillis())
            DeviceActions.currentDevice(this)
        }
        showNewDevice(dev?.takeIf { it.category == null && DeviceLogic.lockedCategory(it) == null })
        val profile = if (paused) getString(R.string.home_paused_line)
        else dev?.takeIf { it.enabled }?.activeProfile?.name ?: getString(R.string.home_profile_none)
        // The saved device name (renamed by the person, "Phone speaker" for the built-in one) reads better than
        // the product name Android gives the built-in speaker (the phone model).
        val name = dev?.name ?: o.name
        // Non-breaking spaces: the profile name wraps as one block, never "Profile" / "1".
        output.text = getString(R.string.home_output, name, profile.replace(' ', '\u00A0'))
        syncing = true
        mainSwitch.isChecked = !paused
        syncing = false
        // Only when paused, and only in Normal mode: Expert shows no text under the switch (pause is in the line).
        switchHint.setText(R.string.home_switch_off)
        switchHint.visibility = if (paused && !AppMode.expert(this)) android.view.View.VISIBLE else android.view.View.GONE
    }

    /** Card of a device whose type is not chosen yet (D73): confirm the declared type, or choose another one. */
    private fun showNewDevice(d: KnownDevice?) {
        newBox.visibility = if (d == null) android.view.View.GONE else android.view.View.VISIBLE
        newBox.removeAllViews()
        if (d == null) return
        val btClass = if (d.key.kind == OutputKind.BLUETOOTH) OutputGuard.bluetoothClass(this, d.key.address) else null
        val declared = DeviceLogic.declaredCategory(btClass)
        fun add(v: android.view.View) = newBox.addView(v, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        newBox.addView(label(size = 18f, bold = true).apply { text = getString(R.string.home_new_title, d.name) })
        add(label(size = 14f).apply {
            text = if (declared == null) getString(R.string.home_new_unknown)
            else getString(R.string.home_new_declared, getString(declared.labelRes()))
        })
        if (declared != null) add(button(R.string.home_new_choose) { saveType(d, declared) }.also {
            it.text = getString(R.string.device_category_confirm, getString(declared.labelRes()))
            it.asPrimary()
        })
        add(button(if (declared == null) R.string.home_new_choose else R.string.home_new_other) {
            DeviceTypePrompts.choose(this, d.name, btClass) { saveType(d, it) }
        }.also { if (declared == null) it.asPrimary() })
    }

    private fun saveType(d: KnownDevice, category: DeviceCategory) {
        try {
            val reg = FileDeviceRegistry.of(this)
            // Read again: the engine may have saved the device since the card was drawn.
            synchronized(reg) { reg.get(d.key)?.let { reg.save(it.copy(category = category)) } }
            io.github.mpastilles.justeson.eq.EqService.cancelNewDevice(this, d.key)
        } catch (e: Exception) {
            android.widget.Toast.makeText(this, getString(R.string.result_apply_error, UiMessages.error(this, e)), android.widget.Toast.LENGTH_LONG).show()
        }
        DeviceActions.requestRefresh(this)
        refreshState()
    }

    /**
     * D58: long press on the app icon offers "New measurement" and "My devices". Dynamic shortcuts (not a static XML
     * file): they follow the package of the build (the dev build has its own) and the language of the app.
     * Each opens over the home screen, so that back returns to it.
     */
    private fun publishShortcuts() {
        val sm = getSystemService(android.content.pm.ShortcutManager::class.java) ?: return
        val home = Intent(this, MainActivity::class.java).setAction(Intent.ACTION_MAIN)
        fun shortcut(id: String, short: Int, long: Int, icon: Int, target: Class<*>) =
            android.content.pm.ShortcutInfo.Builder(this, id)
                .setShortLabel(getString(short))
                .setLongLabel(getString(long))
                .setIcon(android.graphics.drawable.Icon.createWithResource(this, icon))
                .setIntents(arrayOf(home, Intent(this, target).setAction(Intent.ACTION_VIEW)))
                .build()
        runCatching {
            sm.dynamicShortcuts = listOf(
                shortcut("measure", R.string.shortcut_measure_short, R.string.shortcut_measure_long, R.drawable.shortcut_measure, MeasureSetupActivity::class.java),
                shortcut("devices", R.string.shortcut_devices_short, R.string.shortcut_devices_long, R.drawable.shortcut_devices, DevicesActivity::class.java),
            )
        }
    }

    /** Home buttons whose colour glides with the meter on a mode change (D57). */
    private val glidePrimary = mutableListOf<android.widget.Button>()
    private val glideSecondary = mutableListOf<android.widget.Button>()

    /** Colours of a mode, raw palette (whatever the mode shown): fill and text on it, readable accent. */
    private class ModeColors(val fill: Int, val onFill: Int, val accent: Int)

    private fun modeColors(expert: Boolean) = ModeColors(
        getColor(if (expert) R.color.js_accent_fill_expert else R.color.js_accent_fill),
        getColor(if (expert) R.color.js_on_accent_fill_expert else R.color.js_on_accent_fill),
        getColor(if (expert) R.color.js_accent_expert else R.color.js_accent),
    )

    /** D57: each mode button keeps its own colour (fluorescent mint / violet), as on the meter. */
    private fun styleModeButton(b: android.widget.Button, expertButton: Boolean, chosen: Boolean) {
        val c = modeColors(expertButton)
        // Outline text: the readable accent of that mode (a fluorescent fill is too light for text).
        if (chosen) b.asPrimary(c.fill, c.onFill) else b.asSecondary(c.accent)
    }

    /** Colours of the home buttons and switch at [t] of the way from one mode to the other (D57). */
    private fun glide(from: ModeColors, to: ModeColors, t: Float) {
        val fill = mixColor(from.fill, to.fill, t)
        val onFill = mixColor(from.onFill, to.onFill, t)
        val accent = mixColor(from.accent, to.accent, t)
        glidePrimary.forEach { it.asPrimary(fill, onFill) }
        glideSecondary.forEach { it.asSecondary(accent) }  // their icons are drawn in the text colour: they follow
        if (mainSwitch.isChecked) {
            mainSwitch.thumbTintList = android.content.res.ColorStateList.valueOf(accent)
            mainSwitch.trackTintList = android.content.res.ColorStateList.valueOf(mixColor(accent and 0x00FFFFFF, accent, 0.35f))
        }
    }

    /** Normal | Expert (D55): two buttons side by side, the chosen one filled; changing rebuilds the screen. */
    private fun modeSelector(expert: Boolean): android.view.View {
        val row = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
        val meter = io.github.mpastilles.justeson.ui.LevelMeterView(this, if (expert) 1f else 0.5f)
        var switching = false
        val modeButtons = HashMap<Boolean, android.widget.Button>()
        for ((on, res) in listOf(false to R.string.mode_normal, true to R.string.mode_expert)) {
            val b = button(res) {
                if (on != AppMode.expert(this) && !switching) {
                    // D57: the meter glides on this screen first, then the screen is rebuilt in the new mode. The
                    // chosen button fills at once; the other buttons and the switch glide with the meter.
                    switching = true
                    styleModeButton(modeButtons.getValue(on), on, chosen = true)
                    styleModeButton(modeButtons.getValue(!on), !on, chosen = false)
                    val from = modeColors(!on)
                    val to = modeColors(on)
                    meter.animateTo(if (on) 1f else 0.5f, onProgress = { t -> glide(from, to, t) }) {
                        AppMode.setExpert(this, on); recreate()
                    }
                }
            }
            modeButtons[on] = b
            styleModeButton(b, on, chosen = on == expert)
            b.contentDescription = getString(if (on == expert) R.string.mode_chosen else R.string.mode_choose, getString(res))
            row.addView(b, android.widget.LinearLayout.LayoutParams(0, -2, 1f).apply { if (on) marginStart = dp(8) })
        }
        return android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            addView(row)
            addView(meter, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12); bottomMargin = dp(4) })
            addView(caption(if (expert) R.string.mode_expert_hint else R.string.mode_normal_hint))
        }
    }

    private companion object {
        const val REQ_BT = 4
    }
}
