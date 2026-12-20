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
    /** Rayon des points : plus petit en voiture, où trois points se serrent autour de chaque tête. */
    private val dotR get() = dp(if (mode == MeasureMode.CAR) 10 else 15).toFloat()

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
        // En voiture, « ▲ Avant » sur le capot remplace la légende (qui chevaucherait la carrosserie).
        if (mode != MeasureMode.CAR) c.drawText(caption, dp(8).toFloat(), dp(16).toFloat(), p)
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

    /**
     * Voiture vue de dessus, avant en haut : carrosserie effilée, roues, rétroviseurs, vitres teintées,
     * volant à gauche, deux sièges avant (assise + dossier + appui-tête), console, banquette arrière.
     * Les points de mesure (y ≈ 0,43 de la hauteur) tombent à hauteur de tête, sur le haut du dossier.
     */
    private fun drawCar(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val stroke = dp(2).toFloat()
        fun rr(l: Float, t: Float, r: Float, b: Float, rad: Float, fillCol: Int, outline: Boolean = true) {
            val rect = RectF(w * l, h * t, w * r, h * b)
            p.style = Paint.Style.FILL; p.color = fillCol
            c.drawRoundRect(rect, rad, rad, p)
            if (outline) { p.style = Paint.Style.STROKE; p.strokeWidth = stroke * 0.75f; p.color = ink; c.drawRoundRect(rect, rad, rad, p) }
        }

        // Roues (dessous de la carrosserie : seule leur partie extérieure dépasse)
        for (wy in floatArrayOf(0.14f, 0.73f)) {
            rr(0.085f, wy, 0.16f, wy + 0.12f, dp(4).toFloat(), ink, outline = false)
            rr(0.84f, wy, 0.915f, wy + 0.12f, dp(4).toFloat(), ink, outline = false)
        }
        // Rétroviseurs
        for (side in floatArrayOf(-1f, 1f)) {
            val x0 = w * (0.5f + side * 0.37f)
            val mirror = Path().apply {
                moveTo(x0, h * 0.27f); lineTo(x0 + side * w * 0.07f, h * 0.285f)
                lineTo(x0 + side * w * 0.07f, h * 0.315f); lineTo(x0, h * 0.32f); close()
            }
            p.style = Paint.Style.FILL; p.color = fill; c.drawPath(mirror, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = stroke * 0.75f; p.color = ink; c.drawPath(mirror, p)
        }
        // Carrosserie : capot arrondi en haut, coffre plus carré en bas
        val body = Path().apply {
            addRoundRect(RectF(w * 0.13f, h * 0.02f, w * 0.87f, h * 0.98f),
                floatArrayOf(w * 0.2f, h * 0.12f, w * 0.2f, h * 0.12f, w * 0.1f, h * 0.06f, w * 0.1f, h * 0.06f), Path.Direction.CW)
        }
        p.style = Paint.Style.FILL; p.color = fill; c.drawPath(body, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = stroke; p.color = ink; c.drawPath(body, p)

        // Vitres teintées : pare-brise (trapèze) et lunette arrière
        val glass = (accent and 0x00FFFFFF) or 0x33000000
        fun trapezoid(top: Float, bottom: Float, topHalf: Float, bottomHalf: Float) {
            val t = Path().apply {
                moveTo(w * (0.5f - topHalf), h * top); lineTo(w * (0.5f + topHalf), h * top)
                lineTo(w * (0.5f + bottomHalf), h * bottom); lineTo(w * (0.5f - bottomHalf), h * bottom); close()
            }
            p.style = Paint.Style.FILL; p.color = glass; c.drawPath(t, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = stroke * 0.75f; p.color = ink; c.drawPath(t, p)
        }
        trapezoid(0.115f, 0.185f, 0.25f, 0.32f)
        trapezoid(0.88f, 0.935f, 0.31f, 0.26f)

        // Volant (côté conducteur, à gauche) : couronne et trois branches
        val wx = w * 0.325f
        val wy = h * 0.25f
        val wr = w * 0.055f
        p.style = Paint.Style.STROKE; p.strokeWidth = stroke * 1.5f; p.color = ink
        c.drawCircle(wx, wy, wr, p)
        p.strokeWidth = stroke
        c.drawLine(wx - wr, wy, wx + wr, wy, p)
        c.drawLine(wx, wy, wx, wy + wr, p)

        // Console centrale
        rr(0.465f, 0.24f, 0.535f, 0.5f, dp(4).toFloat(), fill)
        // Sièges avant : assise (vers l'avant), dossier, appui-tête
        for (sx in floatArrayOf(0.325f, 0.675f)) {
            rr(sx - 0.105f, 0.31f, sx + 0.105f, 0.42f, dp(6).toFloat(), fill)
            rr(sx - 0.115f, 0.42f, sx + 0.115f, 0.49f, dp(6).toFloat(), fill)
            rr(sx - 0.05f, 0.49f, sx + 0.05f, 0.525f, dp(4).toFloat(), fill)
        }
        // Banquette arrière : assise et dossier
        rr(0.19f, 0.66f, 0.81f, 0.76f, dp(8).toFloat(), fill)
        rr(0.18f, 0.76f, 0.82f, 0.82f, dp(8).toFloat(), fill)

        // « Avant » avec une flèche, sur le capot
        p.style = Paint.Style.FILL; p.color = ink
        p.textAlign = Paint.Align.CENTER
        p.textSize = dp(12).toFloat()
        c.drawText("▲ " + context.getString(io.github.mpastilles.justeson.R.string.pos_car_front), w * 0.5f, h * 0.075f, p)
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
                p.textSize = dotR * 0.95f
                c.drawText("${i + 1}", x, y + dotR * 0.33f, p)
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
