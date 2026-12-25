// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import android.app.Activity
import android.app.AlertDialog
import io.github.mpastilles.justeson.R
import io.github.mpastilles.justeson.devices.DeviceCategory
import io.github.mpastilles.justeson.safety.OutputGuard

/** Choice of a device's type, shared by the home screen (new device) and the device screen (D73). */
object DeviceTypePrompts {
    /** List of the types, then [confirm] on the chosen one. */
    fun choose(activity: Activity, name: String, btClass: Int?, onChosen: (DeviceCategory) -> Unit) {
        val types = DeviceCategory.values()
        AlertDialog.Builder(activity)
            .setTitle(name)
            .setItems(types.map { activity.getString(it.labelRes()) }.toTypedArray()) { _, i ->
                confirm(activity, name, btClass, types[i], onCancel = {}) { onChosen(types[i]) }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /**
     * Calls [onConfirmed] at once, except when a device that declares itself as headphones is set as a speaker or a
     * car: this allows loud test sounds on it, so the person first confirms that it is not worn on the ears.
     */
    fun confirm(
        activity: Activity, name: String, btClass: Int?, category: DeviceCategory,
        onCancel: () -> Unit, onConfirmed: () -> Unit,
    ) {
        if (!OutputGuard.overridesHeadsetClass(btClass, category)) { onConfirmed(); return }
        AlertDialog.Builder(activity)
            .setTitle(R.string.type_override_title)
            .setMessage(activity.getString(R.string.type_override_body, name))
            .setPositiveButton(R.string.type_override_ok) { _, _ -> onConfirmed() }
            .setNegativeButton(R.string.cancel) { _, _ -> onCancel() }
            .setOnCancelListener { onCancel() }
            .show()
    }
}
