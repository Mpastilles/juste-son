// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Shader

/**
 * Room behind the measurement points, in the style of the logo: two coloured speakers joined by the curve, a
 * listener with headphones on seen from above, sound waves around. The middle wave passes through the points 50 cm away.
 */
internal class RoomScene(context: Context) : ScenePainter(context) {
    private val dots = DashPathEffect(floatArrayOf(2f, 7f), 0f)

    override fun scene(c: Canvas, half: Float, top: Float, bottom: Float) {
        val across = meter(-124f, 124f)
        val middle = HALF_METRE * WIDTH
        for (radius in floatArrayOf(60f, middle, 122f)) {
            stroke(if (radius == middle) 2.5f else 1.6f, 0xFF000000.toInt(), across)
            p.alpha = if (radius == middle) 230 else 115
            p.pathEffect = dots
            c.drawCircle(0f, 0f, radius, p)
        }
        speaker(c, -130f, low, mid)
        speaker(c, 88f, mid, high)
        logoCurve(-80f, -133f, 1f, 80f)
        neon(c, meter(-80f, 80f), 4.5f)
        listener(c)
    }

    /** Speaker of the logo, left edge at [x]: cabinet in the colours [from] and [to], white cone. */
    private fun speaker(c: Canvas, x: Float, from: Int, to: Int) {
        val y = -163f
        val colours = LinearGradient(x, y, x + 42f, y + 60f, from, to, Shader.TileMode.CLAMP)
        path.reset()
        path.addRoundRect(x, y, x + 42f, y + 60f, 6f, 6f, android.graphics.Path.Direction.CW)
        neon(c, colours, 2f)
        fill(0xFF000000.toInt(), colours)
        c.drawPath(path, p)
        val cx = x + 21f
        circle(c, cx, y + 12f, 6.5f, box)
        circle(c, cx, y + 12f, 3.6f, cone)
        circle(c, cx, y + 38f, 16.5f, box)
        circle(c, cx, y + 38f, 13f, cone)
        circle(c, cx, y + 38f, 4.6f, edge)
    }

    private fun circle(c: Canvas, x: Float, y: Float, radius: Float, color: Int) {
        fill(color)
        c.drawCircle(x, y, radius, p)
    }

    /** Shoulders, head, headphones (band and ear cups in the colours of the speakers). */
    private fun listener(c: Canvas) {
        path.reset()
        path.moveTo(-40f, 6f)
        path.cubicTo(-40f, -8f, -22f, -13f, 0f, -13f)
        path.cubicTo(22f, -13f, 40f, -8f, 40f, 6f)
        path.cubicTo(40f, 20f, 24f, 24f, 0f, 24f)
        path.cubicTo(-24f, 24f, -40f, 20f, -40f, 6f)
        path.close()
        fill(box)
        c.drawPath(path, p)
        stroke(1.6f, edge)
        c.drawPath(path, p)
        circle(c, 0f, 0f, 25f, box)
        stroke(1.6f, edge)
        c.drawCircle(0f, 0f, 25f, p)
        path.reset()
        path.addArc(-29f, -29f, 29f, 29f, 180f, 180f)
        neon(c, meter(-29f, 29f), 4.5f)
        fill(low)
        c.drawRoundRect(-37f, -12f, -26f, 12f, 5f, 5f, p)
        fill(high)
        c.drawRoundRect(26f, -12f, 37f, 12f, 5f, 5f, p)
    }

    companion object {
        /** Top and bottom of the drawing, for a width of 1. */
        const val TOP = -0.52f
        const val BOTTOM = 0.36f
        /** Distance of the points placed 50 cm from the centre, for a width of 1. */
        const val HALF_METRE = 0.273f
    }
}
