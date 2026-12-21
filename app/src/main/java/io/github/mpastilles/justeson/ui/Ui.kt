// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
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
import io.github.mpastilles.justeson.AppMode

/*
 * "Sober studio" design system (D31): common components, built in code (native views, no library).
 * All colours come from the `js_*` resources (values / values-night): never a hard-coded colour in the screens.
 * 8 dp grid (4 dp half-step tolerated); type scale: display 28, title 24, section 18, body 16, secondary 14, caption 13.
 */

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

/** Palette colour (light or dark depending on the current theme). */
fun Context.col(res: Int): Int = getColor(if (AppMode.expert(this)) expertColor(res) else res)

/** Expert mode (D57): the accent family turns violet; data colours (curves, warnings) never change. */
private fun expertColor(res: Int): Int = when (res) {
    R.color.js_accent -> R.color.js_accent_expert
    R.color.js_on_accent -> R.color.js_on_accent_expert
    R.color.js_accent_soft -> R.color.js_accent_soft_expert
    R.color.js_accent_fill -> R.color.js_accent_fill_expert
    R.color.js_on_accent_fill -> R.color.js_on_accent_fill_expert
    R.color.js_undo_action -> R.color.js_undo_action_expert
    else -> res
}

/**
 * Light/dark bits of [c]. The screens that play a sound handle `uiMode` themselves (manifest), so that a light/dark
 * switch does not cut the sound: they compare these bits with those of their creation and call `recreate()` only
 * when no sound is playing (until then they keep their colours).
 */
fun nightBits(c: Configuration): Int = c.uiMode and Configuration.UI_MODE_NIGHT_MASK

/** Spacing of the 8 dp grid: brings any value to the closest step (0, 4, 8, 16, 24, 32). */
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
 * Vertical column in a ScrollView: 16 dp margins, and handling of the system bars, the notch and the keyboard
 * (edge to edge enforced from Android 15), in portrait as in landscape.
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

/** Visible height of the screen (to cap drawings in landscape). */
fun Context.screenHeightPx(): Int = resources.displayMetrics.heightPixels

// ---------------------------------------------------------------- Text

/**
 * Text of the design system. [size] and [bold] choose the typographic role (old sizes are brought back to the scale):
 * ≥32 display, ≥24 screen title, bold ≥18 section title, bold 16–17 bold body, ≥15 body, 14 secondary, ≤13 caption.
 * Digits are tabular (values in dB and Hz aligned).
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

/** Secondary text (caption, help) in the muted colour. */
fun Context.caption(textRes: Int = 0): TextView = label(textRes, 13f)

/** Highlighted "value" text (tabular digits). */
fun TextView.asValue(sp: Float = 20f) {
    textSize = sp
    typeface = MEDIUM_BOLD
    fontFeatureSettings = "tnum"
}

// ---------------------------------------------------------------- Buttons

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

/** Primary button: solid fluorescent accent fill. Only one per screen. */
fun Button.asPrimary() {
    styled(context.col(R.color.js_accent_fill), context.col(R.color.js_on_accent_fill), disabledFill = context.col(R.color.js_surface2))
    setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
        intArrayOf(context.col(R.color.js_text2), context.col(R.color.js_on_accent_fill))))
    textSize = 16f
    minHeight = context.dp(56)
    minimumHeight = context.dp(56)
}

/** Secondary button: outline. */
fun Button.asSecondary() = styled(0, context.col(R.color.js_accent), context.col(R.color.js_outline))

/** Primary button in a given colour pair, whatever the mode (the Normal / Expert selector shows both colours). */
fun Button.asPrimary(fill: Int, onFill: Int) {
    styled(fill, onFill, disabledFill = context.col(R.color.js_surface2))
    textSize = 16f
    minHeight = context.dp(56)
    minimumHeight = context.dp(56)
}

/** Secondary button in a given colour, whatever the mode. */
fun Button.asSecondary(color: Int) = styled(0, color, context.col(R.color.js_outline))

/** Text button: no frame. */
fun Button.asTextButton() = styled(0, context.col(R.color.js_accent))

/** Big red "STOP" button, clearly visible. */
fun Button.asStop() {
    styled(context.col(R.color.js_stop), context.col(R.color.js_on_stop), disabledFill = context.col(R.color.js_surface2))
    setTextColor(context.col(R.color.js_on_stop))
    textSize = 20f
    minHeight = context.dp(72)
    minimumHeight = context.dp(72)
}

/** Button of the design system: secondary by default; see [asPrimary], [asTextButton], [asStop]. */
fun Context.button(textRes: Int, onClick: () -> Unit): Button = Button(this).apply {
    setText(textRes)
    asSecondary()
    setOnClickListener { onClick() }
}

/**
 * Puts a small icon before the text (D55; Material Symbols, Apache 2.0, see res/raw/apache_license.txt). The icon
 * takes the current text color, so it fades with the text when the button is disabled. Call it after the
 * style ([asPrimary]…) and after any change of the text; screen readers read the text alone.
 */
