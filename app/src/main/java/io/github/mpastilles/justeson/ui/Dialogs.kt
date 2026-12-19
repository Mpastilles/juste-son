// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.widget.EditText
import io.github.mpastilles.justeson.R
import io.github.mpastilles.justeson.devices.DeviceCategory

/** Boîte de saisie d'un texte court (nom d'appareil, de profil). Texte vide refusé. */
fun Activity.promptText(titleRes: Int, initial: String, onOk: (String) -> Unit) {
    val input = EditText(this).apply {
        setText(initial)
        setSelection(initial.length)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        setSingleLine()
    }
    AlertDialog.Builder(this)
        .setTitle(titleRes)
        .setView(android.widget.FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(input) })
        .setPositiveButton(android.R.string.ok) { _, _ ->
            val t = input.text.toString().trim()
            if (t.isNotEmpty()) onOk(t.take(60))
        }
        .setNegativeButton(R.string.cancel, null)
        .show()
}

fun DeviceCategory.labelRes(): Int = when (this) {
    DeviceCategory.SPEAKER -> R.string.cat_speaker
    DeviceCategory.CAR -> R.string.cat_car
    DeviceCategory.EARBUDS -> R.string.cat_earbuds
    DeviceCategory.HEADPHONES -> R.string.cat_headphones
    DeviceCategory.OTHER -> R.string.cat_other
}
