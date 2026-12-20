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
import io.github.mpastilles.justeson.ui.asPrimary
import io.github.mpastilles.justeson.ui.asTextButton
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
        val (sv, col) = screen()
        val title = label(R.string.app_name, 32f, bold = true)
        col.add(title)
        // Accès caché (build debug seulement) : écran Résultat avec des données de démonstration.
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            title.setOnLongClickListener {
                MeasureSession.startDemo()
                startActivity(Intent(this, ResultActivity::class.java))
                true
            }
        }
        col.add(label(if (BuildConfig.DEBUG) R.string.home_subtitle_dev else R.string.home_subtitle, 14f))
        // Carte d'état : sortie audio et profil actif
        val status = card()
        output = label() as TextView
        status.addView(output)
        col.add(status, 16)
        // Interrupteur général (sprint 7) : met toute la correction en pause, sans relance.
        val sw = card()
        mainSwitch = android.widget.Switch(this).apply {
            setText(R.string.home_switch)
            textSize = 18f
            setOnCheckedChangeListener { _, on ->
                if (syncing) return@setOnCheckedChangeListener
                if (on) io.github.mpastilles.justeson.eq.EqService.resume(this@MainActivity)
                else io.github.mpastilles.justeson.eq.EqService.shutdown(this@MainActivity)
                // Le service applique la pause de façon asynchrone : on rafraîchit après un court délai.
                output.postDelayed({ refreshState() }, 400)
                refreshState(paused = !on)
            }
        }
        sw.addView(mainSwitch)
        switchHint = label(size = 13f) as TextView
        sw.addView(switchHint)
        col.add(sw, 8)
        // Une seule action principale
        col.add(button(R.string.home_measure) { startActivity(Intent(this, MeasureSetupActivity::class.java)) }.also { it.asPrimary() }, 16)
        col.add(button(R.string.home_devices) { startActivity(Intent(this, DevicesActivity::class.java)) }, 8)
        col.add(button(R.string.home_import) { startActivity(Intent(this, ImportActivity::class.java)) }, 8)
        col.add(button(R.string.home_settings) { startActivity(Intent(this, SettingsActivity::class.java)) }, 8)
        // D32 : « Tests techniques » seulement en version de développement.
        if (BuildConfig.DEBUG) {
            col.add(label(R.string.home_tests, 18f, bold = true), 24)
            col.add(button(R.string.home_eq) { startActivity(Intent(this, EqTestActivity::class.java)) }.also { it.asTextButton() }, 0)
            col.add(button(R.string.home_mic) { startActivity(Intent(this, MicTestActivity::class.java)) }.also { it.asTextButton() }, 0)
        }
        val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "?"
        col.add(label(size = 13f).apply { text = getString(R.string.home_version, version) }, 16)
        setContentView(sv)
    }

    override fun onResume() {
        super.onResume()
        // Noms par défaut du haut-parleur et de la sortie filaire dans la langue actuelle (si elle a changé).
        io.github.mpastilles.justeson.devices.DeviceActions.ensureBuiltins(this)
        // La bascule tourne en permanence dès que l’app a été ouverte (un appareil connecté plus tard est
        // pris en charge), sauf si l’interrupteur général est en pause : start() ne fait alors rien.
        runCatching { io.github.mpastilles.justeson.eq.EqService.start(this) }
        refreshState()
    }

    private fun refreshState(paused: Boolean = io.github.mpastilles.justeson.eq.EqService.isPaused(this)) {
        val o = OutputGuard.current(this)
        val dev = DeviceActions.currentDevice(this)
        val profile = if (paused) getString(R.string.home_paused_line)
        else dev?.takeIf { it.enabled }?.activeProfile?.let { getString(R.string.home_profile_line, it.name) }
            ?: getString(R.string.home_profile_none)
        output.text = getString(R.string.home_output, o.name, getString(o.typeLabelRes)) + "\n" + profile
        syncing = true
        mainSwitch.isChecked = !paused
        syncing = false
        switchHint.setText(if (paused) R.string.home_switch_off else R.string.home_switch_on)
    }
}
