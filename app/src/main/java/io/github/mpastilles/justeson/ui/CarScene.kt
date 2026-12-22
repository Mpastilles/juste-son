// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import io.github.mpastilles.justeson.R

/**
 * Small car seen from above, front at the top and roof removed, behind the measurement points: driver on the left,
 * passenger on the right. Drawn in code with the colours of the theme (js_car_…). Unit: the width of the drawing;
 * origin: on the axis of the car, at the height of the heads.
 */
internal class CarScene(context: Context) : ScenePainter(context) {
    private val paint = context.col(R.color.js_car_paint)
    private val paintDark = context.col(R.color.js_car_paint_dark)
    private val line = context.col(R.color.js_car_line)
    private val ground = context.col(R.color.js_car_ground)
    private val groundLine = context.col(R.color.js_car_ground_line)
    private val inside = context.col(R.color.js_car_inside)
    private val leather = context.col(R.color.js_car_seat)
    private val leatherLight = context.col(R.color.js_car_seat_light)
    private val glass = context.col(R.color.js_car_glass)
    private val light = context.col(R.color.js_car_light)
    private val rear = context.col(R.color.js_car_rear)
    private val screen = context.col(R.color.js_car_screen)

    /** Same arguments as [RoomScene.draw]. */
    fun draw(c: Canvas, cx: Float, cy: Float, u: Float, half: Float) {
        c.save()
        c.translate(cx, cy)
        c.scale(u, u)
        // Parking space
        fill(ground)
        box(c, -half, TOP, half, BOTTOM, 0.03f)
        stroke(groundLine, 0.01f)
        for (side in floatArrayOf(-1f, 1f)) c.drawLine(side * 0.462f, TOP + 0.03f, side * 0.462f, BOTTOM - 0.03f, p)
        body(c)
        cabin(c)
        bench(c)
        for (side in floatArrayOf(-1f, 1f)) seat(c, side * SEAT_X)
        occupant(c, -SEAT_X, cloth, clothDark, trousers, driver = true)
        occupant(c, SEAT_X, leafLight, leaf, trousers, driver = false)
        steeringWheel(c)
        c.restore()
    }

    private fun mirrored(c: Canvas, block: (Float) -> Unit) {
        for (side in floatArrayOf(-1f, 1f)) {
            c.save()
            c.scale(side, 1f)
            block(side)
            c.restore()
        }
    }

    private fun outline(dx: Float = 0f, dy: Float = 0f) {
        path.reset()
        path.moveTo(dx, -0.5f + dy)
        path.cubicTo(0.22f + dx, -0.5f + dy, 0.335f + dx, -0.47f + dy, 0.35f + dx, -0.33f + dy)
        path.cubicTo(0.36f + dx, -0.2f + dy, 0.37f + dx, -0.1f + dy, 0.37f + dx, 0.05f + dy)
        path.cubicTo(0.37f + dx, 0.25f + dy, 0.365f + dx, 0.35f + dy, 0.355f + dx, 0.45f + dy)
        path.cubicTo(0.34f + dx, 0.59f + dy, 0.25f + dx, 0.605f + dy, dx, 0.605f + dy)
        path.cubicTo(-0.25f + dx, 0.605f + dy, -0.34f + dx, 0.59f + dy, -0.355f + dx, 0.45f + dy)
        path.cubicTo(-0.365f + dx, 0.35f + dy, -0.37f + dx, 0.25f + dy, -0.37f + dx, 0.05f + dy)
        path.cubicTo(-0.37f + dx, -0.1f + dy, -0.36f + dx, -0.2f + dy, -0.35f + dx, -0.33f + dy)
        path.cubicTo(-0.335f + dx, -0.47f + dy, -0.22f + dx, -0.5f + dy, dx, -0.5f + dy)
        path.close()
    }

