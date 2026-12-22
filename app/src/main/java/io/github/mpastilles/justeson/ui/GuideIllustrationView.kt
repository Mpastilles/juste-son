// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import io.github.mpastilles.justeson.R
import io.github.mpastilles.justeson.flow.MeasurePlan
import io.github.mpastilles.justeson.flow.PointSlot
import io.github.mpastilles.justeson.measure.MeasureMode
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * Animated diagrams of the guides (one per page), drawn in code with the palette of the theme (D31), in the style of
 * the measurement points ([RoomScene], [CarScene]): luminous lines in the colours of the level meter.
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
        PROFILES(R.string.guide_illus_profiles), CURVES(R.string.guide_illus_curves), TUNE(R.string.guide_illus_tune),
        TARGET(R.string.guide_illus_target), FILTERS(R.string.guide_illus_filters),
        VERIFY(R.string.guide_illus_verify),
        HP_CURVES(R.string.guide_illus_hp_curves), HP_TARGET(R.string.guide_illus_hp_target),
        HP_READY(R.string.guide_illus_hp_ready), HP_SAVE(R.string.guide_illus_hp_save),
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

    private val low = c(R.color.js_scene_low)
    private val mid = c(R.color.js_scene_mid)
    private val high = c(R.color.js_scene_high)
    /** Same halo as [ScenePainter]: lighter on a light background, where it would look like a stain. */
    private val glow = if (Color.luminance(c(R.color.js_surface)) > 0.5f) 0.66f else 1.2f
    private val room by lazy { RoomScene(context) }
    private val carAbove by lazy { CarScene(context) }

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
            Scene.DEVICES -> drawDevices(canvas, ph(7500, 0.1f))
            Scene.PRIVACY -> drawPrivacy(canvas, ph(3000, 0.25f))
            Scene.PLACEMENT_ROOM -> drawPlacementRoom(canvas, ph(6000, 0.9f))
            Scene.PLACEMENT_CAR -> drawPlacementCar(canvas, ph(6000, 0.9f))
            Scene.LEVEL -> drawLevel(canvas, ph(4000, 0.7f))
            Scene.POINTS_ROOM -> drawPointsRoom(canvas, ph(10_500, 0.3f))
            Scene.POINTS_CAR -> drawPointsCar(canvas, ph(9000, 0.3f))
            Scene.IMPORT -> drawImport(canvas, ph(6000, 0.9f))
            Scene.BACKUP -> drawBackup(canvas, ph(6000, 0.35f))
            Scene.PROFILES -> drawProfiles(canvas, ph(7000, 0.5f))
            Scene.CURVES -> drawCurves(canvas, ph(8000, 0.95f))
            Scene.TUNE -> drawTune(canvas, ph(7000, 0.45f))
            Scene.TARGET -> drawTarget(canvas, ph(9000, 0.1f))
            Scene.FILTERS -> drawFilters(canvas, ph(9000, 0.5f))
            Scene.VERIFY -> drawVerify(canvas, ph(7000, 0.95f))
            Scene.HP_CURVES -> drawHeadphoneCurves(canvas, ph(8000, 0.95f))
            Scene.HP_TARGET -> drawHeadphoneTarget(canvas, ph(7000, 0.4f))
            Scene.HP_READY -> drawHeadphoneReady(canvas, ph(6000, 0.9f))
            Scene.HP_SAVE -> drawHeadphoneSave(canvas, ph(7000, 0.95f))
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
        p.shader = null
        p.color = color
    }

    private fun fill(color: Int) {
        p.style = Paint.Style.FILL
        p.pathEffect = null
        p.shader = null
        p.color = color
    }

    /** Colours of the level meter between two abscissas; [from] and [to] replace them for a drawing with its own colour. */
    private fun tint(x0: Float, x1: Float, from: Int = low, to: Int = high): Shader =
        if (from == low && to == high) LinearGradient(x0, 0f, x1, 0f, intArrayOf(low, mid, high), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        else LinearGradient(x0, 0f, x1, 0f, from, to, Shader.TileMode.CLAMP)

    /** Luminous line along [path], of opacity [a]: two wide faint strokes, then the bright one. */
    private fun neon(cv: Canvas, shader: Shader, widthDp: Float = 2f, a: Float = 1f) {
        for ((extra, opacity) in HALO) glowStroke(cv, shader, widthDp + extra, a * opacity * glow)
        glowStroke(cv, shader, widthDp, a)
    }

    private fun glowStroke(cv: Canvas, shader: Shader, widthDp: Float, a: Float) {
        stroke(alpha(Color.BLACK, a), widthDp)
        p.shader = shader
        cv.drawPath(path, p)
        p.shader = null
    }

    private fun roundRectPath(r: RectF, radius: Float) {
        path.reset()
        path.addRoundRect(r, radius, radius, Path.Direction.CW)
    }

    private fun linePath(x0: Float, y0: Float, x1: Float, y1: Float) {
        path.reset()
        path.moveTo(x0, y0)
        path.lineTo(x1, y1)
    }

    /** Sound waves going right from (x, y): [count] arcs up to the radius [reach], starting at [from]. */
    private fun waves(cv: Canvas, x: Float, y: Float, from: Float, reach: Float, phase: Float, count: Int, halfAngle: Float) {
        val colours = tint(x + from, x + reach)
        for ((r, a) in GuideMotion.ripples(phase, count)) {
            val rad = from + r * (reach - from)
            path.reset()
            path.addArc(x - rad, y - rad, x + rad, y + rad, -halfAngle, 2 * halfAngle)
            neon(cv, colours, 2.2f, a)
        }
    }

    /**
     * Phone of height [h] centred on (cx, cy); returns its screen rectangle. [micTop]: upside down, the
     * microphone (bottom edge of the phone) towards the ceiling, as the measurement asks.
     */
    private fun phone(cv: Canvas, cx: Float, cy: Float, h: Float, micTop: Boolean = false): RectF {
        val w = h * 0.52f
        rect.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
        fill(c(R.color.js_surface)); cv.drawRoundRect(rect, w * 0.16f, w * 0.16f, p)
        roundRectPath(rect, w * 0.16f)
        neon(cv, tint(rect.left, rect.right))
        fill(c(if (micTop) R.color.js_accent else R.color.js_text2))
        if (micTop) {
            cv.drawCircle(cx, rect.top + w * 0.1f, px(3f), p)
            return RectF(rect.left + w * 0.12f, rect.top + w * 0.25f, rect.right - w * 0.12f, rect.bottom - w * 0.2f)
        }
        // Microphone at the bottom edge.
        cv.drawCircle(cx, rect.bottom - w * 0.1f, px(2f), p)
        return RectF(rect.left + w * 0.12f, rect.top + w * 0.2f, rect.right - w * 0.12f, rect.bottom - w * 0.25f)
    }

    /** Speaker of the logo, of height [h], centred on (cx, cy): cabinet in the colours [from] and [to], white cones. */
    private fun speaker(cv: Canvas, cx: Float, cy: Float, h: Float, from: Int = low, to: Int = mid, a: Float = 1f) {
        val w = h * 0.7f
        rect.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
        val colours = LinearGradient(rect.left, rect.top, rect.right, rect.bottom, from, to, Shader.TileMode.CLAMP)
        roundRectPath(rect, w * 0.14f)
        neon(cv, colours, 2f, a)
        fill(alpha(Color.BLACK, a))
        p.shader = colours
        cv.drawPath(path, p)
        fun disc(y: Float, radius: Float, res: Int) { fill(alpha(c(res), a)); cv.drawCircle(cx, y, radius * w, p) }
        disc(cy - h * 0.3f, 0.155f, R.color.js_scene_box)
        disc(cy - h * 0.3f, 0.086f, R.color.js_scene_cone)
        disc(cy + h * 0.13f, 0.39f, R.color.js_scene_box)
        disc(cy + h * 0.13f, 0.31f, R.color.js_scene_cone)
        disc(cy + h * 0.13f, 0.11f, R.color.js_scene_edge)
    }

    /** Car seen from the side, width [w], bottom of the wheels at [baseY]. */
    private fun car(cv: Canvas, cx: Float, baseY: Float, w: Float, from: Int, to: Int, a: Float) {
        val colours = tint(cx - w / 2, cx + w / 2, from, to)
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
        neon(cv, colours, 2f, a)
        fill(c(R.color.js_surface))
        cv.drawCircle(cx - w * 0.28f, body, r, p); cv.drawCircle(cx + w * 0.28f, body, r, p)
        path.reset()
        path.addCircle(cx - w * 0.28f, body, r, Path.Direction.CW)
        path.addCircle(cx + w * 0.28f, body, r, Path.Direction.CW)
        neon(cv, colours, 2f, a)
    }

    /** Headphones of size [s] centred on (cx, cy): grey, coloured from [from] to [to] as [on] goes from 0 to 1. */
    private fun headphones(cv: Canvas, cx: Float, cy: Float, s: Float, from: Int = low, to: Int = high, on: Float = 1f, a: Float = 1f) {
        val off = c(R.color.js_text2)
        val left = if (on >= 1f) from else mixColor(off, from, on)
        val right = if (on >= 1f) to else mixColor(off, to, on)
        rect.set(cx - s * 0.4f, cy - s * 0.5f, cx + s * 0.4f, cy + s * 0.3f)
        path.reset()
        path.addArc(rect, 180f, 180f)
        neon(cv, tint(rect.left, rect.right, left, right), 3.5f, a)
        for ((side, color) in listOf(-1f to left, 1f to right)) {
            val x = cx + side * s * 0.4f
            rect.set(x - s * 0.11f, cy - s * 0.05f, x + s * 0.11f, cy + s * 0.32f)
            fill(alpha(color, a)); cv.drawRoundRect(rect, s * 0.07f, s * 0.07f, p)
        }
    }

    /** Small curve glyph (a profile) in [box], flattened as [progress] goes to 1: luminous, or in the plain [color] of its legend. */
    private fun curveGlyph(cv: Canvas, box: RectF, progress: Float, color: Int? = null) {
        path.reset()
        val n = 40
        for (i in 0..n) {
            val x = i.toDouble() / n
            val db = GuideMotion.correctedDb(x, progress)
            val gx = box.left + box.width() * i / n
            val gy = box.centerY() - (db / 12.0).toFloat() * box.height() / 2
            if (i == 0) path.moveTo(gx, gy) else path.lineTo(gx, gy)
        }
        if (color == null) neon(cv, tint(box.left, box.right), 2.4f)
        else { stroke(color, 2f); cv.drawPath(path, p) }
    }

    // ---------------------------------------------------------------- pages

    /** 0. The app: the speaker plays, the phone listens and corrects. */
    private fun drawApp(cv: Canvas, phase: Float) {
        val h = height * 0.62f
        val sx = width * 0.28f
        val phoneX = width * 0.72f
        val cy = height / 2f
        // Waves from the speaker towards the phone.
        waves(cv, sx, cy, h * 0.33f, phoneX - sx - h * 0.2f, phase, 3, 35f)
        speaker(cv, sx, cy, h * 0.82f)
        val screen = phone(cv, phoneX, cy, h)
        // On the phone: the measured curve becomes flat, in a loop.
        val progress = GuideMotion.correctionProgress(phase * 0.5f + 0.25f)
        curveGlyph(cv, screen, progress)
    }

    /** Room of the measurement points ([RoomScene]) filling the view; returns the points, at their real places. */
    private fun roomPoints(cv: Canvas): List<Pair<Float, Float>> {
        val u = min(width.toFloat(), height / (RoomScene.BOTTOM - RoomScene.TOP))
        val cx = width / 2f
        val cy = (height - (RoomScene.TOP + RoomScene.BOTTOM) * u) / 2f
        room.draw(cv, cx, cy, u, min(width / (2 * u), 0.62f), RoomScene.TOP, RoomScene.BOTTOM)
        val slots = MeasurePlan.slots(MeasureMode.ROOM, MeasurePlan.ROOM_DEFAULT_POINTS)
        val k = u * RoomScene.HALF_METRE / slots.maxOf { it.x }
        return slots.map { s: PointSlot -> (cx + s.x * k) to (cy - s.y * k) }
    }

    /** 1. The measurement: guided points around the listening position. */
    private fun drawMeasure(cv: Canvas, phase: Float) {
        val pts = roomPoints(cv)
        val shown = GuideMotion.visiblePoints(phase, pts.size)
        val active = shown - 1
        val (ax, ay) = pts[active]
        val dot = px(9f)
        for (i in 0 until shown) {
            val (x, y) = pts[i]
            fill(c(R.color.js_bg)); cv.drawCircle(x, y, dot + px(2f), p)
            p.textAlign = Paint.Align.CENTER
            p.textSize = px(11f)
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
            if (progress > 0f) neon(cv, tint(plot.left, plot.right, color, color), w)
            else { stroke(color, w); cv.drawPath(path, p) }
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

    /**
     * 3. One profile per device, applied on connection. Each device keeps its own equaliser on show (sliders in
     * different positions, and its own colour); the phone takes the one of the connected device.
     */
    private fun drawDevices(cv: Canvas, phase: Float) {
        val n = GuideMotion.DEVICE_SLIDERS.size
        val active = GuideMotion.activeIndex(phase, n)
        val colors = intArrayOf(c(R.color.js_accent), c(R.color.js_meter_blue), c(R.color.js_accent_expert))
        val xs = floatArrayOf(width * 0.2f, width * 0.5f, width * 0.8f)
        val size = min(width * 0.18f, height * 0.25f)
        val topY = height * 0.16f
        val panelW = min(width * 0.23f, height * 0.36f)
        val panelTop = height * 0.33f
        val panelBottom = height * 0.52f
        val phoneH = height * 0.4f
        val phoneY = height * 0.79f
        // Link (Bluetooth) from the phone to the active device.
        stroke(colors[active], 2f); p.pathEffect = dash
        cv.drawLine(width / 2f, phoneY - phoneH / 2, xs[active], panelBottom, p)
        for (i in 0 until n) {
            val a = if (i == active) 1f else 0.5f
            val col = alpha(colors[i], a)
            when (i) {
                0 -> speaker(cv, xs[i], topY, size, colors[i], colors[i], a)
                1 -> car(cv, xs[i], topY + size * 0.4f, size * 1.3f, colors[i], colors[i], a)
                else -> headphones(cv, xs[i], topY + size * 0.05f, size, colors[i], colors[i], a = a)
            }
            rect.set(xs[i] - panelW / 2, panelTop, xs[i] + panelW / 2, panelBottom)
            fill(c(R.color.js_surface)); cv.drawRoundRect(rect, px(6f), px(6f), p)
            stroke(if (i == active) col else c(R.color.js_divider), if (i == active) 2f else 1f); cv.drawRoundRect(rect, px(6f), px(6f), p)
            val box = RectF(rect).apply { inset(px(8f), px(8f)) }
            sliders(cv, box, GuideMotion.DEVICE_SLIDERS[i], col)
        }
        // On the phone: the sliders move from the previous device's setting to the connected one's.
        val screen = phone(cv, width / 2f, phoneY, phoneH)
        val move = if (animated) GuideMotion.smooth(((phase * n) % 1f) * 3f) else 1f
        val before = (active + n - 1) % n
        sliders(cv, screen, GuideMotion.mix(GuideMotion.DEVICE_SLIDERS[before], GuideMotion.DEVICE_SLIDERS[active], move),
            mixColor(colors[before], colors[active], move))
    }

    /** Equaliser sliders in [box]: one per value, 0 (bottom) to 1 (top). */
    private fun sliders(cv: Canvas, box: RectF, values: FloatArray, color: Int) {
        val step = box.width() / values.size
        val knobW = min(step * 0.7f, px(12f))
        values.forEachIndexed { i, v ->
            val x = box.left + step * (i + 0.5f)
            stroke(alpha(c(R.color.js_text2), 0.35f), 1.5f)
            cv.drawLine(x, box.top, x, box.bottom, p)
            val y = box.bottom - v * box.height()
            fill(color)
            cv.drawRoundRect(x - knobW / 2, y - px(2.5f), x + knobW / 2, y + px(2.5f), px(2.5f), px(2.5f), p)
        }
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
        val colours = tint(cx - sw / 2, cx + sw / 2)
        fill(c(R.color.js_accent_soft)); cv.drawPath(path, p)
        neon(cv, colours, 2.2f)
        path.reset()
        path.moveTo(cx - sw * 0.2f, top + sh * 0.5f)
        path.lineTo(cx - sw * 0.03f, top + sh * 0.66f)
        path.lineTo(cx + sw * 0.22f, top + sh * 0.36f)
        neon(cv, colours, 3f)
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
        linePath(x, y, x, y - len)
        path.moveTo(x - len * 0.22f, y - len * 0.75f)
        path.lineTo(x, y - len)
        path.lineTo(x + len * 0.22f, y - len * 0.75f)
        neon(cv, tint(x - len, x + len, c(R.color.js_accent), c(R.color.js_accent)), 2.5f, a)
        caption(cv, R.string.guide_label_mic, x + len * 0.35f, y - len * 0.45f, alpha(c(R.color.js_accent), a), Paint.Align.LEFT)
    }

    /** Small person standing, feet at [baseY], height [h]. */
    private fun person(cv: Canvas, cx: Float, baseY: Float, h: Float) {
        val head = h * 0.12f
        path.reset()
        path.addCircle(cx, baseY - h + head, head, Path.Direction.CW)
        path.moveTo(cx, baseY - h + 2 * head)
        path.lineTo(cx, baseY - h * 0.45f)
        path.moveTo(cx - h * 0.15f, baseY)
        path.lineTo(cx, baseY - h * 0.45f)
        path.lineTo(cx + h * 0.15f, baseY)
        path.moveTo(cx - h * 0.18f, baseY - h * 0.55f)
        path.lineTo(cx, baseY - h * 0.75f)
        path.lineTo(cx + h * 0.18f, baseY - h * 0.55f)
        neon(cv, tint(cx - h * 0.18f, cx + h * 0.18f), 2.8f)
    }

    /** Text file icon of height [h] centred on (cx, cy). */
    private fun file(cv: Canvas, cx: Float, cy: Float, h: Float) {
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
        for (k in 1..3) {
            val y = cy - h / 2 + fold + k * h * 0.17f
            path.moveTo(cx - w * 0.3f, y)
            path.lineTo(cx + w * 0.3f, y)
        }
        neon(cv, tint(cx - w / 2, cx + w / 2))
    }

    /** Placing the phone in a room: on books on a table, at ear height, microphone to the ceiling. */
    private fun drawPlacementRoom(cv: Canvas, phase: Float) {
        val floor = height * 0.95f
        val earY = height * 0.36f
        val ph = height * 0.3f
        val cx = width * 0.4f
        // Table, then books up to the phone.
        val tableY = height * 0.7f
        linePath(cx - width * 0.16f, tableY, cx + width * 0.16f, tableY)
        path.moveTo(cx - width * 0.13f, tableY); path.lineTo(cx - width * 0.13f, floor)
        path.moveTo(cx + width * 0.13f, tableY); path.lineTo(cx + width * 0.13f, floor)
        neon(cv, tint(cx - width * 0.16f, cx + width * 0.16f), 2.5f)
        stroke(c(R.color.js_divider), 1.5f)
        cv.drawLine(0f, floor, width.toFloat(), floor, p)
        val booksTop = earY + ph / 2
        val n = 3
        val bh = (tableY - booksTop) / n
        val widths = floatArrayOf(0.13f, 0.11f, 0.12f)
        val covers = intArrayOf(high, mid, low)
        for (k in 0 until n) {
            val bw = width * widths[k]
            rect.set(cx - bw / 2 + (k - 1) * px(3f), tableY - (k + 1) * bh, cx + bw / 2 + (k - 1) * px(3f), tableY - k * bh)
            rect.inset(0f, px(1f))
            fill(covers[k]); cv.drawRoundRect(rect, px(2.5f), px(2.5f), p)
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
        person(cv, width * (0.64f + 0.24f * away), floor, height * 0.42f)
    }

    /** Placing the phone in a car: where the driver's head is, at ear height, microphone to the ceiling. */
    private fun drawPlacementCar(cv: Canvas, phase: Float) {
        val seatX = width * 0.58f
        val cushionY = height * 0.8f
        val colours = tint(width * 0.04f, width * 0.78f)
        // Seat seen from the side (facing left): cushion, backrest, headrest.
        rect.set(seatX - width * 0.2f, cushionY - height * 0.07f, seatX + width * 0.04f, cushionY + height * 0.03f)
        roundRectPath(rect, px(8f))
        neon(cv, colours)
        path.reset()
        path.moveTo(seatX - width * 0.01f, cushionY - height * 0.06f)
        path.lineTo(seatX + width * 0.08f, height * 0.38f)
        path.lineTo(seatX + width * 0.15f, height * 0.38f)
        path.lineTo(seatX + width * 0.07f, cushionY - height * 0.04f)
        path.close()
        fill(c(R.color.js_bg)); cv.drawPath(path, p)
        neon(cv, colours)
        rect.set(seatX + width * 0.07f, height * 0.2f, seatX + width * 0.17f, height * 0.36f)
        roundRectPath(rect, px(6f))
        neon(cv, colours)
        // Cabin: roof, windscreen, dashboard, steering wheel on its column.
        path.reset()
        path.moveTo(width * 0.94f, height * 0.06f)
        path.lineTo(width * 0.22f, height * 0.06f)
        path.lineTo(width * 0.04f, height * 0.44f)
        path.lineTo(width * 0.2f, height * 0.44f)
        neon(cv, colours, 2.2f)
        linePath(width * 0.14f, height * 0.46f, width * 0.27f, height * 0.56f)
        path.addOval(width * 0.25f, height * 0.42f, width * 0.3f, height * 0.7f, Path.Direction.CW)
        neon(cv, colours, 2.2f)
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
        neon(cv, tint(x0, x1), 2.4f)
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
    private fun tour(cv: Canvas, pts: List<Pair<Float, Float>>, phase: Float, dot: Float) {
        val step = GuideMotion.tour(phase, pts.size)
        for (i in pts.indices) {
            val (x, y) = pts[i]
            val done = i < step.index
            p.textSize = dot * 1.3f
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
        fill(c(R.color.js_text)); cv.drawRoundRect(rect, px(4f), px(4f), p)
        rect.inset(px(2f), px(2f))
        fill(c(R.color.js_surface)); cv.drawRoundRect(rect, px(2.5f), px(2.5f), p)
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
        tour(cv, roomPoints(cv), phase, px(9f))
    }

    /** Points in a car (seen from above): driver's seat, then passenger's seat. */
    private fun drawPointsCar(cv: Canvas, phase: Float) {
        // The front half of the car only: larger, the rear plays no part here.
        val bottom = 0.2f
        val u = min(width.toFloat(), height / (bottom - CarScene.TOP))
        val cx = width / 2f
        val cy = -CarScene.TOP * u + (height - (bottom - CarScene.TOP) * u) / 2f
        carAbove.draw(cv, cx, cy, u, min(width / (2 * u), 0.62f), CarScene.TOP, bottom)
        val pts = MeasurePlan.slots(MeasureMode.CAR, 0).map { (cx + it.x * u * CarScene.POINT_SCALE) to cy }
        tour(cv, pts, phase, min(px(9f), u * 0.033f))
    }

    /** Import for headphones: the downloaded measurement comes into the phone, which corrects the headphones. */
    private fun drawImport(cv: Canvas, phase: Float) {
        val cy = height * 0.56f
        val hx = width * 0.22f
        val phx = width * 0.72f
        val ph = height * 0.6f
        val linked = GuideMotion.segment(phase, 0.75f, 0.85f)
        headphones(cv, hx, cy, min(width * 0.26f, height * 0.5f), on = linked, a = 0.6f + 0.4f * linked)
        val screen = phone(cv, phx, cy, ph)
        // The file arrives from AutoEq (top) into the phone.
        val srcX = width * 0.46f
        val srcY = height * 0.12f
        caption(cv, R.string.guide_label_autoeq, srcX, srcY - px(2f), c(R.color.js_accent))
        val travel = GuideMotion.segment(phase, 0.1f, 0.45f)
        if (travel < 1f) {
            val fx = srcX + (phx - srcX) * travel
            val fy = srcY + height * 0.1f + (cy - srcY - height * 0.1f) * travel
            file(cv, fx, fy, height * 0.16f * (1f - 0.4f * travel))
        }
        // Then the correction is computed and applied.
        val progress = GuideMotion.segment(phase, 0.45f, 0.75f)
        if (travel >= 1f) curveGlyph(cv, screen, progress)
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
        neon(cv, tint(fx - fw / 2, fx + fw / 2))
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
        if (active) file(cv, x, cy, height * 0.2f)
    }

    // ---------------------------------------------------------------- device and profile screens

    /** Device screen: the radio button chooses the active profile, "Open" shows its curves and settings. */
    private fun drawProfiles(cv: Canvas, phase: Float) {
        val select = GuideMotion.segment(phase, 0.08f, 0.22f)
        val tap = GuideMotion.segment(phase, 0.38f, 0.5f)
        val slide = GuideMotion.smooth(GuideMotion.segment(phase, 0.52f, 0.68f))
        val left = width * 0.08f
        val right = width * 0.92f
        val cardH = height * 0.4f
        val tops = listOf(height * 0.05f, height * 0.53f)
        var openX = 0f
        var openY = 0f
        tops.forEachIndexed { k, top ->
            rect.set(left, top, right, top + cardH)
            fill(c(R.color.js_surface)); cv.drawRoundRect(rect, px(10f), px(10f), p)
            stroke(c(R.color.js_divider), 1f); cv.drawRoundRect(rect, px(10f), px(10f), p)
            // Radio button: the first profile is active, then the second one is chosen.
            val on = if (k == 0) 1f - select else select
            val rx = left + px(18f)
            val ry = top + px(18f)
            stroke(c(R.color.js_text2), 2f); cv.drawCircle(rx, ry, px(8f), p)
            if (on > 0f) { fill(alpha(c(R.color.js_accent), on)); cv.drawCircle(rx, ry, px(5f), p) }
            // Name and date: grey bars.
            fill(c(R.color.js_text2)); cv.drawRoundRect(rx + px(16f), ry - px(4f), rx + width * 0.32f, ry + px(4f), px(4f), px(4f), p)
            fill(alpha(c(R.color.js_text2), 0.5f)); cv.drawRoundRect(rx + px(16f), ry + px(10f), rx + width * 0.22f, ry + px(15f), px(3f), px(3f), p)
            // Mini curve of the profile.
            val glyph = RectF(left + px(24f), top + cardH * 0.42f, right - px(24f), top + cardH * 0.7f)
            curveGlyph(cv, glyph, 0f, alpha(c(R.color.js_curve_before), 0.8f))
            curveGlyph(cv, glyph, 1f, c(R.color.js_curve_after))
            // Open / Rename / Delete.
            val labels = listOf(R.string.device_profile_open, R.string.device_profile_rename, R.string.device_profile_delete)
            labels.forEachIndexed { i, res ->
                val x = left + (right - left) * (1 + 2 * i) / 6f
                val y = top + cardH - px(10f)
                caption(cv, res, x, y, c(if (i == 2) R.color.js_error else R.color.js_accent))
                if (k == 1 && i == 0) { openX = x; openY = y - px(4f) }
            }
        }
        // The finger taps "Open" on the chosen profile.
        if (tap > 0f && slide < 1f) {
            fill(alpha(c(R.color.js_accent), 0.25f * (1f - tap)))
            cv.drawCircle(openX, openY, px(10f) + px(16f) * tap, p)
            fill(alpha(c(R.color.js_text), 0.5f)); cv.drawCircle(openX, openY, px(9f), p)
        }
        // The profile screen slides in: its curves.
        if (slide > 0f) {
            val x0 = width - (width * 0.92f) * slide
            rect.set(x0, height * 0.03f, x0 + width * 0.88f, height * 0.97f)
            fill(c(R.color.js_bg)); cv.drawRoundRect(rect, px(10f), px(10f), p)
            stroke(c(R.color.js_divider), 1f); cv.drawRoundRect(rect, px(10f), px(10f), p)
            val box = RectF(rect.left + px(14f), rect.top + px(30f), rect.right - px(14f), rect.bottom - px(14f))
            fill(c(R.color.js_surface)); cv.drawRoundRect(box, px(8f), px(8f), p)
            caption(cv, R.string.corr_title, rect.left + px(14f), rect.top + px(20f), c(R.color.js_text), Paint.Align.LEFT)
            curveGlyph(cv, box, 0f, c(R.color.js_curve_before))
            curveGlyph(cv, box, 1f, c(R.color.js_curve_after))
        }
    }

    /** Plot area of the chart diagrams, under a title row of [topDp] and above a legend of [legendDp]. */
    private fun plotBox(cv: Canvas, topDp: Float, legendDp: Float): RectF {
        val box = RectF(px(12f), px(topDp), width - px(12f), height - px(legendDp))
        fill(c(R.color.js_surface)); cv.drawRoundRect(box, px(8f), px(8f), p)
        return RectF(box.left + px(8f), box.top + px(8f), box.right - px(8f), box.bottom - px(8f))
    }

    /** Curve over the plot, x in 0..1 up to [upTo], y in dB on ±[spanDb]. */
    private fun plotCurve(cv: Canvas, plot: RectF, upTo: Float, spanDb: Double, color: Int, w: Float, effect: android.graphics.PathEffect?, db: (Double) -> Double) {
        if (upTo <= 0f) return
        path.reset()
        val n = 100
        val last = (n * upTo).toInt().coerceAtLeast(1)
        for (i in 0..last) {
            val x = i.toDouble() / n
            val gx = plot.left + (x * plot.width()).toFloat()
            val gy = plot.centerY() - (db(x) / spanDb).toFloat() * plot.height() / 2
            if (i == 0) path.moveTo(gx, gy) else path.lineTo(gx, gy)
        }
        // The solid curve (what is heard) glows; the others keep to their dashes.
        if (effect == null) neon(cv, tint(plot.left, plot.right, color, color), w)
        else { stroke(color, w); p.pathEffect = effect; cv.drawPath(path, p) }
        p.pathEffect = null
    }

    /** Legend on two columns, the [highlight] entry in the text colour; line samples in the style of each curve. */
    private fun legend2(cv: Canvas, items: List<Triple<Int, Int, android.graphics.PathEffect?>>, highlight: Int, top: Float) {
        p.textSize = px(12f)
        items.forEachIndexed { i, (color, res, effect) ->
            val x = if (i % 2 == 0) px(16f) else width / 2f + px(4f)
            val y = top + (i / 2) * px(20f) + px(10f)
            stroke(c(color), 2.5f); p.pathEffect = effect
            cv.drawLine(x, y, x + px(20f), y, p)
            p.pathEffect = null
            fill(if (i == highlight) c(R.color.js_text) else c(R.color.js_text2))
            p.textSize = px(12f); p.textAlign = Paint.Align.LEFT
            // A long name is reduced to stay in its column.
            val label = context.getString(res)
            p.textSize *= min(1f, (width / 2f - px(42f)) / p.measureText(label))
            cv.drawText(label, x + px(26f), y + px(4f), p)
        }
    }

    private val dotted = DashPathEffect(floatArrayOf(px(0.5f), px(5f)), 0f)
    private val dashDot = DashPathEffect(floatArrayOf(px(10f), px(4f), px(2f), px(4f)), 0f)

    /** Profile curves: measured, target, correction, expected result, drawn one after the other. */
    private fun drawCurves(cv: Canvas, phase: Float) {
        val plot = plotBox(cv, 8f, 52f)
        fill(c(R.color.js_chart_outband))
        cv.drawRect(plot.left, plot.top, plot.left + plot.width() * GuideMotion.BAND_LO.toFloat(), plot.bottom, p)
        cv.drawRect(plot.left + plot.width() * GuideMotion.BAND_HI.toFloat(), plot.top, plot.right, plot.bottom, p)
        val steps = (0 until 4).map { k -> GuideMotion.segment(phase, 0.04f + k * 0.2f, 0.2f + k * 0.2f) }
        plotCurve(cv, plot, steps[1], 12.0, c(R.color.js_curve_target), 2f, dotted) { 0.0 }
        plotCurve(cv, plot, steps[2], 12.0, c(R.color.js_curve_corr), 2f, dashDot) { x -> GuideMotion.correctedDb(x, 1f) - GuideMotion.roomDb(x) }
        plotCurve(cv, plot, steps[0], 12.0, c(R.color.js_curve_before), 2f, dash) { GuideMotion.roomDb(it) }
        plotCurve(cv, plot, steps[3], 12.0, c(R.color.js_curve_after), 3f, null) { GuideMotion.correctedDb(it, 1f) }
        val current = steps.indexOfLast { it > 0f }
        legend2(cv, listOf(
            Triple(R.color.js_curve_before, R.string.curve_average, dash),
            Triple(R.color.js_curve_target, R.string.curve_target, dotted),
            Triple(R.color.js_curve_corr, R.string.curve_correction, dashDot),
            Triple(R.color.js_curve_after, R.string.curve_predicted, null),
        ), current, height - px(46f))
    }

    /** Intensity slider, then the "before" button held: the curve follows. */
    private fun drawTune(cv: Canvas, phase: Float) {
        val intensity = GuideMotion.smooth(GuideMotion.segment(phase, 0.05f, 0.45f))
        val held = phase in 0.58f..0.82f
        // Slider.
        val sy = px(22f)
        val sx0 = px(24f)
        val sx1 = width - px(24f)
        stroke(c(R.color.js_divider), 4f); cv.drawLine(sx0, sy, sx1, sy, p)
        stroke(c(R.color.js_accent), 4f); cv.drawLine(sx0, sy, sx0 + (sx1 - sx0) * intensity, sy, p)
        fill(c(R.color.js_accent)); cv.drawCircle(sx0 + (sx1 - sx0) * intensity, sy, px(9f), p)
        fill(c(R.color.js_text)); p.textSize = px(13f); p.textAlign = Paint.Align.LEFT
        cv.drawText(context.getString(R.string.corr_intensity, Math.round(intensity * 100)), sx0, sy + px(26f), p)
        // Chart: what is heard.
        val plot = plotBox(cv, 56f, 62f)
        val shown = if (held) 0f else intensity
        plotCurve(cv, plot, 1f, 12.0, c(R.color.js_curve_target), 2f, dotted) { 0.0 }
        plotCurve(cv, plot, 1f, 12.0, c(if (held) R.color.js_curve_before else R.color.js_curve_after), 3f, if (held) dash else null) {
            GuideMotion.correctedDb(it, shown)
        }
        // The "hold to hear without correction" button.
        val by = height - px(30f)
        rect.set(width * 0.2f, by - px(20f), width * 0.8f, by + px(20f))
        fill(c(if (held) R.color.js_accent else R.color.js_accent_soft)); cv.drawRoundRect(rect, px(20f), px(20f), p)
        caption(cv, if (held) R.string.guide_label_before else R.string.guide_label_after, rect.centerX(), by + px(4f),
            c(if (held) R.color.js_on_accent else R.color.js_text))
        if (held) { fill(alpha(c(R.color.js_text), 0.4f)); cv.drawCircle(rect.right - px(22f), by, px(10f), p) }
    }

    /** Shape of each target sound in the diagrams (x 0..1 from bass to treble, dB). */
    private fun targetDb(kind: Int, x: Double): Double = when (kind) {
        0 -> 3.0 - 6.0 * x
        1 -> 0.0
        else -> 6.0 * kotlin.math.exp(-((x - 0.1) / 0.13).let { it * it }) - 5.0 * ((x - 0.6) / 0.4).coerceAtLeast(0.0)
    }

    /** Target sound: Room, Flat, Car chosen in turn; the target and the corrected result follow. */
    private fun drawTarget(cv: Canvas, phase: Float) {
        val k = GuideMotion.activeIndex(phase, 3)
        val local = phase * 3 - k
        val blend = GuideMotion.smooth(GuideMotion.segment(local, 0f, 0.25f))
        val prev = (k + 2) % 3
        fun target(x: Double) = targetDb(prev, x) * (1 - blend) + targetDb(k, x) * blend
        // The three choices, as radio buttons.
        val labels = listOf(R.string.target_room, R.string.target_flat, R.string.target_car)
        labels.forEachIndexed { i, res ->
            val x = width * (0.12f + 0.3f * i)
            val y = px(20f)
            stroke(c(R.color.js_text2), 2f); cv.drawCircle(x, y, px(8f), p)
            if (i == k) { fill(alpha(c(R.color.js_accent), blend)); cv.drawCircle(x, y, px(5f), p) }
            caption(cv, res, x + px(14f), y + px(4f), c(if (i == k) R.color.js_text else R.color.js_text2), Paint.Align.LEFT)
        }
        val plot = plotBox(cv, 44f, 36f)
        fill(c(R.color.js_chart_outband))
        cv.drawRect(plot.left, plot.top, plot.left + plot.width() * GuideMotion.BAND_LO.toFloat(), plot.bottom, p)
        cv.drawRect(plot.left + plot.width() * GuideMotion.BAND_HI.toFloat(), plot.top, plot.right, plot.bottom, p)
        plotCurve(cv, plot, 1f, 12.0, alpha(c(R.color.js_curve_before), 0.5f), 2f, dash) { GuideMotion.roomDb(it) }
        plotCurve(cv, plot, 1f, 12.0, c(R.color.js_curve_target), 2.5f, dotted) { target(it) }
        // Corrected result: follows the target inside the band.
        plotCurve(cv, plot, 1f, 12.0, c(R.color.js_curve_after), 3f, null) { x ->
            val w = GuideMotion.bandWeight(x)
            GuideMotion.roomDb(x) * (1 - w) + target(x) * w
        }
        legend2(cv, listOf(
            Triple(R.color.js_curve_target, R.string.curve_target, dotted),
            Triple(R.color.js_curve_after, R.string.curve_predicted, null),
        ), 0, height - px(30f))
    }

    /** Editing a filter: its frequency moves, then its gain, then its width (Q). */
    private fun drawFilters(cv: Canvas, phase: Float) {
        val f = GuideMotion.smooth(GuideMotion.segment(phase, 0.05f, 0.3f))
        val g = GuideMotion.smooth(GuideMotion.segment(phase, 0.38f, 0.62f))
        val q = GuideMotion.smooth(GuideMotion.segment(phase, 0.7f, 0.94f))
        val centre = 0.3 + 0.35 * f
        val gain = 8.0 - 13.0 * g
        val spread = 0.12 - 0.07 * q
        val plot = plotBox(cv, 8f, 44f)
        stroke(c(R.color.js_chart_zero), 1f)
        cv.drawLine(plot.left, plot.centerY(), plot.right, plot.centerY(), p)
        fun bell(x: Double) = gain * kotlin.math.exp(-((x - centre) / spread).let { it * it } / 2)
        // Area of the filter, then its curve and its handle.
        path.reset()
        val n = 120
        for (i in 0..n) {
            val x = i.toDouble() / n
            val gx = plot.left + (x * plot.width()).toFloat()
            val gy = plot.centerY() - (bell(x) / 12.0).toFloat() * plot.height() / 2
            if (i == 0) path.moveTo(gx, gy) else path.lineTo(gx, gy)
        }
        stroke(c(R.color.js_curve_corr), 3f); cv.drawPath(path, p)
        val hx = plot.left + (centre * plot.width()).toFloat()
        val hy = plot.centerY() - (gain / 12.0).toFloat() * plot.height() / 2
        fill(c(R.color.js_accent)); cv.drawCircle(hx, hy, px(8f), p)
        // Width marks when Q changes.
        if (phase > 0.66f) {
            stroke(alpha(c(R.color.js_accent), 0.7f), 1.5f); p.pathEffect = dash
            val half = (spread * 1.18 * plot.width()).toFloat()
            cv.drawLine(hx - half, plot.top, hx - half, plot.bottom, p)
            cv.drawLine(hx + half, plot.top, hx + half, plot.bottom, p)
            p.pathEffect = null
        }
        // The three settings, the one moving highlighted.
        val active = when { phase < 0.34f -> 0; phase < 0.66f -> 1; else -> 2 }
        listOf(R.string.guide_label_freq, R.string.guide_label_gain, R.string.guide_label_q).forEachIndexed { i, res ->
            val x = width * (1 + 2 * i) / 6f
            val y = height - px(16f)
            if (i == active) {
                rect.set(x - px(48f), y - px(16f), x + px(48f), y + px(8f))
                fill(c(R.color.js_accent_soft)); cv.drawRoundRect(rect, px(12f), px(12f), p)
            }
            caption(cv, res, x, y, c(if (i == active) R.color.js_text else R.color.js_text2))
        }
    }

    /** Verification: measured again with the correction on, the gap to the target shrinks. */
    private fun drawVerify(cv: Canvas, phase: Float) {
        val listen = GuideMotion.segment(phase, 0f, 0.45f)
        val bars = GuideMotion.smooth(GuideMotion.segment(phase, 0.5f, 0.75f))
        val tick = GuideMotion.segment(phase, 0.8f, 0.9f)
        val cy = height * 0.4f
        val sx = width * 0.16f
        speaker(cv, sx, cy, height * 0.34f)
        val phx = width * 0.42f
        phone(cv, phx, cy, height * 0.36f, micTop = true)
        if (listen > 0f && listen < 1f) waves(cv, sx, cy, height * 0.17f, phx - sx - height * 0.1f, listen, 3, 30f)
        caption(cv, R.string.guide_label_eq_on, (sx + phx) / 2f, cy + height * 0.3f, c(R.color.js_accent))
        // Gap to the target: before and after.
        val base = height * 0.82f
        val maxH = height * 0.6f
        val bw = width * 0.1f
        for ((i, pair) in listOf(1f to R.string.guide_label_gap_before, 0.3f to R.string.guide_label_gap_after).withIndex()) {
            val x = width * (0.66f + 0.2f * i)
            val h = maxH * pair.first * bars
            rect.set(x - bw / 2, base - h, x + bw / 2, base)
            fill(c(if (i == 0) R.color.js_curve_before else R.color.js_curve_after)); cv.drawRoundRect(rect, px(4f), px(4f), p)
            caption(cv, pair.second, x, base + px(16f))
        }
        if (tick > 0f) {
            stroke(alpha(c(R.color.js_ok), tick), 4f)
            val x = width * 0.86f
            val y = base - maxH * 0.3f - px(26f)
            cv.drawLine(x - px(10f), y, x - px(3f), y + px(8f), p)
            cv.drawLine(x - px(3f), y + px(8f), x + px(12f), y - px(10f), p)
        }
    }

    // ---------------------------------------------------------------- headphones, after choosing the file

    /** Middle of the headphone charts (dB): the ear's own boost around 3 kHz takes the target well above 0. */
    private val hpMid = 3.0

    /** Headphone curves: the measurement of the file, the target, then the expected result. */
    private fun drawHeadphoneCurves(cv: Canvas, phase: Float) {
        val plot = plotBox(cv, 8f, 52f)
        headphones(cv, plot.left + px(30f), plot.top + px(26f), px(40f))
        cv.save(); cv.clipRect(plot) // the target falls out of the chart in the last octave
        val steps = (0 until 3).map { k -> GuideMotion.segment(phase, 0.04f + k * 0.25f, 0.24f + k * 0.25f) }
        plotCurve(cv, plot, steps[1], 14.0, c(R.color.js_curve_target), 2.5f, dotted) { GuideMotion.headphoneTargetDb(it, 1f) - hpMid }
        plotCurve(cv, plot, steps[0], 14.0, c(R.color.js_curve_before), 2f, dash) { GuideMotion.headphoneMeasuredDb(it) - hpMid }
        plotCurve(cv, plot, steps[2], 14.0, c(R.color.js_curve_after), 3f, null) {
            val target = GuideMotion.headphoneTargetDb(it, 1f)
            // Close to the target, not on it: the calculation leaves small gaps.
            target + 0.12 * (GuideMotion.headphoneMeasuredDb(it) - target) - hpMid
        }
        cv.restore()
        legend2(cv, listOf(
            Triple(R.color.js_curve_before, R.string.intro_legend_measured, dash),
            Triple(R.color.js_curve_target, R.string.curve_target, dotted),
            Triple(R.color.js_curve_after, R.string.curve_predicted, null),
        ), steps.indexOfLast { it > 0f }, height - px(46f))
    }

    /** Headphone target: Harman with its added bass, then without; only the bass moves. */
    private fun drawHeadphoneTarget(cv: Canvas, phase: Float) {
        val k = GuideMotion.activeIndex(phase, 2)
        val blend = if (animated) GuideMotion.segment(phase * 2 - k, 0f, 0.3f) else 1f
        val bass = if (k == 0) blend else 1f - blend
        listOf(R.string.guide_label_harman, R.string.guide_label_no_bass).forEachIndexed { i, res ->
            val x = width * (if (i == 0) 0.08f else 0.4f)
            val y = px(20f)
            stroke(c(R.color.js_text2), 2f); cv.drawCircle(x, y, px(8f), p)
            if (i == k) { fill(alpha(c(R.color.js_accent), blend)); cv.drawCircle(x, y, px(5f), p) }
            caption(cv, res, x + px(14f), y + px(4f), c(if (i == k) R.color.js_text else R.color.js_text2), Paint.Align.LEFT)
        }
        val plot = plotBox(cv, 44f, 36f)
        // The bass, where the two targets differ.
        rect.set(plot.left, plot.top, plot.left + plot.width() * 0.35f, plot.bottom)
        fill(c(R.color.js_accent_soft)); cv.drawRoundRect(rect, px(6f), px(6f), p)
        caption(cv, R.string.guide_label_bass, rect.centerX(), plot.bottom - px(8f))
        cv.save(); cv.clipRect(plot)
        plotCurve(cv, plot, 1f, 14.0, alpha(c(R.color.js_curve_before), 0.6f), 2f, dash) { GuideMotion.headphoneMeasuredDb(it) - hpMid }
        plotCurve(cv, plot, 1f, 14.0, c(R.color.js_curve_target), 3f, dotted) { GuideMotion.headphoneTargetDb(it, bass) - hpMid }
        cv.restore()
        legend2(cv, listOf(
            Triple(R.color.js_curve_target, R.string.curve_target, dotted),
            Triple(R.color.js_curve_before, R.string.intro_legend_measured, dash),
        ), 0, height - px(30f))
    }

    /** Ready-made profile: the file already holds the equaliser settings, they go to the headphones as they are. */
    private fun drawHeadphoneReady(cv: Canvas, phase: Float) {
        val cy = height * 0.5f
        val fx = width * 0.16f
        val hx = width * 0.84f
        val read = GuideMotion.segment(phase, 0.08f, 0.45f)
        val sent = GuideMotion.segment(phase, 0.55f, 0.75f)
        file(cv, fx, cy, height * 0.3f)
        rect.set(width * 0.34f, height * 0.24f, width * 0.64f, height * 0.76f)
        fill(c(R.color.js_surface)); cv.drawRoundRect(rect, px(8f), px(8f), p)
        stroke(c(R.color.js_divider), 1.5f); cv.drawRoundRect(rect, px(8f), px(8f), p)
        val box = RectF(rect).apply { inset(px(10f), px(12f)) }
        val flat = FloatArray(5) { 0.5f }
        sliders(cv, box, GuideMotion.mix(flat, GuideMotion.DEVICE_SLIDERS[2], read), c(R.color.js_accent))
        stroke(c(R.color.js_accent), 2f); p.pathEffect = dash
        cv.drawLine(fx + height * 0.14f, cy, width * 0.33f, cy, p)
        val size = min(width * 0.2f, height * 0.36f)
        if (sent > 0f) { stroke(alpha(c(R.color.js_accent), sent), 2f); p.pathEffect = dash; cv.drawLine(width * 0.65f, cy, hx - size * 0.55f, cy, p) }
        headphones(cv, hx, cy, size, on = sent)
    }

    /** Live listening on the connected headphones, then the profile is saved. */
    private fun drawHeadphoneSave(cv: Canvas, phase: Float) {
        val live = GuideMotion.segment(phase, 0.08f, 0.25f)
        val press = phase in 0.55f..0.66f
        val done = GuideMotion.segment(phase, 0.66f, 0.76f)
        val cy = height * 0.36f
        val phx = width * 0.26f
        val hx = width * 0.72f
        val ph = height * 0.56f
        val size = min(width * 0.26f, height * 0.42f)
        val screen = phone(cv, phx, cy, ph)
        sliders(cv, screen, GuideMotion.DEVICE_SLIDERS[2], c(R.color.js_accent))
        stroke(alpha(c(R.color.js_accent), live), 2f); p.pathEffect = dash
        cv.drawLine(phx + ph * 0.3f, cy, hx - size * 0.62f, cy, p)
        headphones(cv, hx, cy, size, on = live)
        // Music in the headphones, already corrected.
        if (live >= 1f) for ((r, a) in GuideMotion.ripples((phase * 5f) % 1f, 2)) {
            stroke(alpha(c(R.color.js_accent), a * 0.8f), 2f)
            val rad = size * (0.05f + 0.2f * r)
            for (side in floatArrayOf(-1f, 1f)) {
                val ex = hx + side * size * 0.22f
                rect.set(ex - rad, cy + size * 0.13f - rad, ex + rad, cy + size * 0.13f + rad)
                cv.drawArc(rect, if (side < 0) -40f else 140f, 80f, false, p)
            }
        }
        // "Save the profile" button, pressed, then ticked.
        val by = height * 0.86f
        rect.set(width * 0.16f, by - px(20f), width * 0.84f, by + px(20f))
        fill(alpha(c(R.color.js_accent), if (press) 0.7f else 1f)); cv.drawRoundRect(rect, px(20f), px(20f), p)
        caption(cv, R.string.imp_save_button, rect.centerX(), by + px(4f), c(R.color.js_on_accent))
        if (press) { fill(alpha(c(R.color.js_text), 0.4f)); cv.drawCircle(rect.right - px(30f), by, px(11f), p) }
        if (done > 0f) {
            stroke(alpha(c(R.color.js_on_accent), done), 3f)
            val x = rect.right - px(30f)
            cv.drawLine(x - px(7f), by, x - px(2f), by + px(6f), p)
            cv.drawLine(x - px(2f), by + px(6f), x + px(8f), by - px(7f), p)
        }
    }

    private companion object {
        /** Extra width (dp) of the faint strokes of a luminous line, and their opacity. */
        val HALO = listOf(8f to 0.10f, 3.5f to 0.20f)
    }
}
