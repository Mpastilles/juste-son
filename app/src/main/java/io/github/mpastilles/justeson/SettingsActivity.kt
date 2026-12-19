// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import io.github.mpastilles.justeson.dsp.ImportFormat
import io.github.mpastilles.justeson.dsp.ImportResult
import io.github.mpastilles.justeson.imports.ImportFiles
import io.github.mpastilles.justeson.imports.ImportHub
import io.github.mpastilles.justeson.imports.ImportLogic
import io.github.mpastilles.justeson.imports.decodeImportedText
import io.github.mpastilles.justeson.ui.add
import io.github.mpastilles.justeson.ui.asPrimary
import io.github.mpastilles.justeson.ui.asTextButton
import io.github.mpastilles.justeson.ui.button
import io.github.mpastilles.justeson.ui.card
import io.github.mpastilles.justeson.ui.dp
import io.github.mpastilles.justeson.ui.label
import io.github.mpastilles.justeson.ui.screen
import kotlin.concurrent.thread

/** Réglages : calibration du micro (US-16) et « À propos » (licences, version). */
class SettingsActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var micView: TextView
    private lateinit var removeBtn: android.widget.Button
    private var destroyed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val (sv, col) = screen()
        col.add(label(R.string.set_title, 26f, bold = true))

        col.add(label(R.string.set_mic_title, 18f, bold = true), 16)
        val micCard = card()
        micCard.addView(label(R.string.set_mic_intro, 13f))
        micView = label(size = 16f)
        micCard.addView(micView, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        col.add(micCard, 8)
        col.add(button(R.string.set_mic_import) { startActivityForResult(ImportFiles.pickIntent(), REQ_PICK) }.also { it.asPrimary() }, 8)
        removeBtn = col.add(button(R.string.set_mic_remove) {
            ImportHub.micCalibration(this).clear()
            Toast.makeText(this, R.string.set_mic_removed, Toast.LENGTH_SHORT).show()
            refresh()
        }.also { it.asTextButton() }, 0) as android.widget.Button

        col.add(label(R.string.set_about_title, 18f, bold = true), 24)
        val aboutCard = card()
        aboutCard.addView(label(R.string.set_about_license, 14f))
        aboutCard.addView(label(R.string.set_about_autoeq, 14f))
        val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "?"
        aboutCard.addView(label(size = 13f).apply { text = getString(R.string.home_version, version) })
        col.add(aboutCard, 8)
        col.add(button(R.string.set_about_mit_show) { showMit() }, 8)
        setContentView(sv)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroy() {
        destroyed = true
        super.onDestroy()
    }

    private fun refresh() {
        val name = ImportHub.micCalibration(this).fileName()
        micView.text = if (name == null) getString(R.string.set_mic_none) else getString(R.string.set_mic_current, name)
        removeBtn.isEnabled = name != null
    }

    private fun showMit() {
        val text = resources.openRawResource(R.raw.autoeq_license).bufferedReader().use { it.readText() }
        AlertDialog.Builder(this)
            .setTitle(R.string.set_about_mit_title)
            .setMessage(text)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    @Deprecated("API classique, pas d'AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (requestCode != REQ_PICK || resultCode != RESULT_OK) return
        thread(name = "calibration-read") {
            // Retour : message à afficher, nom du fichier enregistré (null = échec)
            val out: Pair<String, Boolean> = try {
                val name = ImportFiles.displayName(this, uri)
                val bytes = ImportFiles.readLimited(this, uri)
                if (bytes == null) getString(R.string.imp_err_big, ImportLogic.MAX_FILE_BYTES / (1024 * 1024)) to false
                else {
                    val text = decodeImportedText(bytes)
                    when (val r = ImportHub.importer.import(name, text, ImportFormat.MIC_CALIBRATION)) {
                        is ImportResult.Calibration -> {
                            ImportHub.micCalibration(this).save(name, text)
                            getString(R.string.imp_mic_saved) + (if (r.warnings.isEmpty()) "" else "\n" + r.warnings.joinToString("\n")) to true
                        }
                        is ImportResult.Failure -> getString(R.string.imp_err_import, r.message) to false
                        else -> getString(R.string.imp_err_import, getString(R.string.imp_format_mic)) to false
                    }
                }
            } catch (e: Throwable) {
                getString(R.string.imp_err_read, e.message ?: e.javaClass.simpleName) to false
            }
            main.post {
                if (destroyed) return@post
                Toast.makeText(this, out.first, Toast.LENGTH_LONG).show()
                refresh()
            }
        }
    }

    private companion object {
        const val REQ_PICK = 22
    }
}