    /** Wheels, bodywork, lights, bonnet, mirrors, windscreen and rear window. */
    private fun body(c: Canvas) {
        fill(shadow)
        outline(0.014f, 0.016f)
        c.drawPath(path, p)
        mirrored(c) {
            fill(device)
            box(c, 0.3f, -0.39f, 0.378f, -0.25f, 0.018f)
            box(c, 0.3f, 0.35f, 0.384f, 0.49f, 0.018f)
            // Mirror: arm, then shell.
            stroke(paintDark, 0.014f)
            c.drawLine(0.35f, -0.175f, 0.385f, -0.187f, p)
            fill(paint)
            box(c, 0.378f, -0.212f, 0.436f, -0.17f, 0.014f)
            fill(glass)
            box(c, 0.384f, -0.181f, 0.43f, -0.171f, 0.004f)
        }
        // Bodywork: brighter in the middle, as a rounded sheet of metal.
        fill(paint)
        p.shader = LinearGradient(-0.37f, 0f, 0.37f, 0f, intArrayOf(paintDark, paint, paint, paintDark), floatArrayOf(0f, 0.22f, 0.7f, 1f), Shader.TileMode.CLAMP)
        outline()
        c.drawPath(path, p)
        stroke(line, 0.004f)
        c.drawPath(path, p)
        mirrored(c) {
            // Headlight and rear light, along the corners.
            path.reset()
            path.moveTo(0.185f, -0.485f)
            path.quadTo(0.31f, -0.465f, 0.328f, -0.395f)
            path.quadTo(0.26f, -0.42f, 0.185f, -0.485f)
            fill(light)
            c.drawPath(path, p)
            path.reset()
            path.moveTo(0.2f, 0.595f)
            path.quadTo(0.325f, 0.585f, 0.345f, 0.505f)
            path.quadTo(0.28f, 0.555f, 0.2f, 0.595f)
            fill(rear)
            c.drawPath(path, p)
            // Bonnet: edge and crease.
            stroke(line, 0.004f)
            path.reset()
            path.moveTo(0f, -0.462f)
            path.quadTo(0.2f, -0.46f, 0.262f, -0.4f)
            path.quadTo(0.29f, -0.36f, 0.3f, -0.29f)
            c.drawPath(path, p)
            c.drawLine(0.13f, -0.445f, 0.165f, -0.305f, p)
            // Doors: gaps and handles.
            c.drawLine(0.318f, -0.185f, 0.366f, -0.18f, p)
            c.drawLine(0.318f, 0.14f, 0.37f, 0.14f, p)
            c.drawLine(0.318f, 0.385f, 0.36f, 0.385f, p)
            stroke(paintDark, 0.009f)
            c.drawLine(0.352f, 0.085f, 0.352f, 0.12f, p)
            c.drawLine(0.352f, 0.325f, 0.35f, 0.36f, p)
        }
        // Grille
        fill(device)
        box(c, -0.11f, -0.496f, 0.11f, -0.484f, 0.006f)
        window(c, -0.292f, 0.265f, -0.195f, 0.315f, -0.03f)
        window(c, 0.505f, 0.235f, 0.425f, 0.3f, 0.018f)
        // Tailgate
        stroke(line, 0.004f)
        c.drawLine(-0.22f, 0.548f, 0.22f, 0.548f, p)
    }

    /** Curved window between the outer edge ([outerY], half-width [outerHalf]) and the cabin; [bow]: bulge of the edges. */
    private fun window(c: Canvas, outerY: Float, outerHalf: Float, innerY: Float, innerHalf: Float, bow: Float) {
        path.reset()
        path.moveTo(-outerHalf, outerY)
        path.quadTo(0f, outerY + bow, outerHalf, outerY)
        path.lineTo(innerHalf, innerY)
        path.quadTo(0f, innerY + bow, -innerHalf, innerY)
        path.close()
        fill(device)
        c.drawPath(path, p)
        lit(-outerHalf, outerY, innerHalf, innerY, glass, glass and 0x00FFFFFF or 0x40000000)
        c.drawPath(path, p)
        p.shader = null
        stroke(line, 0.004f)
        c.drawPath(path, p)
    }

    /** Inside: floor, side windows, dashboard with its screen and speakers, centre console. */
    private fun cabin(c: Canvas) {
        fill(inside)
        box(c, -0.318f, -0.21f, 0.318f, 0.43f, 0.03f)
        mirrored(c) {
            stroke(glass, 0.007f)
            c.drawLine(0.316f, -0.165f, 0.316f, 0.13f, p)
            c.drawLine(0.316f, 0.15f, 0.316f, 0.375f, p)
        }
        lit(0f, -0.215f, 0f, -0.135f, deviceLight, device)
        path.reset()
        path.moveTo(-0.312f, -0.195f)
        path.quadTo(0f, -0.235f, 0.312f, -0.195f)
        path.lineTo(0.305f, -0.145f)
        path.quadTo(0f, -0.165f, -0.305f, -0.145f)
        path.close()
        c.drawPath(path, p)
        mirrored(c) {
            // Speaker grille at each end of the dashboard.
            fill(device)
            c.drawCircle(0.272f, -0.176f, 0.017f, p)
            stroke(deviceLight, 0.0025f)
            c.drawCircle(0.272f, -0.176f, 0.017f, p)
            c.drawCircle(0.272f, -0.176f, 0.009f, p)
        }
        fill(device)
        box(c, -0.05f, -0.18f, 0.05f, -0.158f, 0.005f)
        fill(screen)
        box(c, -0.045f, -0.175f, 0.045f, -0.163f, 0.003f)
        // Console: gear lever, two cup holders.
        solid(c, -0.036f, -0.145f, 0.036f, 0.12f, 0.014f, deviceLight, device, 0.003f)
        stroke(deviceLight, 0.003f)
        c.drawCircle(-0.0f, 0.02f, 0.015f, p)
        c.drawCircle(-0.0f, 0.057f, 0.015f, p)
        fill(device)
        c.drawCircle(0f, -0.07f, 0.02f, p)
        fill(groundLine)
        c.drawCircle(0f, -0.073f, 0.011f, p)
    }

