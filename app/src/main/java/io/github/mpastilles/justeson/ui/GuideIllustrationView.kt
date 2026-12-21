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
 * Animated diagrams of the guides (one per page), drawn in code with the palette of the theme (D31).
 * The motion comes from [GuideMotion]; with animations disabled in the system, a fixed frame is drawn.
 * The redraw loop only runs while the view is drawn (visible screen).
 */
class GuideIllustrationView(context: Context) : View(context) {
    /** Diagram shown, with its description for screen readers. */
    enum class Scene(val description: Int) {
        APP(R.string.intro_illus_0), MEASURE(R.string.intro_illus_1), CORRECT(R.string.intro_illus_2),
        DEVICES(R.string.intro_illus_3), PRIVACY(R.string.intro_illus_4),
        PLACEMENT_ROOM(R.string.guide_illus_placement_room), PLACEMENT_CAR(R.string.guide_illus_placement_car),
        LEVEL(R.string.guide_illus_level), POINTS_ROOM(R.string.guide_illus_points_room),
        POINTS_CAR(R.string.guide_illus_points_car), IMPORT(R.string.guide_illus_import), BACKUP(R.string.guide_illus_backup),
    }

    var scene = Scene.APP
        set(v) {
            field = v
            contentDescription = context.getString(v.description)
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

    init { scene = Scene.APP }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        val h = min(context.dp(300), (context.screenHeightPx() * 0.4f).toInt())
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        val t = SystemClock.uptimeMillis() - startMs
        fun ph(period: Long, frozen: Float) = if (animated) GuideMotion.phase(t, period) else frozen
        when (scene) {
            Scene.APP -> drawApp(canvas, ph(2400, 0.3f))
            Scene.MEASURE -> drawMeasure(canvas, ph(7000, 0.99f))
            Scene.CORRECT -> drawCorrection(canvas, ph(6000, 0.6f))
            Scene.DEVICES -> drawDevices(canvas, ph(6000, 0.1f))
            Scene.PRIVACY -> drawPrivacy(canvas, ph(3000, 0.25f))
            Scene.PLACEMENT_ROOM -> drawPlacementRoom(canvas, ph(6000, 0.9f))
            Scene.PLACEMENT_CAR -> drawPlacementCar(canvas, ph(6000, 0.9f))
            Scene.LEVEL -> drawLevel(canvas, ph(4000, 0.7f))
            Scene.POINTS_ROOM -> drawPointsRoom(canvas, ph(10_500, 0.3f))
            Scene.POINTS_CAR -> drawPointsCar(canvas, ph(9000, 0.3f))
            Scene.IMPORT -> drawImport(canvas, ph(6000, 0.9f))
            Scene.BACKUP -> drawBackup(canvas, ph(6000, 0.35f))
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

    /**
     * Phone of height [h] centred on (cx, cy); returns its screen rectangle. [micTop]: upside down, the
     * microphone (bottom edge of the phone) towards the ceiling, as the measurement asks.
     */
    private fun phone(cv: Canvas, cx: Float, cy: Float, h: Float, micTop: Boolean = false): RectF {
        val w = h * 0.52f
        rect.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
        fill(c(R.color.js_surface)); cv.drawRoundRect(rect, w * 0.16f, w * 0.16f, p)
        stroke(c(R.color.js_text2)); cv.drawRoundRect(rect, w * 0.16f, w * 0.16f, p)
        fill(c(if (micTop) R.color.js_accent else R.color.js_text2))
        if (micTop) {
            cv.drawCircle(cx, rect.top + w * 0.1f, px(3f), p)
            return RectF(rect.left + w * 0.12f, rect.top + w * 0.25f, rect.right - w * 0.12f, rect.bottom - w * 0.2f)
        }
        // Microphone at the bottom edge.
        cv.drawCircle(cx, rect.bottom - w * 0.1f, px(2f), p)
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
            val db = GuideMotion.correctedDb(x, progress)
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
        for ((r, a) in GuideMotion.ripples(phase, 3)) {
            stroke(alpha(c(R.color.js_accent), a * 0.9f), 2.5f)
            val rad = from + r * travel
            rect.set(sx - rad, cy - rad, sx + rad, cy + rad)
            cv.drawArc(rect, -35f, 70f, false, p)
        }
        speaker(cv, sx, cy, h)
        val screen = phone(cv, phoneX, cy, h)
        // On the phone: the measured curve becomes flat, in a loop.
        val progress = GuideMotion.correctionProgress(phase * 0.5f + 0.25f)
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
        val shown = GuideMotion.visiblePoints(phase, pts.size)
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
        val pulse = GuideMotion.phase((phase * 7000).toLong(), 1000)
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
        cv.drawRect(plot.left, plot.top, xOf(GuideMotion.BAND_LO), plot.bottom, p)
        cv.drawRect(xOf(GuideMotion.BAND_HI), plot.top, plot.right, plot.bottom, p)
        // Target (0 dB).
        stroke(c(R.color.js_curve_target), 1.5f); p.pathEffect = dash
        cv.drawLine(plot.left, yOf(0.0), plot.right, yOf(0.0), p)
        val n = 120
        fun curve(progress: Float, color: Int, w: Float) {
            path.reset()
            for (i in 0..n) {
                val x = i.toDouble() / n
                val y = yOf(GuideMotion.correctedDb(x, progress))
                if (i == 0) path.moveTo(xOf(x), y) else path.lineTo(xOf(x), y)
            }
            stroke(color, w); cv.drawPath(path, p)
        }
        val progress = GuideMotion.correctionProgress(phase)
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
        val active = GuideMotion.activeIndex(phase, 3)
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
        val appear = GuideMotion.smooth(local * 4f)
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

    // ---------------------------------------------------------------- guides of the screens (D50)

    /** Text in the secondary colour, centred on x (labels of the diagrams, from the string resources). */
    private fun caption(cv: Canvas, res: Int, x: Float, y: Float, color: Int = c(R.color.js_text2), align: Paint.Align = Paint.Align.CENTER) {
        fill(color)
        p.textSize = px(12f)
        p.textAlign = align
        cv.drawText(context.getString(res), x, y, p)
    }

    /** Upward arrow (the microphone points to the ceiling) above (x, y), with its label. */
    private fun micArrow(cv: Canvas, x: Float, y: Float, len: Float, a: Float) {
        stroke(alpha(c(R.color.js_accent), a), 2.5f)
        cv.drawLine(x, y, x, y - len, p)
        cv.drawLine(x, y - len, x - len * 0.22f, y - len * 0.75f, p)
        cv.drawLine(x, y - len, x + len * 0.22f, y - len * 0.75f, p)
        caption(cv, R.string.guide_label_mic, x + len * 0.35f, y - len * 0.45f, alpha(c(R.color.js_accent), a), Paint.Align.LEFT)
    }

    /** Small person seen from the side, feet at [baseY], height [h]. */
    private fun person(cv: Canvas, cx: Float, baseY: Float, h: Float, color: Int) {
        stroke(color, 2.5f)
        val head = h * 0.12f
        cv.drawCircle(cx, baseY - h + head, head, p)
        cv.drawLine(cx, baseY - h + 2 * head, cx, baseY - h * 0.45f, p)
        cv.drawLine(cx, baseY - h * 0.45f, cx - h * 0.15f, baseY, p)
        cv.drawLine(cx, baseY - h * 0.45f, cx + h * 0.15f, baseY, p)
        cv.drawLine(cx, baseY - h * 0.75f, cx - h * 0.18f, baseY - h * 0.55f, p)
        cv.drawLine(cx, baseY - h * 0.75f, cx + h * 0.18f, baseY - h * 0.55f, p)
    }

    /** Text file icon of height [h] centred on (cx, cy). */
    private fun file(cv: Canvas, cx: Float, cy: Float, h: Float, color: Int) {
        val w = h * 0.78f
        val fold = w * 0.3f
        path.reset()
        path.moveTo(cx - w / 2, cy - h / 2)
        path.lineTo(cx + w / 2 - fold, cy - h / 2)
        path.lineTo(cx + w / 2, cy - h / 2 + fold)
        path.lineTo(cx + w / 2, cy + h / 2)
        path.lineTo(cx - w / 2, cy + h / 2)
        path.close()
        fill(c(R.color.js_surface)); cv.drawPath(path, p)
        stroke(color, 2f); cv.drawPath(path, p)
        for (k in 1..3) {
            val y = cy - h / 2 + fold + k * h * 0.17f
            cv.drawLine(cx - w * 0.3f, y, cx + w * 0.3f, y, p)
        }
    }

    /** Placing the phone in a room: on books on a table, at ear height, microphone to the ceiling. */
    private fun drawPlacementRoom(cv: Canvas, phase: Float) {
        val floor = height * 0.95f
        val earY = height * 0.36f
        val ph = height * 0.3f
        val cx = width * 0.4f
        // Table, then books up to the phone.
        val tableY = height * 0.7f
        stroke(c(R.color.js_text2), 2.5f)
        cv.drawLine(cx - width * 0.16f, tableY, cx + width * 0.16f, tableY, p)
        cv.drawLine(cx - width * 0.13f, tableY, cx - width * 0.13f, floor, p)
        cv.drawLine(cx + width * 0.13f, tableY, cx + width * 0.13f, floor, p)
        stroke(c(R.color.js_divider), 1.5f)
        cv.drawLine(0f, floor, width.toFloat(), floor, p)
        val booksTop = earY + ph / 2
        val n = 3
        val bh = (tableY - booksTop) / n
        val widths = floatArrayOf(0.13f, 0.11f, 0.12f)
        for (k in 0 until n) {
            val bw = width * widths[k]
            rect.set(cx - bw / 2 + (k - 1) * px(3f), tableY - (k + 1) * bh, cx + bw / 2 + (k - 1) * px(3f), tableY - k * bh)
            fill(c(R.color.js_surface2)); cv.drawRect(rect, p)
            stroke(c(R.color.js_text2), 1.5f); cv.drawRect(rect, p)
        }
        // Ear height.
        stroke(alpha(c(R.color.js_text2), 0.7f), 1.5f); p.pathEffect = dash
        cv.drawLine(width * 0.06f, earY, width * 0.94f, earY, p)
        caption(cv, R.string.guide_label_ear, width * 0.94f, earY - px(6f), align = Paint.Align.RIGHT)
        // The phone comes down onto the books, then the microphone is shown.
        val land = GuideMotion.segment(phase, 0f, 0.3f)
        val y = earY - (1f - land) * height * 0.5f
        phone(cv, cx, y, ph, micTop = true)
        val arrow = GuideMotion.segment(phase, 0.3f, 0.45f)
        if (arrow > 0f) micArrow(cv, cx, y - ph / 2 - px(4f), height * 0.13f, arrow)
        // The person steps away and stays still.
        val away = GuideMotion.segment(phase, 0.5f, 0.8f)
        person(cv, width * (0.64f + 0.24f * away), floor, height * 0.42f, c(R.color.js_text2))
    }

    /** Placing the phone in a car: where the driver's head is, at ear height, microphone to the ceiling. */
    private fun drawPlacementCar(cv: Canvas, phase: Float) {
        val seatX = width * 0.58f
        val cushionY = height * 0.8f
        val col = c(R.color.js_text2)
        // Seat seen from the side (facing left): cushion, backrest, headrest.
        rect.set(seatX - width * 0.2f, cushionY - height * 0.07f, seatX + width * 0.04f, cushionY + height * 0.03f)
        fill(c(R.color.js_surface2)); cv.drawRoundRect(rect, px(8f), px(8f), p)
        stroke(col); cv.drawRoundRect(rect, px(8f), px(8f), p)
        path.reset()
        path.moveTo(seatX - width * 0.01f, cushionY - height * 0.06f)
        path.lineTo(seatX + width * 0.08f, height * 0.38f)
        path.lineTo(seatX + width * 0.15f, height * 0.38f)
        path.lineTo(seatX + width * 0.07f, cushionY - height * 0.04f)
        path.close()
        fill(c(R.color.js_surface2)); cv.drawPath(path, p)
        stroke(col); cv.drawPath(path, p)
        rect.set(seatX + width * 0.07f, height * 0.2f, seatX + width * 0.17f, height * 0.36f)
        fill(c(R.color.js_surface2)); cv.drawRoundRect(rect, px(6f), px(6f), p)
        stroke(col); cv.drawRoundRect(rect, px(6f), px(6f), p)
        // Cabin: roof, windscreen, dashboard, steering wheel on its column.
        stroke(alpha(col, 0.6f), 2f)
        cv.drawLine(width * 0.22f, height * 0.06f, width * 0.94f, height * 0.06f, p)
        cv.drawLine(width * 0.22f, height * 0.06f, width * 0.04f, height * 0.44f, p)
        stroke(col, 2.5f)
        cv.drawLine(width * 0.04f, height * 0.44f, width * 0.2f, height * 0.44f, p)
        cv.drawLine(width * 0.14f, height * 0.46f, width * 0.27f, height * 0.56f, p)
        rect.set(width * 0.25f, height * 0.42f, width * 0.3f, height * 0.7f)
        cv.drawOval(rect, p)
        // Where the driver's head is: ghost outline, then the phone takes its place.
        val headX = seatX + width * 0.02f
        val headY = height * 0.3f
        val ph = height * 0.28f
        val ghost = 1f - GuideMotion.segment(phase, 0.2f, 0.45f)
        stroke(alpha(c(R.color.js_text2), 0.7f * ghost), 1.5f); p.pathEffect = dash
        cv.drawCircle(headX, headY, height * 0.1f, p)
        if (ghost > 0.3f) caption(cv, R.string.guide_label_head, headX, headY + height * 0.17f, alpha(c(R.color.js_text2), ghost))
        val land = GuideMotion.segment(phase, 0.2f, 0.45f)
        if (land > 0f) {
            val y = headY - (1f - land) * height * 0.3f
            phone(cv, headX, y, ph, micTop = true)
            val arrow = GuideMotion.segment(phase, 0.45f, 0.6f)
            if (arrow > 0f) micArrow(cv, headX, y - ph / 2 - px(4f), height * 0.07f, arrow)
        }
    }

    /** Level check: the speaker plays a 1 kHz tone, the gauge must stay in the good zone. */
    private fun drawLevel(cv: Canvas, phase: Float) {
        val cy = height * 0.4f
        val h = height * 0.5f
        val sx = width * 0.22f
        val phx = width * 0.76f
        speaker(cv, sx, cy, h)
        phone(cv, phx, cy, h * 0.9f, micTop = true)
        // Pure tone between them, moving.
        path.reset()
        val x0 = sx + h * 0.36f
        val x1 = phx - h * 0.32f
        val amp = height * 0.05f
        val n = 80
        for (i in 0..n) {
            val x = x0 + (x1 - x0) * i / n
            val y = cy + amp * sin((i / 16f - phase * 2f) * 2 * PI).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        stroke(c(R.color.js_accent), 2f); cv.drawPath(path, p)
        // Gauge: too low, good, too high.
        val gy = height * 0.85f
        val gl = width * 0.12f
        val gr = width * 0.88f
        val gh = px(14f)
        val okFrom = gl + (gr - gl) * 0.55f
        val okTo = gl + (gr - gl) * 0.8f
        fill(c(R.color.js_surface2)); cv.drawRect(gl, gy - gh / 2, gr, gy + gh / 2, p)
        fill(c(R.color.js_ok_soft)); cv.drawRect(okFrom, gy - gh / 2, okTo, gy + gh / 2, p)
        fill(c(R.color.js_warn_soft)); cv.drawRect(okTo, gy - gh / 2, gr, gy + gh / 2, p)
        val level = GuideMotion.smooth(phase * 2.5f) * 0.66f + 0.02f * sin(phase * 12 * PI).toFloat()
        val lx = gl + (gr - gl) * level
        fill(c(if (lx in okFrom..okTo) R.color.js_ok else R.color.js_text2))
        cv.drawRect(gl, gy - gh / 4, lx, gy + gh / 4, p)
        stroke(c(R.color.js_divider), 1f); cv.drawRect(gl, gy - gh / 2, gr, gy + gh / 2, p)
        caption(cv, R.string.guide_label_good_level, (okFrom + okTo) / 2, gy - gh, c(R.color.js_ok))
    }

    /** Phone (seen from above) moved from point to point, with the countdown ring while it waits. */
    private fun tour(cv: Canvas, pts: List<Pair<Float, Float>>, phase: Float) {
        val step = GuideMotion.tour(phase, pts.size)
        val dot = px(7f)
        p.textSize = px(10f)
        for (i in pts.indices) {
            val (x, y) = pts[i]
            val done = i < step.index
            fill(c(if (done) R.color.js_accent else R.color.js_surface)); cv.drawCircle(x, y, dot, p)
            stroke(c(R.color.js_accent), 1.5f); cv.drawCircle(x, y, dot, p)
            fill(c(if (done) R.color.js_on_accent else R.color.js_accent))
            p.textAlign = Paint.Align.CENTER
            cv.drawText((i + 1).toString(), x, y + p.textSize * 0.35f, p)
        }
        val (ax, ay) = pts[step.index]
        val (bx, by) = pts[(step.index + 1) % pts.size]
        val m = GuideMotion.smooth(step.move)
        val x = ax + (bx - ax) * m
        val y = ay + (by - ay) * m
        val w = px(18f)
        val h = px(32f)
        rect.set(x - w / 2, y - h / 2, x + w / 2, y + h / 2)
        fill(c(R.color.js_surface)); cv.drawRoundRect(rect, px(4f), px(4f), p)
        stroke(c(R.color.js_text), 2f); cv.drawRoundRect(rect, px(4f), px(4f), p)
        if (step.move == 0f) {
            // Countdown, then the sweeps: a ring that closes.
            stroke(c(R.color.js_accent), 2.5f)
            val r = h * 0.85f
            rect.set(x - r, y - r, x + r, y + r)
            cv.drawArc(rect, -90f, 360f * step.dwell, false, p)
        }
    }

    /** Points in a room: the phone goes from point to point around the listening position. */
    private fun drawPointsRoom(cv: Canvas, phase: Float) {
        val s = min(width.toFloat(), height * 1.5f)
        val room = RectF(width / 2f - s * 0.42f, height * 0.04f, width / 2f + s * 0.42f, height * 0.96f)
        fill(c(R.color.js_surface)); cv.drawRoundRect(room, px(8f), px(8f), p)
        stroke(c(R.color.js_outline)); cv.drawRoundRect(room, px(8f), px(8f), p)
        val sh = room.height() * 0.2f
        for (x in listOf(room.left + room.width() * 0.2f, room.right - room.width() * 0.2f)) speaker(cv, x, room.top + sh * 0.7f, sh)
        val cx = room.centerX()
        val cy = room.top + room.height() * 0.64f
        val rx = room.width() * 0.2f
        val ry = room.height() * 0.2f
        val pts = mutableListOf(cx to cy)
        for (k in 0 until 6) {
            val ang = -PI / 2 + k * 2 * PI / 6
            pts += (cx + (rx * cos(ang)).toFloat()) to (cy + (ry * sin(ang)).toFloat())
        }
        tour(cv, pts, phase)
    }

    /** Points in a car (seen from above): driver's seat, then passenger's seat. */
    private fun drawPointsCar(cv: Canvas, phase: Float) {
        val bw = min(width * 0.5f, height * 0.75f)
        val body = RectF(width / 2f - bw / 2, height * 0.02f, width / 2f + bw / 2, height * 0.98f)
        fill(c(R.color.js_surface)); cv.drawRoundRect(body, bw * 0.25f, bw * 0.25f, p)
        stroke(c(R.color.js_outline)); cv.drawRoundRect(body, bw * 0.25f, bw * 0.25f, p)
        // Windscreen and dashboard at the front (top).
        val dashY = body.top + body.height() * 0.22f
        cv.drawLine(body.left + bw * 0.1f, dashY, body.right - bw * 0.1f, dashY, p)
        val seatW = bw * 0.32f
        val seatTop = body.top + body.height() * 0.42f
        val seatXs = floatArrayOf(body.centerX() - bw * 0.21f, body.centerX() + bw * 0.21f)
        for (sx in seatXs) {
            rect.set(sx - seatW / 2, seatTop, sx + seatW / 2, seatTop + body.height() * 0.24f)
            fill(c(R.color.js_surface2)); cv.drawRoundRect(rect, px(6f), px(6f), p)
            stroke(c(R.color.js_text2), 1.5f); cv.drawRoundRect(rect, px(6f), px(6f), p)
        }
        // Steering wheel in front of the driver (left).
        stroke(c(R.color.js_text2), 2f)
        rect.set(seatXs[0] - seatW * 0.35f, dashY + px(4f), seatXs[0] + seatW * 0.35f, dashY + px(14f))
        cv.drawOval(rect, p)
        val headY = seatTop + body.height() * 0.03f
        val pts = mutableListOf<Pair<Float, Float>>()
        for (sx in seatXs) {
            pts += sx to headY
            pts += (sx - seatW * 0.45f) to headY
            pts += (sx + seatW * 0.45f) to headY
        }
        tour(cv, pts, phase)
    }

    /** Import for headphones: the downloaded measurement comes into the phone, which corrects the headphones. */
    private fun drawImport(cv: Canvas, phase: Float) {
        val cy = height * 0.56f
        val hx = width * 0.22f
        val phx = width * 0.72f
        val ph = height * 0.6f
        val linked = GuideMotion.segment(phase, 0.75f, 0.85f)
        headphones(cv, hx, cy, min(width * 0.26f, height * 0.5f),
            if (linked > 0f) c(R.color.js_accent) else alpha(c(R.color.js_text2), 0.6f))
        val screen = phone(cv, phx, cy, ph)
        // The file arrives from AutoEq (top) into the phone.
        val srcX = width * 0.46f
        val srcY = height * 0.12f
        caption(cv, R.string.guide_label_autoeq, srcX, srcY - px(2f), c(R.color.js_accent))
        val travel = GuideMotion.segment(phase, 0.1f, 0.45f)
        if (travel < 1f) {
            val fx = srcX + (phx - srcX) * travel
            val fy = srcY + height * 0.1f + (cy - srcY - height * 0.1f) * travel
            file(cv, fx, fy, height * 0.16f * (1f - 0.4f * travel), c(R.color.js_accent))
        }
        // Then the correction is computed and applied.
        val progress = GuideMotion.segment(phase, 0.45f, 0.75f)
        if (travel >= 1f) curveGlyph(cv, screen, progress, c(R.color.js_accent))
        if (linked > 0f) {
            stroke(alpha(c(R.color.js_accent), linked), 2f); p.pathEffect = dash
            cv.drawLine(phx - ph * 0.3f, cy, hx + width * 0.14f, cy, p)
        }
    }

    /** Backup: the profiles go out to a file (export) and come back from it (import). */
    private fun drawBackup(cv: Canvas, phase: Float) {
        val cy = height * 0.5f
        val phx = width * 0.28f
        val fx = width * 0.74f
        val ph = height * 0.62f
        phone(cv, phx, cy, ph)
        // Folder.
        val fw = min(width * 0.24f, height * 0.5f)
        val fh = fw * 0.72f
        path.reset()
        path.moveTo(fx - fw / 2, cy - fh / 2)
        path.lineTo(fx - fw * 0.1f, cy - fh / 2)
        path.lineTo(fx, cy - fh * 0.36f)
        path.lineTo(fx + fw / 2, cy - fh * 0.36f)
        path.lineTo(fx + fw / 2, cy + fh / 2)
        path.lineTo(fx - fw / 2, cy + fh / 2)
        path.close()
        fill(c(R.color.js_accent_soft)); cv.drawPath(path, p)
        stroke(c(R.color.js_accent), 2f); cv.drawPath(path, p)
        // Out (export) then back (import).
        val out = GuideMotion.segment(phase, 0.05f, 0.4f)
        val back = GuideMotion.segment(phase, 0.55f, 0.9f)
        val a = phx + ph * 0.32f
        val b = fx - fw * 0.6f
        val t = if (phase < 0.5f) out else 1f - back
        val x = a + (b - a) * t
        // Path between them, under the file.
        stroke(alpha(c(R.color.js_text2), 0.6f), 1.5f); p.pathEffect = dash
        cv.drawLine(a, cy, b, cy, p)
        val active = (phase in 0.05f..0.4f) || (phase in 0.55f..0.9f)
        if (active) file(cv, x, cy, height * 0.2f, c(R.color.js_accent))
    }
}
