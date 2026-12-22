// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Path
import android.graphics.Shader
import io.github.mpastilles.justeson.R

/**
 * Living room seen from above, behind the measurement points: speakers and television along the front wall, listener in an
 * armchair. Drawn in code with the colours of the theme (js_room_…). Unit: [PositionsView.roomUnit], origin at
 * the listener's head; the armchair and the listener are to the scale of the points (50 cm = [HALF_METRE]), the front
 * wall is brought closer.
 */
internal class RoomScene(context: Context) : ScenePainter(context) {
    private val wall = context.col(R.color.js_room_wall)
    private val floor = context.col(R.color.js_room_floor)
    private val floorAlt = context.col(R.color.js_room_floor_alt)
    private val joint = context.col(R.color.js_room_joint)
    private val rug = context.col(R.color.js_room_rug)
    private val rugLine = context.col(R.color.js_room_rug_line)
    private val seat = context.col(R.color.js_room_seat)
    private val seatLight = context.col(R.color.js_room_seat_light)
    private val wood = context.col(R.color.js_room_wood)
    private val woodDark = context.col(R.color.js_room_wood_dark)

    /** Room of half-width [half] (in units: wider than the points in landscape), head at ([cx], [cy]), unit [u] in pixels. */
    fun draw(c: Canvas, cx: Float, cy: Float, u: Float, half: Float) {
        c.save()
        c.translate(cx, cy)
        c.scale(u, u)
        floor(c, half)
        rug(c)
        frontWall(c)
        armchair(c)
        listener(c)
        sideTable(c, -0.415f, 0.03f)
        plant(c, 0.4f, 0.26f)
        c.restore()
    }

