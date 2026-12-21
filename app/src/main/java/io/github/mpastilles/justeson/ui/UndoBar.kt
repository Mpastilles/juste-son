// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowInsets
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import io.github.mpastilles.justeson.R

/**
 * Bar at the bottom of the screen, "Profile deleted · Undo" (D58), as in current apps: replaces the confirmation
 * dialog of a deletion. Inverse colours (dark on a light theme, light on a dark one); stays longer if the person
 * uses accessibility services (Android's recommended timeout); hides when undone or when time is up.
 */
object UndoBar {
    private const val SHOW_MS = 6_000

    fun show(activity: Activity, message: String, onUndo: () -> Unit) {
        val content = activity.findViewById<FrameLayout>(android.R.id.content) ?: return
        content.findViewWithTag<View>(TAG)?.let { content.removeView(it) }
        val c = activity
        val bar = LinearLayout(c).apply {
            tag = TAG
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply { setColor(c.col(R.color.js_text)); cornerRadius = c.dp(12).toFloat() }
            elevation = c.dp(6).toFloat()
            setPadding(c.dp(16), c.dp(4), c.dp(4), c.dp(4))
        }
        bar.addView(TextView(c).apply {
            text = message
            textSize = 15f
            setTextColor(c.col(R.color.js_bg))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        var done = false
        fun hide() {
            if (done) return
            done = true
            bar.animate().alpha(0f).translationY(c.dp(16).toFloat()).setDuration(200).withEndAction { content.removeView(bar) }
        }
        bar.addView(Button(c).apply {
            setText(R.string.undo)
            asTextButton()
            // Readable on the inverse background (values / values-night), in the colour of the mode.
            setTextColor(c.col(R.color.js_undo_action))
            setOnClickListener {
                if (done) return@setOnClickListener
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                onUndo()
                hide()
            }
        })
        val nav = if (Build.VERSION.SDK_INT >= 30)
            content.rootWindowInsets?.getInsets(WindowInsets.Type.systemBars())?.bottom ?: 0
        else 0
        content.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            setMargins(c.dp(16), 0, c.dp(16), nav + c.dp(16))
        })
        bar.alpha = 0f
        bar.translationY = c.dp(16).toFloat()
        bar.animate().alpha(1f).translationY(0f).setDuration(200)
        bar.announceForAccessibility(message)
        val am = c.getSystemService(AccessibilityManager::class.java)
        val ms = if (Build.VERSION.SDK_INT >= 29 && am != null)
            am.getRecommendedTimeoutMillis(SHOW_MS, AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS)
        else SHOW_MS
        bar.postDelayed({ hide() }, ms.toLong())
    }


    private const val TAG = "undo_bar"
}
