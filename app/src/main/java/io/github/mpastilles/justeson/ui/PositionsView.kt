// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import io.github.mpastilles.justeson.flow.PointSlot
import io.github.mpastilles.justeson.measure.MeasureMode
import kotlin.math.hypot

enum class PointState { TODO, OK, FAILED }

/** Schéma dessiné à la main des positions de mesure (vue de dessus). */
class PositionsView(context: Context) : View(context) {
    private var slots: List<PointSlot> = emptyList()
    private var states: List<PointState> = emptyList()
    private var current = 0
    private var mode = MeasureMode.ROOM
    var onSlotTapped: ((Int) -> Unit)? = null
    var caption: String = ""

    private val ink = context.col(io.github.mpastilles.justeson.R.color.js_text2)
    private val fill = context.col(io.github.mpastilles.justeson.R.color.js_surface2)
    private val accent = context.col(io.github.mpastilles.justeson.R.color.js_accent)
    private val glyph = context.col(io.github.mpastilles.justeson.R.color.js_bg)
    private val green = context.col(io.github.mpastilles.justeson.R.color.js_ok)
    private val red = context.col(io.github.mpastilles.justeson.R.color.js_error)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dotR = dp(15).toFloat()

    fun setData(mode: MeasureMode, slots: List<PointSlot>, states: List<PointState>, current: Int) {
        this.mode = mode
        this.slots = slots
        this.states = states
        this.current = current
        invalidate()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        val h = if (mode == MeasureMode.CAR) (w * 0.95f).toInt() else (w * 0.85f).toInt()
        // Paysage : plafonné à 65 % de la hauteur de l'écran pour laisser les boutons accessibles.
        val cap = (context.screenHeightPx() * 0.65f).toInt()
        setMeasuredDimension(w, minOf(h, cap).coerceAtLeast(minOf(context.dp(160), h)))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        invalidate()
    }

    private fun px(s: PointSlot): Pair<Float, Float> {
        val cx = width / 2f
        val cy = height / 2f
        return (cx + s.x * width * 0.46f) to (cy - s.y * height * 0.46f)
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        p.style = Paint.Style.FILL
        if (mode == MeasureMode.ROOM) drawHead(c, cx, cy) else drawCar(c)
        p.color = ink
        p.textSize = dp(12).toFloat()
        p.textAlign = Paint.Align.LEFT
        p.style = Paint.Style.FILL
        c.drawText(caption, dp(8).toFloat(), dp(16).toFloat(), p)
        slots.forEachIndexed { i, s -> drawDot(c, i, s) }
    }

    private fun drawHead(c: Canvas, cx: Float, cy: Float) {
        val r = minOf(width, height) * 0.14f
        p.color = fill
        c.drawCircle(cx, cy, r, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = dp(2).toFloat()
        p.color = ink
        c.drawCircle(cx, cy, r, p)
        // Nez (vers le haut) et oreilles
        val nose = Path().apply {
            moveTo(cx - r * 0.25f, cy - r * 0.97f); lineTo(cx, cy - r * 1.3f); lineTo(cx + r * 0.25f, cy - r * 0.97f)
        }
        c.drawPath(nose, p)
        c.drawRoundRect(RectF(cx - r - dp(5), cy - r * 0.3f, cx - r + dp(1), cy + r * 0.3f), dp(3).toFloat(), dp(3).toFloat(), p)
        c.drawRoundRect(RectF(cx + r - dp(1), cy - r * 0.3f, cx + r + dp(5), cy + r * 0.3f), dp(3).toFloat(), dp(3).toFloat(), p)
    }

    private fun drawCar(c: Canvas) {
        val body = RectF(width * 0.14f, height * 0.04f, width * 0.86f, height * 0.96f)
        p.color = fill
        c.drawRoundRect(body, dp(40).toFloat(), dp(40).toFloat(), p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = dp(2).toFloat()
        p.color = ink
        c.drawRoundRect(body, dp(40).toFloat(), dp(40).toFloat(), p)
        // Pare-brise (avant en haut), sièges avant, banquette arrière
        c.drawLine(width * 0.22f, height * 0.2f, width * 0.78f, height * 0.2f, p)
        val seatW = width * 0.26f
        for (sx in floatArrayOf(width * 0.31f, width * 0.69f)) {
            c.drawRoundRect(RectF(sx - seatW / 2, height * 0.42f, sx + seatW / 2, height * 0.62f), dp(8).toFloat(), dp(8).toFloat(), p)
        }
        c.drawRoundRect(RectF(width * 0.2f, height * 0.72f, width * 0.8f, height * 0.88f), dp(8).toFloat(), dp(8).toFloat(), p)
        // Volant côté conducteur (à gauche)
        c.drawCircle(width * 0.31f, height * 0.3f, dp(9).toFloat(), p)
    }

    private fun drawDot(c: Canvas, i: Int, s: PointSlot) {
        val (x, y) = px(s)
        val st = states.getOrNull(i) ?: PointState.TODO
        val isCurrent = i == current
        if (isCurrent) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = dp(4).toFloat()
            p.color = accent
            c.drawCircle(x, y, dotR + dp(5), p)
        }
        p.style = Paint.Style.FILL
        p.color = when (st) { PointState.OK -> green; PointState.FAILED -> red; PointState.TODO -> if (isCurrent) accent else ink }
        c.drawCircle(x, y, dotR, p)
        p.color = glyph
        p.strokeWidth = dp(3).toFloat()
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        val k = dotR * 0.4f
        when (st) {
            PointState.OK -> { // coche
                c.drawLine(x - k, y, x - k * 0.2f, y + k * 0.8f, p)
                c.drawLine(x - k * 0.2f, y + k * 0.8f, x + k, y - k * 0.7f, p)
            }
            PointState.FAILED -> { // croix
                c.drawLine(x - k, y - k, x + k, y + k, p)
                c.drawLine(x - k, y + k, x + k, y - k, p)
            }
            PointState.TODO -> {
                p.style = Paint.Style.FILL
                p.textAlign = Paint.Align.CENTER
                p.textSize = dp(14).toFloat()
                c.drawText("${i + 1}", x, y + dp(5), p)
            }
        }
        p.strokeCap = Paint.Cap.BUTT
        // Plus haut / plus bas : triangle à côté du point
        if (s.elevation != 0) {
            val tx = x + dotR + dp(8)
            val t = Path()
            val h = dp(6).toFloat()
            if (s.elevation > 0) { t.moveTo(tx - h, y + h); t.lineTo(tx + h, y + h); t.lineTo(tx, y - h) }
            else { t.moveTo(tx - h, y - h); t.lineTo(tx + h, y - h); t.lineTo(tx, y + h) }
            t.close()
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
}
