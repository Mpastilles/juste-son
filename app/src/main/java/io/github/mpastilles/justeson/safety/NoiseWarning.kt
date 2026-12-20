// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.safety

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import io.github.mpastilles.justeson.R
import io.github.mpastilles.justeson.ui.dp
import java.time.LocalTime

/** Mandatory warning before any test sound (US-03). */
object NoiseWarning {
    private const val PREFS = "safety"
    private const val KEY_HIDE = "hide_noise_warning"

    fun isHidden(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_HIDE, false)

    /**
     * Shows the warning if needed then calls [onAccepted] when the user confirms.
     * The night reminder (10 pm – 7 am) is shown even if the warning is hidden.
     */
    fun confirm(activity: Activity, now: LocalTime = LocalTime.now(), onAccepted: () -> Unit) {
        val showMain = !isHidden(activity)
        val showNight = isQuietHours(now)
        if (!showMain && !showNight) {
            onAccepted()
            return
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(activity.dp(24), activity.dp(8), activity.dp(24), 0)
        }
        fun text(res: Int) = box.addView(TextView(activity).apply {
            setText(res)
            textSize = 16f
            setPadding(0, activity.dp(6), 0, activity.dp(6))
        })
        if (showNight) text(R.string.warn_night)
        if (showMain) text(R.string.warn_body)
        val check = CheckBox(activity).apply { setText(R.string.warn_dont_show) }
        if (showMain) box.addView(check)
        AlertDialog.Builder(activity)
            .setTitle(R.string.warn_title)
            .setView(box)
            .setCancelable(false)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.warn_ok) { _, _ ->
                if (showMain && check.isChecked) {
                    activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_HIDE, true).apply()
                }
                onAccepted()
            }
            .show()
    }
}
