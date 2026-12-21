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

/** Settings: language, backup of the profiles, expert option (Expert mode, D55) and "About" (licences, version). */
class SettingsActivity : LocalizedActivity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var langView: TextView
    private var destroyed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val (sv, col) = screen()
        col.add(label(R.string.set_title, 26f, bold = true))
        col.add(GuideActivity.reviewButton(this) { Guide.SETTINGS })

        // Language (system, French, English)
        col.add(label(R.string.set_lang_title, 18f, bold = true), 16)
        val expert = AppMode.expert(this)
        val langCard = card()
        if (expert) langCard.addView(label(R.string.set_lang_intro, 13f))
        langView = label(size = 16f)
        langCard.addView(langView, LinearLayout.LayoutParams(-1, -2).apply { if (expert) topMargin = dp(8) })
        col.add(langCard, 8)
        col.add(button(R.string.set_lang_change) { chooseLanguage() }, 8)
        // The microphone calibration has its own screen, from the tools of the home screen (D55).

        // Backup of devices and profiles (sprint 7): export to a file, import by merging.
        col.add(label(R.string.set_backup_title, 18f, bold = true), 24)
        val backupCard = card()
        backupCard.addView(label(AppMode.text(this, R.string.set_backup_intro_short, R.string.set_backup_intro), 13f))
        col.add(backupCard, 8)
        col.add(button(R.string.set_backup_export) { startActivityForResult(BackupFiles.createIntent(), REQ_EXPORT) }, 8)
        col.add(button(R.string.set_backup_import) { startActivityForResult(ImportFiles.pickIntent(), REQ_RESTORE) }, 8)

        // Expert option (D52): weights of the points, in Expert mode only (D55).
        if (expert) addExpertOption(col)

        col.add(label(R.string.set_about_title, 18f, bold = true), 24)
        val aboutCard = card()
        aboutCard.addView(label(R.string.set_about_license, 14f))
        aboutCard.addView(label(R.string.set_about_autoeq, 14f))
        val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "?"
        aboutCard.addView(label(size = 13f).apply { text = getString(R.string.home_version, version) })
        col.add(aboutCard, 8)
        col.add(button(R.string.set_intro_show) { GuideActivity.show(this) }, 8)
        col.add(button(R.string.set_about_mit_show) { showMit() }, 8)
        if (expert) col.add(button(R.string.set_report_copy) { copyReport() }, 8)
        setContentView(sv)
        // D50: what this screen is for (backing up the profiles above all), the first time.
        if (savedInstanceState == null) GuideActivity.showOnce(this, Guide.SETTINGS)
    }

    private fun addExpertOption(col: LinearLayout) {
        col.add(label(R.string.set_expert_title, 18f, bold = true), 24)
        val expertCard = card()
        expertCard.addView(android.widget.Switch(this).apply {
            setText(R.string.set_expert_weights)
            textSize = 16f
            setTextColor(getColor(R.color.js_text))
            minHeight = dp(48)
            isChecked = ExpertSettings.weightsEditable(this@SettingsActivity)
            setOnCheckedChangeListener { _, on -> ExpertSettings.setWeightsEditable(this@SettingsActivity, on) }
        })
        expertCard.addView(label(R.string.set_expert_weights_hint, 13f))
        col.add(expertCard, 8)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroy() {
        destroyed = true
        super.onDestroy()
    }

    private fun languageName(c: AppLanguage.Choice): String = when (c) {
        AppLanguage.Choice.SYSTEM -> getString(R.string.set_lang_system)
        AppLanguage.Choice.FRENCH -> "Français"   // names shown in their own language, not translated
        AppLanguage.Choice.ENGLISH -> "English"
    }

    /** Single-choice list; applying the language recreates the screens (see [AppLanguage]). */
    private fun chooseLanguage() {
        val choices = AppLanguage.Choice.entries
        val current = AppLanguage.current(this)
        AlertDialog.Builder(this)
            .setTitle(R.string.set_lang_title)
            .setSingleChoiceItems(choices.map { languageName(it) }.toTypedArray(), choices.indexOf(current)) { dialog, which ->
                dialog.dismiss()
                if (choices[which] == current) return@setSingleChoiceItems
                AppLanguage.set(this, choices[which])
                // API 33+: the system recreates the activity itself; API 28–32: the stack is restarted.
                AppLanguage.restartStack(this)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun refresh() {
        langView.text = getString(R.string.set_lang_current, languageName(AppLanguage.current(this)))
    }

    /** Copies the technical info (without personal data) for a bug report. */
    private fun copyReport() {
        val text = ReportInfo.build(this)
        getSystemService(android.content.ClipboardManager::class.java)
            .setPrimaryClip(android.content.ClipData.newPlainText(getString(R.string.set_report_copy), text))
        Toast.makeText(this, R.string.set_report_copied, Toast.LENGTH_SHORT).show()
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
        if (resultCode != RESULT_OK) return
        if (requestCode == REQ_EXPORT) { exportTo(uri); return }
        if (requestCode == REQ_RESTORE) { restoreFrom(uri); return }
    }

    /** Writes all devices and profiles to the chosen file. */
    private fun exportTo(uri: android.net.Uri) {
        thread(name = "backup-export") {
            val msg = try {
                val devices = io.github.mpastilles.justeson.devices.DeviceHub.registry(this).all()
                val text = io.github.mpastilles.justeson.devices.ProfileBackup.export(devices)
                contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                getString(R.string.set_backup_exported, devices.size, devices.sumOf { it.profiles.size })
            } catch (e: Throwable) {
                getString(R.string.set_backup_error, UiMessages.error(this, e))
            }
            main.post { if (!destroyed) Toast.makeText(this, msg, Toast.LENGTH_LONG).show() }
        }
    }

    /** Reads a backup, asks for confirmation, then merges without overwriting anything. */
    private fun restoreFrom(uri: android.net.Uri) {
        thread(name = "backup-read") {
            val backup = try {
                ImportFiles.readLimited(this, uri, ImportLogic.MAX_BACKUP_BYTES)?.let { io.github.mpastilles.justeson.devices.ProfileBackup.read(decodeImportedText(it)) }
            } catch (e: Throwable) { null }
            main.post {
                if (destroyed) return@post
                if (backup == null) { Toast.makeText(this, R.string.set_backup_invalid, Toast.LENGTH_LONG).show(); return@post }
                io.github.mpastilles.justeson.devices.DeviceActions.confirmRestore(this, backup)
            }
        }
    }

    /** Backup file: dated name, text. */
    private object BackupFiles {
        fun createIntent(): Intent = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TITLE, "juste-son-profils-" +
                java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date()) + ".txt")
    }

    private companion object {
        const val REQ_EXPORT = 23
        const val REQ_RESTORE = 24
    }
}
