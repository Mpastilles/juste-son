// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import io.github.mpastilles.justeson.flow.PointSlot
import io.github.mpastilles.justeson.measure.MeasureMode
import kotlin.math.hypot

enum class PointState { TODO, OK, FAILED }

/** Hand-drawn diagram of the measurement positions (top view): living room ([RoomScene]) or car ([CarScene]). */
class PositionsView(context: Context) : View(context) {
    private var slots: List<PointSlot> = emptyList()
    private var states: List<PointState> = emptyList()
    private var current = 0
    private var mode = MeasureMode.ROOM
    var onSlotTapped: ((Int) -> Unit)? = null
    var caption: String = ""

    private val ink = context.col(io.github.mpastilles.justeson.R.color.js_text2)
    private val accent = context.col(io.github.mpastilles.justeson.R.color.js_accent)
    private val glyph = context.col(io.github.mpastilles.justeson.R.color.js_bg)
    private val green = context.col(io.github.mpastilles.justeson.R.color.js_ok)
    private val red = context.col(io.github.mpastilles.justeson.R.color.js_error)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val room = RoomScene(context)
    private val car = CarScene(context)
    /** Radius of the points: smaller in the car, where three points crowd around each head. */
    private val dotR get() = if (mode == MeasureMode.CAR) minOf(dp(10).toFloat(), unit * 0.033f) else dp(15).toFloat()

    fun setData(mode: MeasureMode, slots: List<PointSlot>, states: List<PointState>, current: Int) {
        this.mode = mode
        this.slots = slots
        this.states = states
        this.current = current
        invalidate()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        val h = if (mode == MeasureMode.CAR) (w * CAR_HEIGHT).toInt() else (w * ROOM_HEIGHT).toInt() + dp(CAPTION_DP)
        // Landscape: capped at 65 % of the screen height to keep the buttons reachable.
        val cap = (context.screenHeightPx() * 0.65f).toInt()
        setMeasuredDimension(w, minOf(h, cap).coerceAtLeast(minOf(context.dp(160), h)))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        invalidate()
    }

    /** The legend is above the room; in the car, "▲ Front" on the bonnet replaces it. */
    private val legendHeight get() = if (mode == MeasureMode.CAR) 0 else dp(CAPTION_DP)
    /** Unit of the drawing: the width of the view, less if the height is capped (landscape). */
    private val unit get() = minOf(width.toFloat(), (height - legendHeight) / if (mode == MeasureMode.CAR) CAR_HEIGHT else ROOM_HEIGHT)
    /** Height of the listeners' heads, origin of both scenes. */
    private val headY get() = legendHeight - (if (mode == MeasureMode.CAR) CarScene.TOP else RoomScene.TOP) * unit

    private fun px(s: PointSlot): Pair<Float, Float> =
        if (mode == MeasureMode.CAR) (width / 2f + s.x * unit * CarScene.POINT_SCALE) to headY
        else {
            // Points at 0.65 are 50 cm from the centre; same scale in both directions.
            val k = unit * RoomScene.HALF_METRE / 0.65f
            (width / 2f + s.x * k) to (headY - s.y * k)
        }

    override fun onDraw(c: Canvas) {
        val u = unit
        val half = minOf(width / (2 * u), 0.9f)
        if (mode == MeasureMode.CAR) {
            car.draw(c, width / 2f, headY, u, half)
            p.color = context.col(io.github.mpastilles.justeson.R.color.js_car_text)
            p.textAlign = Paint.Align.CENTER
            p.textSize = dp(12).toFloat()
            c.drawText("▲ " + context.getString(io.github.mpastilles.justeson.R.string.pos_car_front), width / 2f, headY + CarScene.LABEL_Y * u, p)
        } else room.draw(c, width / 2f, headY, u, half)
        p.color = ink
        p.textSize = dp(12).toFloat()
        p.textAlign = Paint.Align.LEFT
        p.style = Paint.Style.FILL
        if (mode != MeasureMode.CAR) c.drawText(caption, dp(8).toFloat(), dp(16).toFloat(), p)
        slots.forEachIndexed { i, s -> drawDot(c, i, s) }
    }

    private fun drawDot(c: Canvas, i: Int, s: PointSlot) {
        val (x, y) = px(s)
        val st = states.getOrNull(i) ?: PointState.TODO
        val isCurrent = i == current
        if (isCurrent) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = dp(4).toFloat()
            p.color = accent
            c.drawCircle(x, y, dotR + dp(if (mode == MeasureMode.CAR) 3 else 5), p)
        }
        p.style = Paint.Style.FILL
        // Edge: keeps the point apart from the furniture (thinner in the car, where the points are close).
        p.color = glyph
        c.drawCircle(x, y, dotR + dp(if (mode == MeasureMode.CAR) 1 else 2), p)
        p.color = when (st) { PointState.OK -> green; PointState.FAILED -> red; PointState.TODO -> if (isCurrent) accent else ink }
        c.drawCircle(x, y, dotR, p)
        p.color = glyph
        p.strokeWidth = dp(3).toFloat()
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        val k = dotR * 0.4f
        when (st) {
            PointState.OK -> { // tick
                c.drawLine(x - k, y, x - k * 0.2f, y + k * 0.8f, p)
                c.drawLine(x - k * 0.2f, y + k * 0.8f, x + k, y - k * 0.7f, p)
            }
            PointState.FAILED -> { // cross
                c.drawLine(x - k, y - k, x + k, y + k, p)
                c.drawLine(x - k, y + k, x + k, y - k, p)
            }
            PointState.TODO -> {
                p.style = Paint.Style.FILL
                p.textAlign = Paint.Align.CENTER
                p.textSize = dotR * 0.95f
                c.drawText("${i + 1}", x, y + dotR * 0.33f, p)
            }
        }
        p.strokeCap = Paint.Cap.BUTT
        // Higher / lower: triangle next to the point
        if (s.elevation != 0) {
            val tx = x + dotR + dp(8)
            val t = Path()
            val h = dp(6).toFloat()
            if (s.elevation > 0) { t.moveTo(tx - h, y + h); t.lineTo(tx + h, y + h); t.lineTo(tx, y - h) }
            else { t.moveTo(tx - h, y - h); t.lineTo(tx + h, y - h); t.lineTo(tx, y + h) }
            t.close()
            p.color = glyph
            p.style = Paint.Style.STROKE
            p.strokeWidth = dp(4).toFloat()
            p.strokeJoin = Paint.Join.ROUND
            c.drawPath(t, p)
            p.style = Paint.Style.FILL
            p.color = ink
            c.drawPath(t, p)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_DOWN) return true
        if (e.action == MotionEvent.ACTION_UP) {
            var best = -1
            var bestD = dp(32).toFloat()
            slots.forEachIndexed { i, s ->
                val (x, y) = px(s)
                val d = hypot(e.x - x, e.y - y)
                if (d < bestD) { bestD = d; best = i }
            }
            if (best >= 0) { performClick(); onSlotTapped?.invoke(best) }
            return true
        }
        return super.onTouchEvent(e)
    }

    override fun performClick(): Boolean = super.performClick()

    private fun dp(v: Int) = context.dp(v)

    private companion object {
        /** Height of the room for a width of 1, and space for the legend above it. */
        const val ROOM_HEIGHT = RoomScene.BOTTOM - RoomScene.TOP
        const val CAR_HEIGHT = CarScene.BOTTOM - CarScene.TOP
        const val CAPTION_DP = 24
    }
}
