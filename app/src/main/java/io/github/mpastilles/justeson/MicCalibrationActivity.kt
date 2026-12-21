// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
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

/**
 * Microphone calibration (US-16): the single place where a calibration file is loaded or removed, from the
 * tools of the home screen in Expert mode (D55; it used to be in Settings and in the import screen).
 */
class MicCalibrationActivity : LocalizedActivity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var micView: TextView
    private lateinit var removeBtn: Button
    private var destroyed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val (sv, col) = screen()
        col.add(label(R.string.set_mic_title, 26f, bold = true))
        val micCard = card()
        micCard.addView(label(R.string.set_mic_intro, 13f))
        micView = label(size = 16f)
        micCard.addView(micView, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        col.add(micCard, 16)
        col.add(button(R.string.set_mic_import) { startActivityForResult(ImportFiles.pickIntent(), REQ_PICK) }.also { it.asPrimary() }, 8)
        removeBtn = col.add(button(R.string.set_mic_remove) {
            ImportHub.micCalibration(this).clear()
            Toast.makeText(this, R.string.set_mic_removed, Toast.LENGTH_SHORT).show()
            refresh()
        }.also { it.asTextButton() }, 0) as Button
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

    @Deprecated("API classique, pas d'AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK || requestCode != REQ_PICK) return
        thread(name = "calibration-read") {
            val msg: String = try {
                val name = ImportFiles.displayName(this, uri)
                val bytes = ImportFiles.readLimited(this, uri)
                if (bytes == null) getString(R.string.imp_err_big, ImportLogic.MAX_FILE_BYTES / (1024 * 1024))
                else {
                    val text = decodeImportedText(bytes)
                    when (val r = ImportHub.importer.import(name, text, ImportFormat.MIC_CALIBRATION)) {
                        is ImportResult.Calibration -> {
                            ImportHub.micCalibration(this).save(name, text)
                            getString(R.string.imp_mic_saved) + UiMessages.importWarnings(this, r).let { if (it.isEmpty()) "" else "\n" + it.joinToString("\n") }
                        }
                        is ImportResult.Failure -> getString(R.string.imp_err_import, UiMessages.importFailure(this, r))
                        else -> getString(R.string.imp_err_import, getString(R.string.imp_format_mic))
                    }
                }
            } catch (e: Throwable) {
                getString(R.string.imp_err_read, UiMessages.error(this, e))
            }
            main.post {
                if (destroyed) return@post
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                refresh()
            }
        }
    }

    private companion object {
        const val REQ_PICK = 22
    }
}
