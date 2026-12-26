// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import android.app.Activity
import android.content.Intent
import android.view.View
import android.widget.Toast
import io.github.mpastilles.justeson.R
import io.github.mpastilles.justeson.measure.MeasureJournal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** "Save the measurement log" button (D75): the user chooses where the file goes, nothing is sent. */
object JournalButton {
    private const val REQ_SAVE = 75

    fun create(activity: Activity): View = activity.button(R.string.journal_save) { ask(activity) }.also { it.asTextButton() }

    /** Asks where to save the log; the activity passes the answer to [onActivityResult]. */
    fun ask(activity: Activity) {
        val name = "juste-son-journal-" + SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.ROOT).format(Date()) + ".txt"
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("text/plain").putExtra(Intent.EXTRA_TITLE, name)
        @Suppress("DEPRECATION")
        runCatching { activity.startActivityForResult(intent, REQ_SAVE) }
            .onFailure { Toast.makeText(activity, R.string.journal_error, Toast.LENGTH_LONG).show() }
    }

    /** To call from `onActivityResult`. */
    fun onActivityResult(activity: Activity, requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (requestCode != REQ_SAVE || resultCode != Activity.RESULT_OK) return
        val app = activity.applicationContext
        thread(name = "journal-save") {
            val ok = runCatching {
                val text = MeasureJournal.text(app)
                app.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            }.isSuccess
            activity.runOnUiThread {
                Toast.makeText(app, if (ok) R.string.journal_saved else R.string.journal_error, Toast.LENGTH_LONG).show()
            }
        }
    }
}
