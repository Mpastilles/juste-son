// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.app.Activity
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.TextView
import io.github.mpastilles.justeson.correction.CorrectionHub
import io.github.mpastilles.justeson.flow.MeasureSession
import io.github.mpastilles.justeson.safety.OutputGuard
import io.github.mpastilles.justeson.ui.asPrimary
import io.github.mpastilles.justeson.ui.add
import io.github.mpastilles.justeson.ui.button
import io.github.mpastilles.justeson.ui.label
import io.github.mpastilles.justeson.ui.screen

class MainActivity : Activity() {
    private lateinit var output: TextView
    private lateinit var correctionBtn: Button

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
        col.add(label(R.string.home_subtitle))
        correctionBtn = col.add(button(R.string.home_correction) { startActivity(Intent(this, CorrectionActivity::class.java)) }, 24) as Button
        correctionBtn.visibility = View.GONE
        col.add(button(R.string.home_measure) { startActivity(Intent(this, MeasureSetupActivity::class.java)) }.also { it.asPrimary() }, 12)
        col.add(label(R.string.home_tests, 14f), 24)
        col.add(button(R.string.home_eq) { startActivity(Intent(this, EqTestActivity::class.java)) }, 0)
        col.add(button(R.string.home_mic) { startActivity(Intent(this, MicTestActivity::class.java)) }, 8)
        output = label() as TextView
        col.add(output, 24)
        val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "?"
        col.add(label().apply { text = getString(R.string.home_version, version) }, 16)
        setContentView(sv)
    }

    override fun onResume() {
        super.onResume()
        val c = CorrectionHub.store(this).load()
        correctionBtn.visibility = if (c != null) View.VISIBLE else View.GONE
        CorrectionHub.ensureRunning(this, c)
        val o = OutputGuard.current(this)
        output.text = getString(R.string.home_output, o.name, getString(o.typeLabelRes))
    }
}