    /** Walls, then floorboards with staggered joints. */
    private fun floor(c: Canvas, half: Float) {
        fill(wall)
        box(c, -half, TOP, half, BOTTOM, 0.03f)
        val l = -half + WALL
        val t = TOP + WALL
        val right = half - WALL
        val b = BOTTOM - WALL
        c.save()
        c.clipRect(l, t, right, b)
        fill(floor)
        c.drawRect(l, t, right, b, p)
        val board = 0.062f
        val length = 0.46f
        var row = 0
        var y = t
        while (y < b) {
            var x = l - length * ((row * 3) % 5) / 5f
            var n = row
            while (x < right) {
                if (n % 3 == 0) { fill(floorAlt); c.drawRect(x, y, x + length, y + board, p) }
                stroke(joint, 0.002f)
                c.drawLine(x, y, x, y + board, p)
                x += length
                n++
            }
            stroke(joint, 0.002f)
            c.drawLine(l, y, right, y, p)
            y += board
            row++
        }
        // Shadow of the front wall on the floor.
        fill(shadow)
        p.shader = LinearGradient(0f, t, 0f, t + 0.05f, shadow, shadow and 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawRect(l, t, right, t + 0.05f, p)
        p.shader = null
        c.restore()
    }

    private fun rug(c: Canvas) {
        fill(rug)
        box(c, -0.335f, -0.335f, 0.335f, 0.12f, 0.012f)
        stroke(rugLine, 0.005f)
        box(c, -0.318f, -0.318f, 0.318f, 0.103f, 0.008f)
        stroke(rugLine, 0.002f)
        box(c, -0.306f, -0.306f, 0.306f, 0.091f, 0.006f)
    }

    /** Low cabinet with the television, and a speaker on each side turned towards the listener. */
    private fun frontWall(c: Canvas) {
        solid(c, -0.2f, -0.49f, 0.2f, -0.405f, 0.008f, wood, woodDark)
        stroke(woodDark, 0.002f)
        c.drawLine(-0.067f, -0.418f, -0.067f, -0.405f, p)
        c.drawLine(0.067f, -0.418f, 0.067f, -0.405f, p)
        c.drawLine(-0.198f, -0.418f, 0.198f, -0.418f, p)
        // Television from above: foot, then the thin screen.
        fill(device)
        box(c, -0.05f, -0.47f, 0.05f, -0.435f, 0.008f)
        solid(c, -0.165f, -0.462f, 0.165f, -0.445f, 0.004f, deviceLight, device, 0.006f)
        for (side in floatArrayOf(-1f, 1f)) {
            c.save()
            c.translate(side * 0.31f, -0.435f)
            c.rotate(side * 20f)
            speaker(c)
            c.restore()
        }
    }

    /** Speaker seen slightly from the front, so that its drivers can be recognised. */
    private fun speaker(c: Canvas) {
        solid(c, -0.055f, -0.045f, 0.055f, 0.055f, 0.008f, deviceLight, device)
        fill(device)
        box(c, -0.055f, 0.0f, 0.055f, 0.055f, 0.008f)
        driver(c, -0.018f, 0.0275f, 0.021f)
        driver(c, 0.031f, 0.0275f, 0.0115f)
    }

    private fun driver(c: Canvas, x: Float, y: Float, radius: Float) {
        fill(deviceLight)
        c.drawCircle(x, y, radius, p)
        fill(device)
        c.drawCircle(x, y, radius * 0.82f, p)
        fill(deviceLight)
        c.drawCircle(x, y, radius * 0.34f, p)
    }

    private fun armchair(c: Canvas) {
        fill(shadow)
        box(c, -0.21f, -0.105f, 0.232f, 0.222f, 0.05f)
        // Seat cushion, armrests, then the backrest over them.
        solid(c, -0.165f, -0.135f, 0.165f, 0.12f, 0.03f, seatLight, seat)
        for (side in floatArrayOf(-1f, 1f)) {
            val x = side * 0.187f
            solid(c, x - 0.034f, -0.115f, x + 0.034f, 0.18f, 0.03f, seatLight, seat, 0.006f)
        }
        solid(c, -0.215f, 0.105f, 0.215f, 0.205f, 0.042f, seatLight, seat, 0.004f)
        stroke(seat, 0.003f)
        c.drawLine(-0.15f, 0.122f, 0.15f, 0.122f, p)
    }

    /** Listener sitting in the armchair, facing the speakers: feet, legs, arms, shoulders, head. */
    private fun listener(c: Canvas) {
        for (side in floatArrayOf(-1f, 1f)) {
            c.save()
            c.scale(side, 1f)
            // Shoe, then the leg.
            fill(device)
            box(c, 0.036f, -0.232f, 0.076f, -0.17f, 0.018f)
            stroke(shadow, 0.066f)
            c.drawLine(0.056f, 0.03f, 0.064f, -0.158f, p)
            stroke(trousers, 0.062f)
            c.drawLine(0.05f, 0.02f, 0.058f, -0.165f, p)
            // Arm on the armrest, hand at the front.
            stroke(cloth, 0.044f)
            path.reset()
            path.moveTo(0.115f, 0.035f)
            path.quadTo(0.175f, 0.03f, 0.18f, -0.045f)
            c.drawPath(path, p)
            fill(skin)
            c.drawOval(0.162f, -0.095f, 0.198f, -0.052f, p)
            c.restore()
        }
        // Shoulders
        fill(shadow)
        c.drawOval(-0.138f, -0.04f, 0.146f, 0.096f, p)
        lit(-0.14f, -0.05f, 0.14f, 0.085f, cloth, clothDark)
        c.drawOval(-0.14f, -0.05f, 0.14f, 0.085f, p)
        p.shader = null
        head(c)
    }

    /** Round side table with a cup. */
    private fun sideTable(c: Canvas, x: Float, y: Float) {
        fill(shadow)
        c.drawCircle(x + 0.006f, y + 0.01f, 0.055f, p)
        lit(x - 0.055f, y - 0.055f, x + 0.055f, y + 0.055f, wood, woodDark)
        c.drawCircle(x, y, 0.055f, p)
        fill(rugLine)
        c.drawCircle(x + 0.008f, y - 0.008f, 0.021f, p)
        fill(woodDark)
        c.drawCircle(x + 0.008f, y - 0.008f, 0.015f, p)
    }

    /** Potted plant: two rings of leaves around the pot. */
    private fun plant(c: Canvas, x: Float, y: Float) {
        fill(shadow)
        c.drawCircle(x + 0.008f, y + 0.012f, 0.06f, p)
        fill(woodDark)
        c.drawCircle(x, y, 0.036f, p)
        for ((count, length, color) in listOf(Triple(9, 0.078f, leaf), Triple(6, 0.052f, leafLight))) {
            for (i in 0 until count) {
                c.save()
                c.translate(x, y)
                c.rotate(360f * i / count + if (count == 6) 20f else 0f)
                path.reset()
                path.moveTo(0f, 0f)
                path.quadTo(length * 0.38f, -length * 0.55f, 0f, -length)
                path.quadTo(-length * 0.38f, -length * 0.55f, 0f, 0f)
                fill(color)
                c.drawPath(path, p)
                stroke(leaf, 0.0015f)
                c.drawLine(0f, 0f, 0f, -length * 0.85f, p)
                c.restore()
            }
        }
    }

    companion object {
        /** Top and bottom of the room, thickness of its walls (units). */
        const val TOP = -0.52f
        const val BOTTOM = 0.36f
        private const val WALL = 0.014f
        /** Distance of the points placed 50 cm from the centre. */
        const val HALF_METRE = 0.273f
    }
}
