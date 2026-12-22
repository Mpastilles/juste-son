// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import io.github.mpastilles.justeson.R

/**
 * Base of the scenes drawn behind the measurement points ([RoomScene], [CarScene]): colours of the level meter (mint,
 * blue, violet), luminous lines. Drawings [WIDTH] wide, origin at the listener's head.
 */
internal abstract class ScenePainter(context: Context) {
    protected val low = context.col(R.color.js_scene_low)
    protected val mid = context.col(R.color.js_scene_mid)
    protected val high = context.col(R.color.js_scene_high)
    protected val box = context.col(R.color.js_scene_box)
    protected val edge = context.col(R.color.js_scene_edge)
    protected val cone = context.col(R.color.js_scene_cone)
    private val background = context.col(R.color.js_surface)
    /** The halo of a line is lighter on a light background, where it would look like a stain. */
    private val glow = if (Color.luminance(background) > 0.5f) 0.66f else 1.2f

    protected val p = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val path = Path()

    /** Drawing of width [u] pixels with the head at ([cx], [cy]), on a background of half-width [half] (× [u]). */
    fun draw(c: Canvas, cx: Float, cy: Float, u: Float, half: Float, top: Float, bottom: Float) {
        c.save()
        c.translate(cx, cy)
        c.scale(u / WIDTH, u / WIDTH)
        path.reset()
        path.addRoundRect(-half * WIDTH, top * WIDTH, half * WIDTH, bottom * WIDTH, 14f, 14f, Path.Direction.CW)
        fill(background)
        c.drawPath(path, p)
        c.clipPath(path)
        scene(c, half * WIDTH, top * WIDTH, bottom * WIDTH)
        c.restore()
    }

    protected abstract fun scene(c: Canvas, half: Float, top: Float, bottom: Float)

    /** Gradient of the level meter between two abscissas. */
    protected fun meter(from: Float, to: Float): Shader =
        LinearGradient(from, 0f, to, 0f, intArrayOf(low, mid, high), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)

    protected fun fill(color: Int, shader: Shader? = null) {
        p.style = Paint.Style.FILL
        p.pathEffect = null
        p.color = color
        p.shader = shader
    }

    protected fun stroke(width: Float, color: Int, shader: Shader? = null) {
        p.style = Paint.Style.STROKE
        p.strokeWidth = width
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        p.pathEffect = null
        p.color = color
        p.shader = shader
    }

    /** Luminous line along [path]: two wide faint strokes, then the bright one. */
    protected fun neon(c: Canvas, shader: Shader, width: Float = 1.9f) {
        for ((w, opacity) in HALO) {
            stroke(width + w, Color.BLACK, shader)
            p.alpha = (255 * opacity * glow).toInt()
            c.drawPath(path, p)
        }
        stroke(width, Color.BLACK, shader)
        c.drawPath(path, p)
    }

    /** Curve of the logo, that flattens out: starts at ([x], [y]), wave of size [s], flat until [end]. */
    protected fun logoCurve(x: Float, y: Float, s: Float, end: Float) {
        path.reset()
        path.moveTo(x, y)
        path.cubicTo(x + 6 * s, y - 24 * s, x + 14 * s, y - 24 * s, x + 20 * s, y)
        path.cubicTo(x + 26 * s, y + 24 * s, x + 34 * s, y + 20 * s, x + 40 * s, y)
        path.cubicTo(x + 46 * s, y - 20 * s, x + 52 * s, y - 8 * s, x + 60 * s, y)
        path.lineTo(end, y)
    }

    protected companion object {
        /** Width of the drawings, in their own unit. */
        const val WIDTH = 328f
        /** Extra width of the faint strokes, and their opacity. */
        private val HALO = listOf(9.5f to 0.10f, 4.2f to 0.20f)
    }
}
