// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.content.Context

/** Expert options of the Settings screen (D52). Off by default. */
object ExpertSettings {
    private const val PREFS = "expert"
    private const val KEY_WEIGHTS = "edit_point_weights"

    /** The weight of each point can be changed during the measurement (otherwise fixed: 2 main seat, 1 others). */
    fun weightsEditable(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_WEIGHTS, false)

    fun setWeightsEditable(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_WEIGHTS, on).apply()
    }
}
