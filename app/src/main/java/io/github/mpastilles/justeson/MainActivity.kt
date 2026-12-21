// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.app.Activity
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.widget.TextView
import io.github.mpastilles.justeson.devices.DeviceActions
import io.github.mpastilles.justeson.eq.EqEngine
import io.github.mpastilles.justeson.flow.MeasureSession
import io.github.mpastilles.justeson.safety.OutputGuard
import io.github.mpastilles.justeson.ui.withIcon
import io.github.mpastilles.justeson.ui.haptic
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
        // D55: what the person wants to correct, then what is saved; the tools only in Expert mode.
        col.add(label(R.string.home_fix_title, 18f, bold = true), 24)
        col.add(button(R.string.home_fix_speaker) { startActivity(Intent(this, MeasureSetupActivity::class.java)) }.also { it.asPrimary() }.withIcon(R.drawable.ic_speaker), 8)
        col.add(caption(R.string.home_fix_speaker_hint))
        col.add(button(R.string.home_fix_headphones) { startActivity(Intent(this, ImportActivity::class.java)) }.withIcon(R.drawable.ic_headphones), 8)
        col.add(caption(R.string.home_fix_headphones_hint))
        col.add(label(R.string.home_devices, 18f, bold = true), 24)
        col.add(button(R.string.home_devices_open) { startActivity(Intent(this, DevicesActivity::class.java)) }.withIcon(R.drawable.ic_format_list_bulleted), 8)
        if (expert) {
            // D55 (replaces D32): the technical tools, also in the published version, in Expert mode only.
            col.add(label(R.string.home_tools, 18f, bold = true).withIcon(R.drawable.ic_build), 24)
            col.add(button(R.string.home_mic_calibration) { startActivity(Intent(this, MicCalibrationActivity::class.java)) }, 8)
            col.add(button(R.string.home_method) { startActivity(Intent(this, MethodActivity::class.java)) }, 8)
            col.add(button(R.string.home_mic) { startActivity(Intent(this, MicTestActivity::class.java)) }, 8)
            col.add(button(R.string.home_eq) { startActivity(Intent(this, EqTestActivity::class.java)) }, 8)
        }
        col.add(button(R.string.home_settings) { startActivity(Intent(this, SettingsActivity::class.java)) }.withIcon(R.drawable.ic_settings), 24)
        if (expert) {
            val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "?"
            col.add(label(size = 13f).apply { text = getString(R.string.home_version, version) }, 8)
        }
        setContentView(sv)
        // D49: the intro, once (also after an update from a version without it); again from Settings.
        if (savedInstanceState == null && !GuideActivity.seen(this)) GuideActivity.show(this)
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
    }

    private fun refreshState(paused: Boolean = io.github.mpastilles.justeson.eq.EqService.isPaused(this)) {
        val o = OutputGuard.current(this)
        val dev = DeviceActions.currentDevice(this)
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

    /** Normal | Expert (D55): two buttons side by side, the chosen one filled; changing rebuilds the screen. */
    private fun modeSelector(expert: Boolean): android.view.View {
        val row = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
        val meter = io.github.mpastilles.justeson.ui.LevelMeterView(this, if (expert) 1f else 0.5f)
        var switching = false
        for ((on, res) in listOf(false to R.string.mode_normal, true to R.string.mode_expert)) {
            val b = button(res) {
                if (on != AppMode.expert(this) && !switching) {
                    // D57: the meter glides on this screen first, then the screen is rebuilt in the new mode.
                    switching = true
                    meter.animateTo(if (on) 1f else 0.5f) { AppMode.setExpert(this, on); recreate() }
                }
            }
            // D57: each mode button keeps its own colour (fluorescent mint / violet), as on the meter.
            val fill = getColor(if (on) R.color.js_accent_fill_expert else R.color.js_accent_fill)
            val onFill = getColor(if (on) R.color.js_on_accent_fill_expert else R.color.js_on_accent_fill)
            // Outline text: the readable accent of that mode (a fluorescent fill is too light for text).
            val text = getColor(if (on) R.color.js_accent_expert else R.color.js_accent)
            if (on == expert) b.asPrimary(fill, onFill) else b.asSecondary(text)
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
}
