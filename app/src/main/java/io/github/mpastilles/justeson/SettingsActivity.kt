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
class SettingsActivity : LocalizedActivity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var micView: TextView
    private lateinit var langView: TextView
    private lateinit var removeBtn: android.widget.Button
    private var destroyed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val (sv, col) = screen()
        col.add(label(R.string.set_title, 26f, bold = true))

        // Langue (système, français, anglais)
        col.add(label(R.string.set_lang_title, 18f, bold = true), 16)
        val langCard = card()
        langCard.addView(label(R.string.set_lang_intro, 13f))
        langView = label(size = 16f)
        langCard.addView(langView, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        col.add(langCard, 8)
        col.add(button(R.string.set_lang_change) { chooseLanguage() }, 8)

        col.add(label(R.string.set_mic_title, 18f, bold = true), 24)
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

        // Sauvegarde des appareils et profils (sprint 7) : export dans un fichier, import par fusion.
        col.add(label(R.string.set_backup_title, 18f, bold = true), 24)
        val backupCard = card()
        backupCard.addView(label(R.string.set_backup_intro, 13f))
        col.add(backupCard, 8)
        col.add(button(R.string.set_backup_export) { startActivityForResult(BackupFiles.createIntent(), REQ_EXPORT) }, 8)
        col.add(button(R.string.set_backup_import) { startActivityForResult(ImportFiles.pickIntent(), REQ_RESTORE) }, 8)

        col.add(label(R.string.set_about_title, 18f, bold = true), 24)
        val aboutCard = card()
        aboutCard.addView(label(R.string.set_about_license, 14f))
        aboutCard.addView(label(R.string.set_about_autoeq, 14f))
        val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "?"
        aboutCard.addView(label(size = 13f).apply { text = getString(R.string.home_version, version) })
        col.add(aboutCard, 8)
        col.add(button(R.string.set_about_mit_show) { showMit() }, 8)
        col.add(button(R.string.set_report_copy) { copyReport() }, 8)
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

    private fun languageName(c: AppLanguage.Choice): String = when (c) {
        AppLanguage.Choice.SYSTEM -> getString(R.string.set_lang_system)
        AppLanguage.Choice.FRENCH -> "Français"   // noms affichés dans leur propre langue, non traduits
        AppLanguage.Choice.ENGLISH -> "English"
    }

    /** Choix à sélection unique ; l'application de la langue recrée les écrans (voir [AppLanguage]). */
    private fun chooseLanguage() {
        val choices = AppLanguage.Choice.entries
        val current = AppLanguage.current(this)
        AlertDialog.Builder(this)
            .setTitle(R.string.set_lang_title)
            .setSingleChoiceItems(choices.map { languageName(it) }.toTypedArray(), choices.indexOf(current)) { dialog, which ->
                dialog.dismiss()
                if (choices[which] == current) return@setSingleChoiceItems
                AppLanguage.set(this, choices[which])
                // API 33+ : le système recrée l'activité lui-même ; API 28–32 : on relance la pile.
                AppLanguage.restartStack(this)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun refresh() {
        langView.text = getString(R.string.set_lang_current, languageName(AppLanguage.current(this)))
        val name = ImportHub.micCalibration(this).fileName()
        micView.text = if (name == null) getString(R.string.set_mic_none) else getString(R.string.set_mic_current, name)
        removeBtn.isEnabled = name != null
    }

    /** Copie les infos techniques (sans donnée personnelle) pour un signalement. */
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
        if (requestCode != REQ_PICK) return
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
                            getString(R.string.imp_mic_saved) + UiMessages.importWarnings(this, r).let { if (it.isEmpty()) "" else "\n" + it.joinToString("\n") } to true
                        }
                        is ImportResult.Failure -> getString(R.string.imp_err_import, UiMessages.importFailure(this, r)) to false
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

    /** Écrit tous les appareils et profils dans le fichier choisi. */
    private fun exportTo(uri: android.net.Uri) {
        thread(name = "backup-export") {
            val msg = try {
                val devices = io.github.mpastilles.justeson.devices.DeviceHub.registry(this).all()
                val text = io.github.mpastilles.justeson.devices.ProfileBackup.export(devices)
                contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                getString(R.string.set_backup_exported, devices.size, devices.sumOf { it.profiles.size })
            } catch (e: Throwable) {
                getString(R.string.set_backup_error, e.message ?: e.javaClass.simpleName)
            }
            main.post { if (!destroyed) Toast.makeText(this, msg, Toast.LENGTH_LONG).show() }
        }
    }

    /** Lit une sauvegarde, demande confirmation, puis fusionne sans rien écraser. */
    private fun restoreFrom(uri: android.net.Uri) {
        thread(name = "backup-read") {
            val backup = try {
                ImportFiles.readLimited(this, uri)?.let { io.github.mpastilles.justeson.devices.ProfileBackup.read(decodeImportedText(it)) }
            } catch (e: Throwable) { null }
            main.post {
                if (destroyed) return@post
                if (backup == null) { Toast.makeText(this, R.string.set_backup_invalid, Toast.LENGTH_LONG).show(); return@post }
                AlertDialog.Builder(this)
                    .setTitle(R.string.set_backup_import)
                    .setMessage(getString(R.string.set_backup_confirm, backup.size, backup.sumOf { it.profiles.size }))
                    .setPositiveButton(R.string.set_backup_restore_ok) { _, _ ->
                        val reg = io.github.mpastilles.justeson.devices.DeviceHub.registry(this)
                        val m = synchronized(reg) {
                            val r = io.github.mpastilles.justeson.devices.ProfileBackup.merge(reg.all(), backup)
                            r.devices.forEach { reg.save(it) }
                            r
                        }
                        io.github.mpastilles.justeson.devices.DeviceActions.requestRefresh(this)
                        Toast.makeText(this, getString(R.string.set_backup_restored, m.addedDevices, m.addedProfiles), Toast.LENGTH_LONG).show()
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
        }
    }

    /** Fichier de sauvegarde : nom daté, texte. */
    private object BackupFiles {
        fun createIntent(): Intent = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TITLE, "juste-son-profils-" +
                java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date()) + ".txt")
    }

    private companion object {
        const val REQ_PICK = 22
        const val REQ_EXPORT = 23
        const val REQ_RESTORE = 24
    }
}
