// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import io.github.mpastilles.justeson.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Animated diagrams of the intro (one per page), drawn in code with the palette of the theme (D31).
 * The motion comes from [IntroMotion]; with animations disabled in the system, a fixed frame is drawn.
 * The redraw loop only runs while the view is drawn (visible screen).
 */
class IntroIllustrationView(context: Context) : View(context) {
    /** Page shown (0–4). */
    var page = 0
        set(v) {
            field = v
            contentDescription = context.getString(DESCRIPTIONS[v.coerceIn(0, DESCRIPTIONS.lastIndex)])
            startMs = SystemClock.uptimeMillis()
            invalidate()
        }

    private val animated = ValueAnimator.areAnimatorsEnabled()
    private var startMs = SystemClock.uptimeMillis()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()
    private val dash = DashPathEffect(floatArrayOf(context.dp(6).toFloat(), context.dp(4).toFloat()), 0f)

    private fun c(res: Int) = context.getColor(res)
    private fun alpha(color: Int, a: Float) = (color and 0x00FFFFFF) or ((a.coerceIn(0f, 1f) * 255).toInt() shl 24)
    private fun px(v: Float) = v * resources.displayMetrics.density

    init { page = 0 }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        val h = min(context.dp(300), (context.screenHeightPx() * 0.4f).toInt())
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        val t = SystemClock.uptimeMillis() - startMs
        fun ph(period: Long, frozen: Float) = if (animated) IntroMotion.phase(t, period) else frozen
        when (page) {
            0 -> drawApp(canvas, ph(2400, 0.3f))
            1 -> drawMeasure(canvas, ph(7000, 0.99f))
            2 -> drawCorrection(canvas, ph(6000, 0.6f))
            3 -> drawDevices(canvas, ph(6000, 0.1f))
            else -> drawPrivacy(canvas, ph(3000, 0.25f))
        }
        if (animated) postInvalidateOnAnimation()
    }

    // ---------------------------------------------------------------- shapes

    private fun stroke(color: Int, widthDp: Float = 2f) {
        p.style = Paint.Style.STROKE
        p.strokeWidth = px(widthDp)
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        p.pathEffect = null
        p.color = color
    }

    private fun fill(color: Int) {
        p.style = Paint.Style.FILL
        p.pathEffect = null
        p.color = color
    }

    /** Phone of height [h] centred on (cx, cy); returns its screen rectangle. */
    private fun phone(cv: Canvas, cx: Float, cy: Float, h: Float): RectF {
        val w = h * 0.52f
        rect.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
        fill(c(R.color.js_surface)); cv.drawRoundRect(rect, w * 0.16f, w * 0.16f, p)
        stroke(c(R.color.js_text2)); cv.drawRoundRect(rect, w * 0.16f, w * 0.16f, p)
        // Microphone at the bottom edge.
        fill(c(R.color.js_text2)); cv.drawCircle(cx, rect.bottom - w * 0.1f, px(2f), p)
        return RectF(rect.left + w * 0.12f, rect.top + w * 0.2f, rect.right - w * 0.12f, rect.bottom - w * 0.25f)
    }

    /** Speaker of height [h] centred on (cx, cy). */
    private fun speaker(cv: Canvas, cx: Float, cy: Float, h: Float, color: Int = c(R.color.js_text2)) {
        val w = h * 0.62f
        rect.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
        fill(c(R.color.js_surface)); cv.drawRoundRect(rect, w * 0.12f, w * 0.12f, p)
        stroke(color); cv.drawRoundRect(rect, w * 0.12f, w * 0.12f, p)
        cv.drawCircle(cx, cy - h * 0.25f, w * 0.13f, p)
        cv.drawCircle(cx, cy + h * 0.13f, w * 0.3f, p)
        fill(color); cv.drawCircle(cx, cy + h * 0.13f, w * 0.08f, p)
    }

    /** Car seen from the side, width [w], bottom of the wheels at [baseY]. */
    private fun car(cv: Canvas, cx: Float, baseY: Float, w: Float, color: Int) {
        val r = w * 0.11f
        val body = baseY - r
        path.reset()
        path.moveTo(cx - w / 2, body)
        path.lineTo(cx - w / 2, body - w * 0.16f)
        path.lineTo(cx - w * 0.28f, body - w * 0.2f)
        path.lineTo(cx - w * 0.14f, body - w * 0.38f)
        path.lineTo(cx + w * 0.18f, body - w * 0.38f)
        path.lineTo(cx + w * 0.32f, body - w * 0.2f)
        path.lineTo(cx + w / 2, body - w * 0.16f)
        path.lineTo(cx + w / 2, body)
        path.close()
        fill(c(R.color.js_surface)); cv.drawPath(path, p)
        stroke(color); cv.drawPath(path, p)
        fill(c(R.color.js_surface))
        cv.drawCircle(cx - w * 0.28f, body, r, p); cv.drawCircle(cx + w * 0.28f, body, r, p)
        stroke(color)
        cv.drawCircle(cx - w * 0.28f, body, r, p); cv.drawCircle(cx + w * 0.28f, body, r, p)
    }

    /** Headphones of size [s] centred on (cx, cy). */
    private fun headphones(cv: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        stroke(color, 2.5f)
        rect.set(cx - s * 0.4f, cy - s * 0.5f, cx + s * 0.4f, cy + s * 0.3f)
        cv.drawArc(rect, 180f, 180f, false, p)
        for (side in floatArrayOf(-1f, 1f)) {
            val x = cx + side * s * 0.4f
            rect.set(x - s * 0.11f, cy - s * 0.05f, x + s * 0.11f, cy + s * 0.32f)
            fill(c(R.color.js_surface)); cv.drawRoundRect(rect, s * 0.06f, s * 0.06f, p)
            stroke(color, 2.5f); cv.drawRoundRect(rect, s * 0.06f, s * 0.06f, p)
        }
    }

    /** Small curve glyph (a profile) in [box]: bumpy, or flattened when [corrected]. */
    private fun curveGlyph(cv: Canvas, box: RectF, progress: Float, color: Int) {
        path.reset()
        val n = 40
        for (i in 0..n) {
            val x = i.toDouble() / n
            val db = IntroMotion.correctedDb(x, progress)
            val gx = box.left + box.width() * i / n
            val gy = box.centerY() - (db / 12.0).toFloat() * box.height() / 2
            if (i == 0) path.moveTo(gx, gy) else path.lineTo(gx, gy)
        }
        stroke(color, 2f); cv.drawPath(path, p)
    }

    // ---------------------------------------------------------------- pages

    /** 0. The app: the speaker plays, the phone listens and corrects. */
    private fun drawApp(cv: Canvas, phase: Float) {
        val h = height * 0.62f
        val sx = width * 0.28f
        val phoneX = width * 0.72f
        val cy = height / 2f
        // Waves from the speaker towards the phone.
        val from = h * 0.36f
        val travel = (phoneX - sx) - from - h * 0.2f
        for ((r, a) in IntroMotion.ripples(phase, 3)) {
            stroke(alpha(c(R.color.js_accent), a * 0.9f), 2.5f)
            val rad = from + r * travel
            rect.set(sx - rad, cy - rad, sx + rad, cy + rad)
            cv.drawArc(rect, -35f, 70f, false, p)
        }
        speaker(cv, sx, cy, h)
        val screen = phone(cv, phoneX, cy, h)
        // On the phone: the measured curve becomes flat, in a loop.
        val progress = IntroMotion.correctionProgress(phase * 0.5f + 0.25f)
        curveGlyph(cv, screen, progress, c(R.color.js_accent))
    }

    /** 1. The measurement: guided points around the listening position. */
    private fun drawMeasure(cv: Canvas, phase: Float) {
        val s = min(width.toFloat(), height * 1.5f)
        val room = RectF(width / 2f - s * 0.42f, height * 0.06f, width / 2f + s * 0.42f, height * 0.94f)
        fill(c(R.color.js_surface)); cv.drawRoundRect(room, px(8f), px(8f), p)
        stroke(c(R.color.js_outline)); cv.drawRoundRect(room, px(8f), px(8f), p)
        val sh = room.height() * 0.22f
        val sp = listOf(room.left + room.width() * 0.2f, room.right - room.width() * 0.2f)
        for (x in sp) speaker(cv, x, room.top + sh * 0.7f, sh)
        // Points: the listening position first, then around it.
        val cx = room.centerX()
        val cy = room.top + room.height() * 0.66f
        val rx = room.width() * 0.2f
        val ry = room.height() * 0.17f
        val pts = mutableListOf(cx to cy)
        for (k in 0 until 6) {
            val ang = -PI / 2 + k * 2 * PI / 6
            pts += (cx + (rx * cos(ang)).toFloat()) to (cy + (ry * sin(ang)).toFloat())
        }
        val shown = IntroMotion.visiblePoints(phase, pts.size)
        val active = shown - 1
        val (ax, ay) = pts[active]
        // Sound from both speakers to the current point.
        stroke(alpha(c(R.color.js_accent), 0.6f), 1.5f); p.pathEffect = dash
        for (x in sp) cv.drawLine(x, room.top + sh * 1.2f, ax, ay, p)
        val dot = px(7f)
        p.textAlign = Paint.Align.CENTER
        p.textSize = px(10f)
        for (i in 0 until shown) {
            val (x, y) = pts[i]
            fill(c(if (i == active) R.color.js_accent else R.color.js_accent_soft)); cv.drawCircle(x, y, dot, p)
            stroke(c(R.color.js_accent), 1.5f); cv.drawCircle(x, y, dot, p)
            fill(c(if (i == active) R.color.js_on_accent else R.color.js_accent))
            cv.drawText((i + 1).toString(), x, y + p.textSize * 0.35f, p)
        }
        // Pulse on the point being measured.
        val pulse = IntroMotion.phase((phase * 7000).toLong(), 1000)
        stroke(alpha(c(R.color.js_accent), 1f - pulse), 2f)
        cv.drawCircle(ax, ay, dot * (1.2f + pulse * 1.6f), p)
    }

    /** 2. The correction: measured curve, flattened only inside the reliable band. */
    private fun drawCorrection(cv: Canvas, phase: Float) {
        val legendH = px(22f)
        val box = RectF(px(12f), px(8f), width - px(12f), height - legendH - px(6f))
        fill(c(R.color.js_surface)); cv.drawRoundRect(box, px(8f), px(8f), p)
        val plot = RectF(box.left + px(8f), box.top + px(10f), box.right - px(8f), box.bottom - px(10f))
        fun xOf(x: Double) = plot.left + (x * plot.width()).toFloat()
        fun yOf(db: Double) = plot.centerY() - (db / 12.0).toFloat() * plot.height() / 2
        // Outside the reliable band: shaded.
        fill(c(R.color.js_chart_outband))
        cv.drawRect(plot.left, plot.top, xOf(IntroMotion.BAND_LO), plot.bottom, p)
        cv.drawRect(xOf(IntroMotion.BAND_HI), plot.top, plot.right, plot.bottom, p)
        // Target (0 dB).
        stroke(c(R.color.js_curve_target), 1.5f); p.pathEffect = dash
        cv.drawLine(plot.left, yOf(0.0), plot.right, yOf(0.0), p)
        val n = 120
        fun curve(progress: Float, color: Int, w: Float) {
            path.reset()
            for (i in 0..n) {
                val x = i.toDouble() / n
                val y = yOf(IntroMotion.correctedDb(x, progress))
                if (i == 0) path.moveTo(xOf(x), y) else path.lineTo(xOf(x), y)
            }
            stroke(color, w); cv.drawPath(path, p)
        }
        val progress = IntroMotion.correctionProgress(phase)
        curve(0f, alpha(c(R.color.js_curve_before), 0.55f + 0.45f * (1f - progress)), 2f)
        if (progress > 0f) curve(progress, c(R.color.js_curve_after), 2.5f)
        // Legend: the meaning is never carried by colour alone.
        val items = listOf(
            R.color.js_curve_before to R.string.intro_legend_measured,
            R.color.js_curve_after to R.string.intro_legend_corrected,
            R.color.js_chart_outband to R.string.intro_legend_outband,
        )
        p.textSize = px(12f)
        p.textAlign = Paint.Align.LEFT
        val labels = items.map { context.getString(it.second) }
        val sw = px(14f)
        val gap = px(14f)
        val total = labels.sumOf { (sw + px(4f) + p.measureText(it)).toDouble() }.toFloat() + gap * (labels.size - 1)
        var x = (width - total) / 2f
        val ly = height - legendH / 2f
        items.forEachIndexed { i, (color, _) ->
            if (color == R.color.js_chart_outband) {
                fill(c(R.color.js_chart_outband)); cv.drawRect(x, ly - px(6f), x + sw, ly + px(6f), p)
                stroke(c(R.color.js_divider), 1f); cv.drawRect(x, ly - px(6f), x + sw, ly + px(6f), p)
            } else {
                stroke(c(color), 2.5f); cv.drawLine(x, ly, x + sw, ly, p)
            }
            x += sw + px(4f)
            fill(c(R.color.js_text2)); cv.drawText(labels[i], x, ly + p.textSize * 0.35f, p)
            x += p.measureText(labels[i]) + gap
        }
    }

    /** 3. One profile per device, applied on connection. */
    private fun drawDevices(cv: Canvas, phase: Float) {
        val active = IntroMotion.activeIndex(phase, 3)
        val topY = height * 0.32f
        val xs = floatArrayOf(width * 0.2f, width * 0.5f, width * 0.8f)
        val size = min(width * 0.2f, height * 0.36f)
        val phoneY = height * 0.78f
        val phoneH = height * 0.36f
        // Link (Bluetooth) to the active device.
        val local = (phase * 3f) % 1f
        stroke(c(R.color.js_accent), 2f); p.pathEffect = dash
        cv.drawLine(width / 2f, phoneY - phoneH / 2, xs[active], topY + size * 0.55f, p)
        for (i in 0..2) {
            val col = if (i == active) c(R.color.js_accent) else alpha(c(R.color.js_text2), 0.45f)
            when (i) {
                0 -> speaker(cv, xs[i], topY, size, col)
                1 -> car(cv, xs[i], topY + size * 0.45f, size * 1.3f, col)
                else -> headphones(cv, xs[i], topY + size * 0.05f, size, col)
            }
        }
        val screen = phone(cv, width / 2f, phoneY, phoneH)
        // On the phone: the profile of the active device, applied in a short fade.
        val appear = IntroMotion.smooth(local * 4f)
        val shape = when (active) { 0 -> 1f; 1 -> 0.4f; else -> 0.7f }
        curveGlyph(cv, screen, 1f - shape * appear, alpha(c(R.color.js_accent), appear))
    }

    /** 4. Private: everything stays on the phone (no Internet). */
    private fun drawPrivacy(cv: Canvas, phase: Float) {
        val h = height * 0.7f
        val cx = width * 0.38f
        val cy = height / 2f
        val screen = phone(cv, cx, cy, h)
        // Shield with a check mark, breathing slightly.
        val k = 1f + 0.05f * sin(phase * 2 * PI).toFloat()
        val sw = screen.width() * 0.62f * k
        val sh = sw * 1.15f
        val top = screen.centerY() - sh / 2
        path.reset()
        path.moveTo(cx, top)
        path.lineTo(cx + sw / 2, top + sh * 0.18f)
        path.quadTo(cx + sw / 2, top + sh * 0.75f, cx, top + sh)
        path.quadTo(cx - sw / 2, top + sh * 0.75f, cx - sw / 2, top + sh * 0.18f)
        path.close()
        fill(c(R.color.js_accent_soft)); cv.drawPath(path, p)
        stroke(c(R.color.js_accent), 2f); cv.drawPath(path, p)
        path.reset()
        path.moveTo(cx - sw * 0.2f, top + sh * 0.5f)
        path.lineTo(cx - sw * 0.03f, top + sh * 0.66f)
        path.lineTo(cx + sw * 0.22f, top + sh * 0.36f)
        stroke(c(R.color.js_accent), 3f); cv.drawPath(path, p)
        // Crossed-out cloud: nothing leaves the phone.
        val ccx = width * 0.72f
        val ccy = cy - h * 0.1f
        val r = min(width * 0.06f, h * 0.12f)
        path.reset()
        path.addCircle(ccx - r * 0.9f, ccy + r * 0.25f, r * 0.75f, Path.Direction.CW)
        path.addCircle(ccx, ccy - r * 0.15f, r, Path.Direction.CW)
        path.addCircle(ccx + r * 0.95f, ccy + r * 0.3f, r * 0.7f, Path.Direction.CW)
        fill(c(R.color.js_surface2)); cv.drawPath(path, p)
        rect.set(ccx - r * 1.6f, ccy + r * 0.2f, ccx + r * 1.6f, ccy + r)
        cv.drawRect(rect, p)
        stroke(c(R.color.js_error), 3f)
        cv.drawLine(ccx - r * 1.5f, ccy + r * 1.1f, ccx + r * 1.5f, ccy - r * 1.1f, p)
        // Dotted path from the phone to the cloud, cut before it.
        stroke(alpha(c(R.color.js_text2), 0.6f), 1.5f); p.pathEffect = dash
        cv.drawLine(screen.right + px(10f), cy - h * 0.05f, ccx - r * 1.9f, ccy + r * 0.5f, p)
    }

    companion object {
        private val DESCRIPTIONS = intArrayOf(
            R.string.intro_illus_0, R.string.intro_illus_1, R.string.intro_illus_2,
            R.string.intro_illus_3, R.string.intro_illus_4,
        )
    }
}
