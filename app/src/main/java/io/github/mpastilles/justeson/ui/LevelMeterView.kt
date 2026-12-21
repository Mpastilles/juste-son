// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.animation.PathInterpolator
import io.github.mpastilles.justeson.R
import kotlin.math.abs

/**
 * Level meter of the display mode (D57): segments coloured like a volume meter, fluorescent, from mint through
 * the Normal fill and blue to the Expert violet. Normal lights half of it, Expert all of it.
 *
 * Smoothness: each segment fills continuously, and a mode change runs the whole motion on the screen already shown
 * ([animateTo]) before the screen is rebuilt, so that no rebuild interrupts it; the rebuilt screen starts at its level.
 * Decorative: the selector buttons carry the meaning (no content description).
 */
class LevelMeterView(context: Context, private val level: Float) : View(context) {
    private val segments = 12
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private var shown = lastShown
    private var animator: ValueAnimator? = null
    // Raw palette colours, whatever the mode: the meter shows both.
    private val stops = intArrayOf(
        context.getColor(R.color.js_meter_low),
        context.getColor(R.color.js_accent_fill),
        context.getColor(R.color.js_meter_blue),
        context.getColor(R.color.js_accent_fill_expert),
    )
    private val off = context.getColor(R.color.js_surface2)

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // First display: rises from the level last shown (zero at app start), once the screen is drawn.
        if (abs(shown - level) > 0.001f) run(level, delayMs = 150, onEnd = null)
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    /** Glides to [target], reporting the progress 0..1 to [onProgress] (other colours glide with it), then calls [onEnd]. */
    fun animateTo(target: Float, onProgress: (Float) -> Unit, onEnd: () -> Unit) = run(target, delayMs = 0, onEnd = onEnd, onProgress = onProgress)

    private fun run(target: Float, delayMs: Long, onEnd: (() -> Unit)?, onProgress: ((Float) -> Unit)? = null) {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(shown, target).apply {
            // Duration proportional to the distance: same speed going up or down.
            duration = (1400 * abs(target - shown)).toLong().coerceAtLeast(200)
            startDelay = delayMs
            interpolator = PathInterpolator(0.25f, 0.1f, 0.25f, 1f)
            // D58: on a mode change (the person's gesture), a light tick per segment, like the notches of a knob.
            var lit = (shown * segments).toInt()
            addUpdateListener {
                shown = it.animatedValue as Float
                lastShown = shown
                val now = (shown * segments).toInt()
                if (onEnd != null && now != lit) haptic(Haptic.TICK)
                onProgress?.invoke(it.animatedFraction)
                lit = now
                invalidate()
            }
            if (onEnd != null) addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) { cancelled = true }
                // Not after a cancel (screen closing): the rebuild would run twice.
                override fun onAnimationEnd(animation: Animator) { if (!cancelled) onEnd() }
            })
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), context.dp(10))

    override fun onDraw(c: Canvas) {
        val gap = context.dp(3).toFloat()
        val w = (width - gap * (segments - 1)) / segments
        val h = height.toFloat()
        val radius = h / 2f
        for (i in 0 until segments) {
            val x = i * (w + gap)
            r.set(x, 0f, x + w, h)
            p.color = off
            c.drawRoundRect(r, radius, radius, p)
            // Part of this segment reached by the level: 0 (off) to 1 (lit), in between while it moves.
            val fill = (shown * segments - i).coerceIn(0f, 1f)
            if (fill <= 0f) continue
            p.color = gradient(i / (segments - 1f))
            c.save()
            c.clipRect(x, 0f, x + w * fill, h)
            c.drawRoundRect(r, radius, radius, p)
            c.restore()
        }
    }

    /** Mint → Normal fill (half) → blue → Expert violet (full). */
    private fun gradient(t: Float): Int = when {
        t < 0.5f -> mix(stops[0], stops[1], t / 0.5f)
        t < 0.75f -> mix(stops[1], stops[2], (t - 0.5f) / 0.25f)
        else -> mix(stops[2], stops[3], (t - 0.75f) / 0.25f)
    }

    private fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(s: Int) = ((((a shr s) and 0xFF) * (1 - t) + ((b shr s) and 0xFF) * t) + 0.5f).toInt() shl s
        return (0xFF shl 24) or ch(16) or ch(8) or ch(0)
    }

    private companion object {
        /** Level shown last, so that a rebuilt screen starts where the meter stopped instead of from zero. */
        var lastShown = 0f
    }
}