    private fun bench(c: Canvas) {
        solid(c, -0.29f, 0.205f, 0.29f, 0.345f, 0.03f, leatherLight, leather, 0.006f)
        solid(c, -0.295f, 0.33f, 0.295f, 0.405f, 0.03f, leatherLight, leather, 0.003f)
        stroke(line, 0.003f)
        for (x in floatArrayOf(-0.1f, 0.1f)) c.drawLine(x, 0.215f, x, 0.4f, p)
        for (x in floatArrayOf(-0.195f, 0f, 0.195f)) solid(c, x - 0.045f, 0.385f, x + 0.045f, 0.42f, 0.014f, leatherLight, leather, 0.003f)
    }

    private fun seat(c: Canvas, x: Float) {
        solid(c, x - 0.102f, -0.1f, x + 0.102f, 0.06f, 0.028f, leatherLight, leather)
        solid(c, x - 0.112f, 0.035f, x + 0.112f, 0.118f, 0.034f, leatherLight, leather, 0.006f)
        stroke(line, 0.003f)
        for (side in floatArrayOf(-1f, 1f)) c.drawLine(x + side * 0.068f, -0.09f, x + side * 0.068f, 0.105f, p)
        solid(c, x - 0.05f, 0.052f, x + 0.05f, 0.092f, 0.017f, leatherLight, leather, 0.004f)
    }

    /** Person sitting on the seat centred on [x]; the driver holds the wheel, the passenger has their hands on their legs. */
    private fun occupant(c: Canvas, x: Float, top: Int, topDark: Int, legs: Int, driver: Boolean) {
        c.save()
        c.translate(x, 0f)
        mirrored(c) {
            stroke(legs, 0.046f)
            p.strokeCap = Paint.Cap.BUTT
            c.drawLine(0.032f, 0.01f, 0.038f, -0.142f, p)
            stroke(top, 0.032f)
            path.reset()
            path.moveTo(0.078f, 0.014f)
            if (driver) path.quadTo(0.1f, -0.05f, 0.056f, -0.098f) else path.quadTo(0.098f, -0.045f, 0.052f, -0.07f)
            c.drawPath(path, p)
            fill(skin)
            c.drawCircle(if (driver) 0.05f else 0.042f, if (driver) -0.108f else -0.076f, 0.014f, p)
        }
        fill(shadow)
        c.drawOval(-0.092f, -0.028f, 0.096f, 0.056f, p)
        lit(-0.094f, -0.034f, 0.094f, 0.05f, top, topDark)
        c.drawOval(-0.094f, -0.034f, 0.094f, 0.05f, p)
        head(c, 0.76f)
        c.restore()
    }

    /** In front of the driver, over their legs. */
    private fun steeringWheel(c: Canvas) {
        c.save()
        c.translate(-SEAT_X, -0.122f)
        stroke(shadow, 0.012f)
        c.drawOval(-0.056f, -0.027f, 0.062f, 0.037f, p)
        stroke(device, 0.012f)
        c.drawOval(-0.06f, -0.032f, 0.06f, 0.032f, p)
        c.drawLine(-0.055f, 0f, 0.055f, 0f, p)
        c.drawLine(0f, 0f, 0f, 0.028f, p)
        fill(deviceLight)
        c.drawOval(-0.018f, -0.012f, 0.018f, 0.012f, p)
        // The driver's hands stay on the rim.
        fill(skin)
        c.drawCircle(-0.055f, 0.01f, 0.012f, p)
        c.drawCircle(0.055f, 0.01f, 0.012f, p)
        c.restore()
    }

    companion object {
        /** Top and bottom of the drawing (units). */
        const val TOP = -0.52f
        const val BOTTOM = 0.63f
        /** Abscissa of a point at 1: the centre points (0.38) fall on the heads. */
        const val POINT_SCALE = 0.46f
        /** Baseline of "▲ Front", on the bonnet. */
        const val LABEL_Y = -0.37f
        private const val SEAT_X = 0.38f * POINT_SCALE
    }
}
