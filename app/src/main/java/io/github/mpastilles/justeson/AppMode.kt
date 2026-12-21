// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.content.Context
import android.view.View

/**
 * Display mode of the app (D55), chosen on the home screen. Normal (default) shows what is needed to measure and
 * correct, with short texts; Expert shows every function and the full technical explanations. The mode only
 * changes what is displayed: measurement, calculation and profiles are the same in both.
 */
object AppMode {
    private const val PREFS = "app_mode"
    private const val KEY_EXPERT = "expert"

    fun expert(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_EXPERT, false)

    fun setExpert(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_EXPERT, on).apply()
    }

    /** [normal] in Normal mode, [expert] in Expert mode (string resources). */
    fun text(context: Context, normal: Int, expert: Int): Int = if (expert(context)) expert else normal
}

/** Shows this view only in Expert mode (D55). */
fun <V : View> V.expertOnly(): V = also { if (!AppMode.expert(context)) visibility = View.GONE }
