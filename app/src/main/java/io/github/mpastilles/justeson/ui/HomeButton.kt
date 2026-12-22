// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import android.app.Activity
import android.app.ActivityManager
import android.content.Intent
import android.content.res.ColorStateList
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import io.github.mpastilles.justeson.MainActivity
import io.github.mpastilles.justeson.R

/**
 * Straight back to the home screen from the end of a measurement (D68): Back would go through the profile, the result,
 * the points and the setup. An icon beside the title, visible at once, and a button at the end of the page.
 */
object HomeButton {
    /** Closes every screen above the home screen, which becomes the only one of the task. */
    fun go(activity: Activity) {
        val home = Intent(activity, MainActivity::class.java)
        val base = activity.getSystemService(ActivityManager::class.java).appTasks
            .firstOrNull { it.taskInfo?.baseActivity == home.component }
        // Task started elsewhere (a notification opens a device directly): start again from the home screen.
        home.addFlags(
            if (base != null) Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            else Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK,
        )
        activity.startActivity(home)
    }

    /** [title] (a text, or a row that already has its "?") followed by the home icon. */
    fun beside(title: View, onClick: () -> Unit): View {
        val c = title.context
        val icon = ImageButton(c).apply {
            setImageResource(R.drawable.ic_home)
            imageTintList = ColorStateList.valueOf(c.col(R.color.js_accent))
            val v = TypedValue()
            c.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, v, true)
            setBackgroundResource(v.resourceId)
            contentDescription = c.getString(R.string.back_home)
            setOnClickListener { onClick() }
        }
        return LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(icon, LinearLayout.LayoutParams(c.dp(48), c.dp(48)))
        }
    }

    /** Text button for the end of a page. */
    fun atEnd(activity: Activity, onClick: () -> Unit): Button =
        activity.button(R.string.back_home) { onClick() }.also { it.asTextButton() }.withIcon(R.drawable.ic_home)
}
