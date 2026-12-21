// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import io.github.mpastilles.justeson.R
import io.github.mpastilles.justeson.correction.Correction
import io.github.mpastilles.justeson.dsp.LogGrid
import kotlin.math.abs
import kotlin.math.ln

/**
 * Compact preview of a profile's equalization curve (sprint 6, Mathias's request):
 * filter response × intensity, 20 Hz–20 kHz, fixed scale ±12 dB (widened if needed),
 * 100 Hz / 1 kHz / 10 kHz marks and 0 dB line. No interaction: the parent row stays clickable.
 */
class MiniCurveView(context: Context) : View(context) {
    private val freqs = LogGrid.create(20.0, 20_000.0, 12)
    private var db: DoubleArray? = null
    private var range = 12.0
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val textSize = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 10f, resources.displayMetrics)

    fun setCorrection(c: Correction?) {
        db = c?.let { corr -> corr.profile.filtersResponseDb(freqs).also { a -> for (i in a.indices) a[i] *= corr.intensity } }
        val peak = db?.maxOfOrNull { abs(it) } ?: 0.0
        range = if (peak > 12.0) 18.0 else 12.0
        contentDescription = c?.let { context.resources.getQuantityString(R.plurals.mini_curve_desc, it.profile.filters.size, it.profile.filters.size) }
        invalidate()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        setMeasuredDimension(w, context.dp(72))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = invalidate()

    private fun xOf(f: Double, left: Float, right: Float) =
        left + ((ln(f / 20.0) / ln(1000.0)) * (right - left)).toFloat()

    override fun onDraw(c: Canvas) {
        val left = context.dp(28).toFloat()
        val right = width - context.dp(4).toFloat()
        val top = context.dp(4).toFloat()
        val bottom = height - context.dp(14).toFloat()
        val mid = (top + bottom) / 2f
        fun yOf(v: Double) = (mid - (v.coerceIn(-range, range) / range) * (bottom - top) / 2.0).toFloat()

        // Discreet marks
        p.style = Paint.Style.STROKE
        p.strokeWidth = context.dp(1).toFloat()
        p.pathEffect = null
        p.color = context.getColor(R.color.js_divider)
        for (f in doubleArrayOf(100.0, 1000.0, 10_000.0)) { val x = xOf(f, left, right); c.drawLine(x, top, x, bottom, p) }
        c.drawLine(left, yOf(range), right, yOf(range), p)
        c.drawLine(left, yOf(-range), right, yOf(-range), p)
        p.color = context.getColor(R.color.js_outline)
        c.drawLine(left, mid, right, mid, p)

        p.style = Paint.Style.FILL
        p.color = context.getColor(R.color.js_text2)
        p.textSize = textSize
        p.textAlign = Paint.Align.RIGHT
        val r = range.toInt()
        c.drawText("+$r", left - context.dp(4), yOf(range) + textSize / 2f, p)
        c.drawText("0", left - context.dp(4), mid + textSize / 3f, p)
        c.drawText("−$r", left - context.dp(4), yOf(-range) + textSize / 3f, p)
        p.textAlign = Paint.Align.CENTER
        for ((f, t) in listOf(100.0 to "100", 1000.0 to "1k", 10_000.0 to "10k")) c.drawText(t, xOf(f, left, right), height - context.dp(2).toFloat(), p)

        val v = db ?: return
        path.reset()
        for (i in freqs.indices) {
            val x = xOf(freqs[i], left, right); val y = yOf(v[i])
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        p.style = Paint.Style.STROKE
        p.strokeWidth = context.dp(2).toFloat()
        p.strokeJoin = Paint.Join.ROUND
        p.color = context.getColor(R.color.js_accent)
        c.drawPath(path, p)
    }
}
