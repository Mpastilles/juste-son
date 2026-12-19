// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.mpastilles.justeson.R

/*
 * Charte graphique « studio sobre » (D31) : composants communs, construits en code (vues natives, sans bibliothèque).
 * Toutes les couleurs viennent des ressources `js_*` (values / values-night) : jamais de couleur codée en dur dans les écrans.
 * Grille de 8 dp (demi-pas de 4 dp toléré) ; échelle typographique : display 28, titre 24, section 18, corps 16, secondaire 14, légende 13.
 */

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

/** Couleur de la charte (clair ou sombre selon le thème courant). */
fun Context.col(res: Int): Int = getColor(res)

/** Espacements de la grille de 8 dp : ramène une valeur quelconque au pas le plus proche (0, 4, 8, 16, 24, 32). */
fun gridDp(v: Int): Int = when {
    v <= 2 -> 0
    v <= 6 -> 4
    v <= 10 -> 8
    v <= 18 -> 16
    v <= 28 -> 24
    else -> 32
}

private val MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL)
private val MEDIUM_BOLD = Typeface.create("sans-serif-medium", Typeface.BOLD)

/**
 * Colonne verticale dans un ScrollView : marges de 16 dp, et prise en compte des barres système, de l'encoche et du clavier
 * (bord à bord imposé dès Android 15), en portrait comme en paysage.
 */
fun Context.screen(): Pair<ScrollView, LinearLayout> {
    val col = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(24))
    }
    val sv = ScrollView(this).apply {
        isFillViewport = true
        addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setOnApplyWindowInsetsListener { v, ins ->
            if (Build.VERSION.SDK_INT >= 30) {
                val i = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                v.setPadding(i.left, i.top, i.right, i.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(ins.systemWindowInsetLeft, ins.systemWindowInsetTop, ins.systemWindowInsetRight, ins.systemWindowInsetBottom)
            }
            ins
        }
    }
    return sv to col
}

/** Hauteur visible de l'écran (pour plafonner les dessins en paysage). */
fun Context.screenHeightPx(): Int = resources.displayMetrics.heightPixels

// ---------------------------------------------------------------- Texte

/**
 * Texte de la charte. [size] et [bold] choisissent le rôle typographique (les anciennes tailles sont ramenées à l'échelle) :
 * ≥32 display, ≥24 titre d'écran, gras ≥18 titre de section, gras 16–17 corps gras, ≥15 corps, 14 secondaire, ≤13 légende.
 * Les chiffres sont tabulaires (valeurs en dB et en Hz alignées).
 */
fun Context.label(textRes: Int = 0, size: Float = 16f, bold: Boolean = false): TextView = TextView(this).apply {
    if (textRes != 0) setText(textRes)
    fontFeatureSettings = "tnum"
    var color = R.color.js_text
    val sp: Float
    var pad = 4
    when {
        size >= 32f -> { sp = 28f; typeface = MEDIUM_BOLD; pad = 8 }
        size >= 24f -> { sp = 24f; typeface = MEDIUM_BOLD; pad = 8 }
        bold && size >= 18f -> { sp = 18f; typeface = MEDIUM_BOLD }
        bold -> { sp = 16f; typeface = MEDIUM_BOLD }
        size >= 15f -> sp = 16f
        size >= 14f -> { sp = 14f; color = R.color.js_text2 }
        else -> { sp = 13f; color = R.color.js_text2 }
    }
    textSize = sp
    setTextColor(col(color))
    setPadding(0, dp(pad), 0, dp(pad))
    setLineSpacing(0f, 1.1f)
}

/** Texte secondaire (légende, aide) dans la couleur atténuée. */
fun Context.caption(textRes: Int = 0): TextView = label(textRes, 13f)

/** Texte « valeur » mis en avant (chiffres tabulaires). */
fun TextView.asValue(sp: Float = 20f) {
    textSize = sp
    typeface = MEDIUM_BOLD
    fontFeatureSettings = "tnum"
}

// ---------------------------------------------------------------- Boutons

private fun Context.shape(fill: Int, stroke: Int = 0, radiusDp: Int = 12): GradientDrawable = GradientDrawable().apply {
    shape = GradientDrawable.RECTANGLE
    cornerRadius = dp(radiusDp).toFloat()
    setColor(fill)
    if (stroke != 0) setStroke(dp(1), stroke)
}

private fun Context.rippled(content: Drawable, radiusDp: Int = 12): Drawable {
    val mask = shape(0xFF000000.toInt(), radiusDp = radiusDp)
    return RippleDrawable(ColorStateList.valueOf((col(R.color.js_text) and 0x00FFFFFF) or 0x26000000), content, mask)
}

private fun withDisabledFade(color: Int): ColorStateList = ColorStateList(
    arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
    intArrayOf((color and 0x00FFFFFF) or 0x61000000, color),
)

private fun Button.base() {
    isAllCaps = false
    stateListAnimator = null
    elevation = 0f
    minHeight = context.dp(48)
    minimumHeight = context.dp(48)
    minWidth = 0
    minimumWidth = 0
    textSize = 15f
    typeface = MEDIUM
    gravity = Gravity.CENTER
    setPadding(context.dp(16), context.dp(8), context.dp(16), context.dp(8))
}

