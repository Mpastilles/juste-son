// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Path
import io.github.mpastilles.justeson.R

/**
 * Car behind the measurement points, drawn as a neon sign in the colours of the level meter: seen from above, front at the
 * top, driver on the left. Origin: on the axis of the car, at the height of the heads.
 */
internal class CarScene(context: Context) : ScenePainter(context) {
    private val grid = context.col(R.color.js_scene_grid)

    override fun scene(c: Canvas, half: Float, top: Float, bottom: Float) {
        stroke(1f, grid)
        var x = GRID / 2
        while (x < half) {
            c.drawLine(x, top, x, bottom, p)
            c.drawLine(-x, top, -x, bottom, p)
            x += GRID
        }
        var y = top + GRID / 2
        while (y < bottom) { c.drawLine(-half, y, half, y, p); y += GRID }

        val colours = meter(-114f, 114f)
        body()
        neon(c, colours, 2.2f)
        window(-92f, 86f, -58f, 98f, -20f, -16f)
        neon(c, colours)
        window(128f, 90f, 156f, 74f, 10f, 10f)
        neon(c, colours)
        for (seat in floatArrayOf(-SEAT_X, SEAT_X)) {
            rounded(seat - 32f, -32f, seat + 32f, 36f)
            neon(c, colours)
            circle(seat, 0f, 17f)
            neon(c, colours)
        }
        rounded(-88f, 64f, 88f, 112f)
        neon(c, colours)
        // Steering wheel
        circle(-SEAT_X, -44f, 15f)
        neon(c, colours)
        // Headlights
        for (side in floatArrayOf(-1f, 1f)) {
            path.reset()
            path.moveTo(side * 90f, -140f)
            path.lineTo(side * 62f, -154f)
            neon(c, colours, 3.4f)
        }
        // Curve of the logo on the boot
        logoCurve(-40f, 177f, 0.5f, 40f)
        neon(c, meter(-40f, 40f), 2.2f)
    }

    private fun body() {
        path.reset()
        path.moveTo(0f, -164f)
        path.cubicTo(64f, -164f, 104f, -154f, 110f, -112f)
        path.cubicTo(113f, -82f, 108f, -60f, 112f, -20f)
        path.cubicTo(116f, 20f, 116f, 70f, 114f, 120f)
        path.cubicTo(112f, 178f, 84f, 196f, 0f, 196f)
        path.cubicTo(-84f, 196f, -112f, 178f, -114f, 120f)
        path.cubicTo(-116f, 70f, -116f, 20f, -112f, -20f)
        path.cubicTo(-108f, -60f, -113f, -82f, -110f, -112f)
        path.cubicTo(-104f, -154f, -64f, -164f, 0f, -164f)
        path.close()
    }

    /** Window between two curved edges, given by their height, half-width and bulge. */
    private fun window(top: Float, topHalf: Float, bottom: Float, bottomHalf: Float, topBow: Float, bottomBow: Float) {
        path.reset()
        path.moveTo(-topHalf, top)
        path.quadTo(0f, top + topBow, topHalf, top)
        path.lineTo(bottomHalf, bottom)
        path.quadTo(0f, bottom + bottomBow, -bottomHalf, bottom)
        path.close()
    }

    private fun rounded(left: Float, top: Float, right: Float, bottom: Float) {
        path.reset()
        path.addRoundRect(left, top, right, bottom, 11f, 11f, Path.Direction.CW)
    }

    private fun circle(x: Float, y: Float, radius: Float) {
        path.reset()
        path.addCircle(x, y, radius, Path.Direction.CW)
    }

    companion object {
        /** Top and bottom of the drawing, for a width of 1. */
        const val TOP = -0.52f
        const val BOTTOM = 0.63f
        /** Abscissa of a point at 1, for a width of 1: the centre points (0.38) fall on the heads. */
        const val POINT_SCALE = 0.46f
        /** Baseline of "▲ Front", on the bonnet. */
        const val LABEL_Y = -0.375f
        private const val SEAT_X = 0.38f * POINT_SCALE * WIDTH
        private const val GRID = 24f
    }
}