fun <T : TextView> T.withIcon(iconRes: Int): T {
    val plain = text.toString()
    val d = context.getDrawable(iconRes)!!.mutate()
    val size = (textSize * 1.3f).toInt()
    d.setBounds(0, 0, size, size)
    val owner = this
    val align = if (Build.VERSION.SDK_INT >= 29) android.text.style.DynamicDrawableSpan.ALIGN_CENTER
        else android.text.style.DynamicDrawableSpan.ALIGN_BOTTOM
    val span = object : android.text.style.ImageSpan(d, align) {
        override fun draw(canvas: android.graphics.Canvas, text: CharSequence?, start: Int, end: Int, x: Float,
                          top: Int, y: Int, bottom: Int, paint: android.graphics.Paint) {
            d.setTint(owner.currentTextColor)
            super.draw(canvas, text, start, end, x, top, y, bottom, paint)
        }
    }
    text = android.text.SpannableString("\uFFFC\u2002" + plain).apply {
        setSpan(span, 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    contentDescription = plain
    return this
}

// ---------------------------------------------------------------- Layout

/** Adds [v] at full width, with a top margin brought to the 8 dp grid. */
fun LinearLayout.add(v: View, topDp: Int = 0): View {
    addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        topMargin = context.dp(gridDp(topDp))
    })
    return v
}

/** Card: rounded surface (12 dp) with a border, inner padding of 16 dp. */
fun Context.card(clickable: Boolean = false): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(dp(16), dp(12), dp(16), dp(12))
    val bg = shape(col(R.color.js_surface), col(R.color.js_divider), 12)
    background = if (clickable) rippled(bg) else bg
    isClickable = clickable
}

/** Clickable list row (card with press effect). */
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

/** Status chip: short text in a rounded pill (the meaning is never carried by colour alone: there is always a text). */
fun Context.chip(text: CharSequence, kind: ChipKind = ChipKind.NEUTRAL): TextView = TextView(this).apply {
    this.text = text
    textSize = 12f
    typeface = MEDIUM
    val (fg, bg) = chipColors(kind)
    setTextColor(col(fg))
    background = shape(col(bg), radiusDp = 12)
    setPadding(dp(8), dp(2), dp(8), dp(2))
}

/** Text colour of a status (success, warning, error, accent, neutral). */
fun Context.statusColor(kind: ChipKind): Int = col(chipColors(kind).first)

/** Message box (warning, error…): soft background, text in the status colour. */
/** Changes the status of a box created by [notice]. */
fun TextView.setNoticeKind(kind: ChipKind) {
    val (fg, bg) = chipColors(kind)
    setTextColor(context.col(if (kind == ChipKind.NEUTRAL) R.color.js_text else fg))
    background = context.shape(context.col(bg))
}

fun Context.notice(kind: ChipKind): TextView = label(size = 14f).apply {
    setNoticeKind(kind)
    setPadding(dp(12), dp(8), dp(12), dp(8))
    // Empty = hidden (no empty frame).
    visibility = View.GONE
    addTextChangedListener(object : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
        override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
        override fun afterTextChanged(s: android.text.Editable?) { visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE }
    })
}

// ---------------------------------------------------------------- Haptics (D58)

/** Light vibrations of current apps, those of the system (no permission; off if the person turned them off). */
enum class Haptic { TICK, CONFIRM, REJECT, PRESS, RELEASE, TOGGLE_ON, TOGGLE_OFF }

fun View.haptic(h: Haptic) {
    val sdk = Build.VERSION.SDK_INT
    val c = when (h) {
        Haptic.TICK -> android.view.HapticFeedbackConstants.CLOCK_TICK
        Haptic.CONFIRM -> if (sdk >= 30) android.view.HapticFeedbackConstants.CONFIRM else android.view.HapticFeedbackConstants.VIRTUAL_KEY
        Haptic.REJECT -> if (sdk >= 30) android.view.HapticFeedbackConstants.REJECT else android.view.HapticFeedbackConstants.LONG_PRESS
        Haptic.PRESS -> android.view.HapticFeedbackConstants.KEYBOARD_PRESS
        Haptic.RELEASE -> android.view.HapticFeedbackConstants.KEYBOARD_RELEASE
        Haptic.TOGGLE_ON -> if (sdk >= 34) android.view.HapticFeedbackConstants.TOGGLE_ON else android.view.HapticFeedbackConstants.CLOCK_TICK
        Haptic.TOGGLE_OFF -> if (sdk >= 34) android.view.HapticFeedbackConstants.TOGGLE_OFF else android.view.HapticFeedbackConstants.CLOCK_TICK
    }
    performHapticFeedback(c)
}

/** Colour between [a] (t = 0) and [b] (t = 1), channel by channel, alpha included (D57: colours that glide). */
fun mixColor(a: Int, b: Int, t: Float): Int {
    fun ch(s: Int) = ((((a ushr s) and 0xFF) * (1 - t) + ((b ushr s) and 0xFF) * t) + 0.5f).toInt() shl s
    return ch(24) or ch(16) or ch(8) or ch(0)
}
