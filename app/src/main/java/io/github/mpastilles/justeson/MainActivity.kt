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
import io.github.mpastilles.justeson.devices.HomeStep
import io.github.mpastilles.justeson.devices.KnownDevice
import io.github.mpastilles.justeson.devices.OutputKind
import io.github.mpastilles.justeson.eq.EqEngine
import io.github.mpastilles.justeson.flow.MeasureSession
import io.github.mpastilles.justeson.measure.MeasureMode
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
    private lateinit var mainSwitch: android.widget.Switch
    private lateinit var switchHint: TextView
    private var syncing = false
    /** Reminder shown while the Bluetooth permission is missing (D70). */
    private lateinit var btBox: android.widget.LinearLayout
    /** The intro has just been started from onCreate: it covers this screen on the first onResume. */
    private var introOnTop = false
    private var btRequestedAt = 0L
    /** The connected device and its next step (D76); a new device's type is confirmed or chosen here (D73). */
    private lateinit var deviceBox: android.widget.LinearLayout
    /** What [deviceBox] shows: rebuilt only when it changes, never under the finger. */
    private var shownDevice: List<Any?>? = null

    // Output connected or disconnected while this screen is shown. Read twice, as in DevicesActivity: the engine needs
    // a moment to settle on the new output and save a new device.
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val devicesChanged = object : android.media.AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out android.media.AudioDeviceInfo>) = outputChanged()
        override fun onAudioDevicesRemoved(removed: Array<out android.media.AudioDeviceInfo>) = outputChanged()
    }

    private fun outputChanged() {
        main.removeCallbacksAndMessages(null)
        for (delay in longArrayOf(700, 2_200, 4_500)) main.postDelayed({ if (!isFinishing && !isDestroyed) refreshState() }, delay)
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
        // The main switch (sprint 7): pauses the whole correction, without restart.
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
                mainSwitch.postDelayed({ refreshState() }, 400)
                refreshState(paused = !on)
            }
        }
        sw.addView(mainSwitch)
        switchHint = label(size = 13f) as TextView
        sw.addView(switchHint)
        col.add(sw, 16)
        btBox = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL; visibility = android.view.View.GONE }
        btBox.addView(notice(ChipKind.WARN).also { it.setText(R.string.bt_perm_banner) })
        btBox.addView(
            button(R.string.bt_perm_ok) { btRequestedAt = PermissionPrompts.requestBluetooth(this, REQ_BT) }.also { glideSecondary += it },
            android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) },
        )
        col.add(btBox, 16)
        deviceBox = card()
        col.add(deviceBox, 16)
        col.add(label(R.string.home_devices, 18f, bold = true), 24)
        col.add(button(R.string.home_devices_open) { startActivity(Intent(this, DevicesActivity::class.java)) }.also { glideSecondary += it }.withIcon(R.drawable.ic_format_list_bulleted), 8)
        if (expert) {
            // D80 (as in D55): the technical tools, in Expert mode only.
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
        if (granted) mainSwitch.postDelayed({ if (!isFinishing && !isDestroyed) refreshState() }, 1_500)
    }

    private fun refreshState(paused: Boolean = io.github.mpastilles.justeson.eq.EqService.isPaused(this)) {
        btBox.visibility = if (DeviceActions.needsBluetoothPermission(this)) android.view.View.VISIBLE else android.view.View.GONE
        // A new device is saved here if the engine has not done it yet (or is paused): its type can be asked at once.
        val dev = DeviceActions.currentDevice(this) ?: DeviceActions.currentOutput(this)?.let {
            DeviceLogic.discover(it, FileDeviceRegistry.of(this), System.currentTimeMillis())
            DeviceActions.currentDevice(this)
        }
        showDevice(dev, OutputGuard.current(this), paused)
        syncing = true
        mainSwitch.isChecked = !paused
        syncing = false
        switchHint.setText(R.string.home_switch_off)
        switchHint.visibility = if (paused) android.view.View.VISIBLE else android.view.View.GONE
    }

    /** D76: the connected device, its state, and one main button: the next step ([HomeStep]). */
    private fun showDevice(d: KnownDevice?, out: OutputGuard.OutputInfo, paused: Boolean) {
        val canMeasure = !out.blocked
        val step = HomeStep.of(d, OutputGuard.isPhoneSpeakerType(out.type), canMeasure, paused)
        val btClass = if (step == HomeStep.CHOOSE_TYPE && d?.key?.kind == OutputKind.BLUETOOTH) OutputGuard.bluetoothClass(this, d.key.address) else null
        val profile = d?.activeProfile
        val partly = step == HomeStep.LISTEN && EqEngine.partlyApplied
        val state = listOf(step, d?.key, d?.name ?: out.name, d?.category, profile?.id, profile?.name, canMeasure, btClass, partly)
        if (state == shownDevice) return
        shownDevice = state
        deviceBox.removeAllViews()
        glideCardPrimary.clear()
        glideCardSecondary.clear()

        fun add(v: android.view.View) = deviceBox.addView(v, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        fun title(text: String) = deviceBox.addView(label(size = 18f, bold = true).also { it.text = text })
        fun line(text: String) = add(label(size = 14f).also { it.text = text })
        fun primary(res: Int, icon: Int? = null, onClick: () -> Unit) =
            add(button(res, onClick).also { it.asPrimary(); glideCardPrimary += it; if (icon != null) it.withIcon(icon) })
        fun secondary(res: Int, icon: Int? = null, onClick: () -> Unit) =
            add(button(res, onClick).also { glideCardSecondary += it; if (icon != null) it.withIcon(icon) })
        // A correction exists: another measurement, or another import, whichever this output allows.
        fun redo() = if (canMeasure) secondary(R.string.home_measure, R.drawable.ic_speaker) { measure(d) }
        else secondary(R.string.home_import, R.drawable.ic_headphones) { import(d) }

        when (step) {
            HomeStep.CONNECT -> title(getString(R.string.home_connect_title))
            HomeStep.CHOOSE_TYPE -> title(getString(R.string.home_new_title, d!!.name))
            else -> title(d?.name ?: out.name)
        }
        when (step) {
            HomeStep.CONNECT -> {
                line(getString(R.string.home_connect_text))
                primary(R.string.home_connect) { runCatching { startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)) } }
            }
            HomeStep.CHOOSE_TYPE -> typeChoice(d!!, btClass, ::line, { res, f -> primary(res, null, f) }, { res, f -> secondary(res, null, f) })
            HomeStep.MEASURE -> {
                line(getString(R.string.home_measure_text))
                primary(R.string.home_measure_do, R.drawable.ic_speaker) { measure(d) }
            }
            HomeStep.IMPORT -> {
                line(getString(R.string.home_import_text))
                primary(R.string.home_import, R.drawable.ic_headphones) { import(d) }
            }
            HomeStep.MEASURE_OR_IMPORT -> {
                line(getString(R.string.home_either_text))
                primary(R.string.home_measure_do, R.drawable.ic_speaker) { measure(d) }
                secondary(R.string.home_import, R.drawable.ic_headphones) { import(d) }
            }
            HomeStep.LISTEN -> {
                line(getString(R.string.home_state_on, profile!!.name))
                if (partly) add(notice(ChipKind.WARN).also { it.setText(R.string.eq_partly_applied) })  // D79
                primary(R.string.home_listen, R.drawable.ic_hearing) { startActivity(DeviceActions.profileIntent(this, CorrectionActivity::class.java, d.key, profile.id)) }
                if (canMeasure && profile.correction.mode != MeasureMode.IMPORT) secondary(R.string.corr_verify, R.drawable.ic_verified) { verify(d, profile.id) }
                redo()
            }
            HomeStep.RESUME -> {
                line(getString(R.string.home_state_paused, profile!!.name))
                primary(R.string.home_resume) { mainSwitch.isChecked = true }
            }
            HomeStep.TURN_ON -> {
                line(getString(R.string.home_state_off, profile!!.name))
                primary(R.string.home_turn_on) { change(d) { it.copy(enabled = true) } }
                redo()
            }
            HomeStep.CHOOSE_PROFILE -> {
                line(getString(R.string.home_state_none))
                primary(R.string.home_choose_profile, R.drawable.ic_format_list_bulleted) {
                    startActivity(Intent(this, DeviceActivity::class.java).putExtra(DeviceActions.EXTRA_DEVICE_KEY, DeviceLogic.keyString(d!!.key)))
                }
                redo()
            }
        }
    }

    /** Device whose type is not chosen yet (D73): confirm the declared type, or choose another one. */
    private fun typeChoice(
        d: KnownDevice, btClass: Int?, line: (String) -> Unit,
        primary: (Int, () -> Unit) -> Unit, secondary: (Int, () -> Unit) -> Unit,
    ) {
        val declared = DeviceLogic.declaredCategory(btClass)
        val choose = { DeviceTypePrompts.choose(this, d.name, btClass) { saveType(d, it) } }
        if (declared == null) {
            line(getString(R.string.home_new_unknown))
            primary(R.string.home_new_choose, choose)
        } else {
            line(getString(R.string.home_new_declared, getString(declared.labelRes())))
            primary(R.string.home_new_choose) { saveType(d, declared) }
            glideCardPrimary.last().text = getString(R.string.device_category_confirm, getString(declared.labelRes()))
            secondary(R.string.home_new_other, choose)
        }
    }

    /** Measurement of the connected device: its type sets the place (car or room) and the target sound. */
    private fun measure(d: KnownDevice?) = startActivity(
        Intent(this, MeasureSetupActivity::class.java).putExtra(DeviceActions.EXTRA_TARGET, DeviceLogic.defaultTarget(d?.category).name),
    )

    private fun import(d: KnownDevice?) = startActivity(Intent(this, ImportActivity::class.java).also { i ->
        if (d != null) i.putExtra(DeviceActions.EXTRA_DEVICE_KEY, DeviceLogic.keyString(d.key))
    })

    /** Opened over the profile screen: the end of the verification returns to it. */
    private fun verify(d: KnownDevice, profileId: String) {
        if (!DeviceActions.isLive(this, d.key, profileId)) {
            android.widget.Toast.makeText(this, R.string.corr_verify_need_active, android.widget.Toast.LENGTH_LONG).show()
            return
        }
        startActivities(arrayOf(
            DeviceActions.profileIntent(this, CorrectionActivity::class.java, d.key, profileId),
            DeviceActions.profileIntent(this, MeasureSetupActivity::class.java, d.key, profileId).putExtra(MeasureSetupActivity.EXTRA_VERIFY, true),
        ))
    }

    private fun saveType(d: KnownDevice, category: DeviceCategory) {
        change(d) { it.copy(category = category) }
        io.github.mpastilles.justeson.eq.EqService.cancelNewDevice(this, d.key)
    }

    private fun change(d: KnownDevice, f: (KnownDevice) -> KnownDevice) {
        try {
            val reg = FileDeviceRegistry.of(this)
            // Read again: the engine may have saved the device since the card was drawn.
            synchronized(reg) { reg.get(d.key)?.let { reg.save(f(it)) } }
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
    private val glideSecondary = mutableListOf<android.widget.Button>()
    /** Same, for the buttons of the device card, replaced each time it is rebuilt. */
    private val glideCardPrimary = mutableListOf<android.widget.Button>()
    private val glideCardSecondary = mutableListOf<android.widget.Button>()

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
        glideCardPrimary.forEach { it.asPrimary(fill, onFill) }
        (glideSecondary + glideCardSecondary).forEach { it.asSecondary(accent) }  // their icons are drawn in the text colour: they follow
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