private fun Button.styled(fill: Int, text: Int, stroke: Int = 0, disabledFill: Int = 0) {
    base()
    val c = context
    val states = StateListDrawable().apply {
        addState(intArrayOf(-android.R.attr.state_enabled), c.shape(disabledFill, if (stroke != 0) c.col(R.color.js_divider) else 0))
        addState(intArrayOf(), c.shape(fill, stroke))
    }
    background = c.rippled(states)
    setTextColor(withDisabledFade(text))
}

/** Bouton principal : accent plein. Un seul par écran. */
fun Button.asPrimary() {
    styled(context.col(R.color.js_accent), context.col(R.color.js_on_accent), disabledFill = context.col(R.color.js_surface2))
    setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
        intArrayOf(context.col(R.color.js_text2), context.col(R.color.js_on_accent))))
    textSize = 16f
    minHeight = context.dp(56)
    minimumHeight = context.dp(56)
}

/** Bouton secondaire : contour. */
fun Button.asSecondary() = styled(0, context.col(R.color.js_accent), context.col(R.color.js_outline))

/** Bouton texte : sans cadre. */
fun Button.asTextButton() = styled(0, context.col(R.color.js_accent))

/** Gros bouton rouge « ARRÊT », bien visible. */
fun Button.asStop() {
    styled(context.col(R.color.js_stop), context.col(R.color.js_on_stop), disabledFill = context.col(R.color.js_surface2))
    setTextColor(context.col(R.color.js_on_stop))
    textSize = 20f
    minHeight = context.dp(72)
    minimumHeight = context.dp(72)
}

/** Bouton de la charte : secondaire par défaut ; voir [asPrimary], [asTextButton], [asStop]. */
fun Context.button(textRes: Int, onClick: () -> Unit): Button = Button(this).apply {
    setText(textRes)
    asSecondary()
    setOnClickListener { onClick() }
}

// ---------------------------------------------------------------- Mise en page

/** Ajoute [v] en pleine largeur, avec une marge haute ramenée à la grille de 8 dp. */
fun LinearLayout.add(v: View, topDp: Int = 0): View {
    addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        topMargin = context.dp(gridDp(topDp))
    })
    return v
}

/** Carte : surface arrondie (12 dp) avec liseré, marge intérieure de 16 dp. */
fun Context.card(clickable: Boolean = false): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(dp(16), dp(12), dp(16), dp(12))
    val bg = shape(col(R.color.js_surface), col(R.color.js_divider), 12)
    background = if (clickable) rippled(bg) else bg
    isClickable = clickable
}

/** Ligne de liste cliquable (carte avec effet d'appui). */
fun Context.listRow(onClick: () -> Unit): LinearLayout = card(clickable = true).apply {
    setOnClickListener { onClick() }
}

enum class ChipKind { NEUTRAL, ACCENT, OK, WARN, ERROR }

private fun chipColors(kind: ChipKind): Pair<Int, Int> = when (kind) {
    ChipKind.NEUTRAL -> R.color.js_text2 to R.color.js_surface2
    ChipKind.ACCENT -> R.color.js_accent to R.color.js_accent_soft
    ChipKind.OK -> R.color.js_ok to R.color.js_ok_soft
    ChipKind.WARN -> R.color.js_warn to R.color.js_warn_soft
    ChipKind.ERROR -> R.color.js_error to R.color.js_error_soft
}

/** Puce d'état : texte court dans une pastille arrondie (le sens n'est jamais porté par la couleur seule : il y a toujours un texte). */
fun Context.chip(text: CharSequence, kind: ChipKind = ChipKind.NEUTRAL): TextView = TextView(this).apply {
    this.text = text
    textSize = 12f
    typeface = MEDIUM
    val (fg, bg) = chipColors(kind)
    setTextColor(col(fg))
    background = shape(col(bg), radiusDp = 12)
    setPadding(dp(8), dp(2), dp(8), dp(2))
}

/** Couleur de texte d'un statut (succès, avertissement, erreur, accent, neutre). */
fun Context.statusColor(kind: ChipKind): Int = col(chipColors(kind).first)

/** Encadré de message (avertissement, erreur…) : fond doux, texte dans la couleur du statut. */
/** Change le statut d'un encadré créé par [notice]. */
fun TextView.setNoticeKind(kind: ChipKind) {
    val (fg, bg) = chipColors(kind)
    setTextColor(context.col(if (kind == ChipKind.NEUTRAL) R.color.js_text else fg))
    background = context.shape(context.col(bg))
}

fun Context.notice(kind: ChipKind): TextView = label(size = 14f).apply {
    setNoticeKind(kind)
    setPadding(dp(12), dp(8), dp(12), dp(8))
    // Vide = masqué (pas de cadre vide).
    visibility = View.GONE
    addTextChangedListener(object : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
        override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
        override fun afterTextChanged(s: android.text.Editable?) { visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE }
    })
}
