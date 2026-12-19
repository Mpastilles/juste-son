// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

/** Colonne verticale dans un ScrollView, avec marges. */
fun Context.screen(): Pair<ScrollView, LinearLayout> {
    val col = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(24), dp(20), dp(24))
    }
    val sv = ScrollView(this).apply {
        isFillViewport = true
        addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    return sv to col
}

fun Context.label(textRes: Int = 0, size: Float = 16f, bold: Boolean = false): TextView = TextView(this).apply {
    if (textRes != 0) setText(textRes)
    textSize = size
    if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    setPadding(0, dp(6), 0, dp(6))
}

fun Context.button(textRes: Int, onClick: () -> Unit): Button = Button(this).apply {
    setText(textRes)
    setOnClickListener { onClick() }
}

fun LinearLayout.add(v: View, topDp: Int = 0): View {
    addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        topMargin = context.dp(topDp)
    })
    return v
}

/** Gros bouton rouge « ARRÊT », bien visible. */
fun Button.asStop() {
    setBackgroundColor(android.graphics.Color.rgb(0xC6, 0x28, 0x28))
    setTextColor(android.graphics.Color.WHITE)
    textSize = 22f
    setPadding(0, context.dp(24), 0, context.dp(24))
}

/** Bouton d'action principal (couleur d'accent). */
fun Button.asPrimary() {
    setBackgroundColor(android.graphics.Color.rgb(0x15, 0x65, 0xC0))
    setTextColor(android.graphics.Color.WHITE)
    textSize = 18f
    setPadding(0, context.dp(16), 0, context.dp(16))
}
