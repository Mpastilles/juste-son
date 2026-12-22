// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import io.github.mpastilles.justeson.R

/** Colours and brushes shared by the scenes drawn behind the measurement points ([RoomScene], [CarScene]). */
internal abstract class ScenePainter(context: Context) {
    protected val device = context.col(R.color.js_room_device)
    protected val deviceLight = context.col(R.color.js_room_device_light)
    protected val cloth = context.col(R.color.js_room_cloth)
    protected val clothDark = context.col(R.color.js_room_cloth_dark)
    protected val trousers = context.col(R.color.js_room_trousers)
    protected val skin = context.col(R.color.js_room_skin)
    protected val hair = context.col(R.color.js_room_hair)
    protected val leaf = context.col(R.color.js_room_leaf)
    protected val leafLight = context.col(R.color.js_room_leaf_light)
    protected val shadow = context.col(R.color.js_room_shadow)

    protected val p = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val path = Path()
    protected val r = RectF()

    protected fun fill(color: Int) {
        p.shader = null
        p.style = Paint.Style.FILL
        p.color = color
    }

    protected fun stroke(color: Int, width: Float) {
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = width
        p.strokeCap = Paint.Cap.ROUND
        p.color = color
    }

    protected fun box(c: Canvas, left: Float, top: Float, right: Float, bottom: Float, radius: Float) {
        r.set(left, top, right, bottom)
        c.drawRoundRect(r, radius, radius, p)
    }

    /** Box lit from the top left, with its shadow on the floor. */
    protected fun solid(c: Canvas, left: Float, top: Float, right: Float, bottom: Float, radius: Float, light: Int, dark: Int, drop: Float = 0.012f) {
        fill(shadow)
        box(c, left + drop * 0.6f, top + drop, right + drop * 0.6f, bottom + drop, radius)
        lit(left, top, right, bottom, light, dark)
        box(c, left, top, right, bottom, radius)
        p.shader = null
    }

    protected fun lit(left: Float, top: Float, right: Float, bottom: Float, light: Int, dark: Int) {
        fill(light)
        p.shader = LinearGradient(left, top, right, bottom, light, dark, Shader.TileMode.CLAMP)
    }

    /** Head seen from above, facing the top of the screen: ears, nose, face at the front, hair. */
    protected fun head(c: Canvas, scale: Float = 1f) {
        c.save()
        c.scale(scale, scale)
        fill(shadow)
        c.drawOval(-0.062f, -0.064f, 0.074f, 0.088f, p)
        fill(skin)
        c.drawOval(-0.077f, -0.018f, -0.055f, 0.022f, p)
        c.drawOval(0.055f, -0.018f, 0.077f, 0.022f, p)
        path.reset()
        path.moveTo(-0.014f, -0.07f)
        path.quadTo(0f, -0.108f, 0.014f, -0.07f)
        path.close()
        c.drawPath(path, p)
        c.drawOval(-0.064f, -0.08f, 0.064f, 0.07f, p)
        fill(hair)
        p.shader = RadialGradient(-0.02f, -0.02f, 0.1f, hair, device, Shader.TileMode.CLAMP)
        c.drawOval(-0.066f, -0.062f, 0.066f, 0.078f, p)
        p.shader = null
        c.restore()
    }
}
