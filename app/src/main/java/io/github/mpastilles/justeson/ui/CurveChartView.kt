// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import io.github.mpastilles.justeson.R
import io.github.mpastilles.justeson.flow.ChartScale
import io.github.mpastilles.justeson.measure.RoomResult
import java.util.Locale

/** Curves that can be shown on the chart. */
enum class Curve { AVERAGE, TARGET, CORRECTION, PREDICTED, AFTER }

/**
 * Style of a curve: palette colour, width and pattern. The pattern tells curves apart without relying on colour alone
 * (colour blindness): "before" measurement dashed, target thin dotted, correction dash-dot, "after" result thick solid line.
 */
object CurveStyle {
    fun color(c: Context, cv: Curve): Int = c.col(when (cv) {
        Curve.AVERAGE -> R.color.js_curve_before
        Curve.TARGET -> R.color.js_curve_target
        Curve.CORRECTION -> R.color.js_curve_corr
        Curve.PREDICTED, Curve.AFTER -> R.color.js_curve_after
    })

    fun widthPx(c: Context, cv: Curve): Float = c.dp(when (cv) {
        Curve.TARGET -> 2
        Curve.PREDICTED, Curve.AFTER -> 3
        else -> 2
    }).toFloat() * (if (cv == Curve.TARGET) 0.75f else 1f)

    fun apply(c: Context, cv: Curve, p: Paint) {
        val d = c.dp(1).toFloat()
        p.style = Paint.Style.STROKE
        p.strokeWidth = widthPx(c, cv)
        p.color = color(c, cv)
        p.strokeCap = if (cv == Curve.TARGET) Paint.Cap.ROUND else Paint.Cap.BUTT
        p.pathEffect = when (cv) {
            Curve.AVERAGE -> DashPathEffect(floatArrayOf(8 * d, 5 * d), 0f)
            Curve.TARGET -> DashPathEffect(floatArrayOf(0.1f, 5 * d), 0f)
            Curve.CORRECTION -> DashPathEffect(floatArrayOf(10 * d, 4 * d, 2 * d, 4 * d), 0f)
            else -> null
        }
    }
}

/** Line sample for the legend (same style as the curve). */
private class LineSwatch(context: Context, private val cv: Curve) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(context.dp(40), context.dp(24))
    override fun onDraw(c: Canvas) {
        CurveStyle.apply(context, cv, p)
        val y = height / 2f
        c.drawLine(context.dp(2).toFloat(), y, width - context.dp(2).toFloat(), y, p)
    }
}

/**
 * Legend of the curves: line sample + name. With [onToggle], each row is a checkbox that hides / shows the curve;
 * [onBox] receives each curve's checkbox.
 */
fun Context.curveLegend(
    items: List<Pair<Curve, Int>>,
    onToggle: ((Curve, Boolean) -> Unit)? = null,
    onBox: ((Curve, CheckBox) -> Unit)? = null,
): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    val cells = ArrayList<LinearLayout>()
    for ((cv, res) in items) {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(LineSwatch(context, cv))
        if (onToggle != null) {
            val box = CheckBox(context).apply {
                setText(res)
                textSize = 14f
                setTextColor(col(R.color.js_text))
                isChecked = true
                minHeight = dp(48)
                setOnCheckedChangeListener { _, on -> onToggle(cv, on) }
            }
            onBox?.invoke(cv, box)
            row.addView(box, LinearLayout.LayoutParams(0, -2, 1f))
            row.setOnClickListener { box.toggle() }
        } else {
            row.addView(TextView(context).apply {
                setText(res); textSize = 14f; setTextColor(col(R.color.js_text))
                setPadding(dp(8), dp(4), 0, dp(4))
            })
        }
        cells.add(row)
    }
    // Two items per line (D55): half the height of one per line, each cell still 48 dp high to touch.
    for (pair in cells.chunked(2)) {
        val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        for (cell in pair) line.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
        if (pair.size == 1) line.addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
        addView(line, LinearLayout.LayoutParams(-1, -2))
    }
}

/** Hand-drawn curve chart: logarithmic frequency 20 Hz–20 kHz, linear dB. */
class CurveChartView(context: Context) : View(context) {
    private var freqs = DoubleArray(0)
    private var series: Map<Curve, DoubleArray> = emptyMap()
    private var stdDev: DoubleArray? = null
    private var bandLow = 0.0
    private var bandHigh = 1e9
    private var hasData = false
    private val visible = Curve.values().toMutableSet()

    private val surface = context.col(R.color.js_surface)
    private val divider = context.col(R.color.js_divider)
    private val grid = context.col(R.color.js_chart_grid)
    private val zero = context.col(R.color.js_chart_zero)
    private val outBand = context.col(R.color.js_chart_outband)
    private val ink = context.col(R.color.js_text2)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    fun colorOf(c: Curve): Int = CurveStyle.color(context, c)

    fun setData(r: RoomResult?) {
        if (r == null) { clear(); return }
        setCurves(
            r.freqsHz,
            mapOf(Curve.AVERAGE to r.averageDb, Curve.TARGET to r.targetDb, Curve.CORRECTION to r.correctionDb, Curve.PREDICTED to r.predictedDb),
            r.correctionLowHz, r.correctionHighHz, r.stdDevDb,
        )
    }

    /** Any curves on the grid [freqsHz]; [stdDevDb] (optional) draws the deviation area around AVERAGE. */
    fun setCurves(freqsHz: DoubleArray, curves: Map<Curve, DoubleArray>, lowHz: Double, highHz: Double, stdDevDb: DoubleArray? = null) {
        freqs = freqsHz; series = curves; bandLow = lowHz; bandHigh = highHz; stdDev = stdDevDb; hasData = true
        invalidate()
    }

    fun clear() { hasData = false; invalidate() }

    fun setVisible(c: Curve, on: Boolean) {
        if (on) visible.add(c) else visible.remove(c)
        invalidate()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        // Height: 3/4 of the width in portrait; in landscape, capped at 65 % of the screen height so that the buttons stay reachable.
        val cap = (context.screenHeightPx() * 0.65f).toInt()
        val h = minOf((w * 0.75f).toInt(), cap).coerceAtLeast(minOf(context.dp(160), (w * 0.75f).toInt()))
        setMeasuredDimension(w, h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val dp1 = context.dp(1).toFloat()
        // Card background
        p.pathEffect = null
        p.style = Paint.Style.FILL
        p.color = surface
        val r = context.dp(12).toFloat()
        c.drawRoundRect(RectF(dp1, dp1, width - dp1, height - dp1), r, r, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = dp1
        p.color = divider
        c.drawRoundRect(RectF(dp1, dp1, width - dp1, height - dp1), r, r, p)
        if (!hasData) return
        val left = context.dp(44).toFloat()
        val right = width - context.dp(16).toFloat()
        val top = context.dp(16).toFloat()
        val bottom = height - context.dp(28).toFloat()
        val avg = series[Curve.AVERAGE]
        val std = stdDev
        val band = if (avg != null && std != null)
            listOf(DoubleArray(avg.size) { avg[it] + std[it] }, DoubleArray(avg.size) { avg[it] - std[it] }) else emptyList()
        val (dbMin, dbMax) = ChartScale.dbRange(series.values.toList() + band)
        val s = ChartScale(left, top, right, bottom, dbMin, dbMax)

        // Outside the correction band: greyed out
        p.style = Paint.Style.FILL
        p.color = outBand
        if (bandLow > s.fMin) c.drawRect(left, top, s.xOf(bandLow), bottom, p)
        if (bandHigh < s.fMax) c.drawRect(s.xOf(bandHigh), top, right, bottom, p)

        // Discreet grid and ticks
        p.strokeWidth = 1f
        p.textSize = context.dp(11).toFloat()
        p.typeface = android.graphics.Typeface.DEFAULT
        p.fontFeatureSettings = "tnum"
        var db = Math.ceil(dbMin / 5.0) * 5.0
        while (db <= dbMax) {
            val y = s.yOf(db)
            p.style = Paint.Style.STROKE
            p.color = if (db == 0.0) zero else grid
            c.drawLine(left, y, right, y, p)
            p.style = Paint.Style.FILL
            p.color = ink
            p.textAlign = Paint.Align.RIGHT
            c.drawText(String.format(Locale.US, "%+.0f", db).replace("+0", "0"), left - context.dp(6), y + context.dp(4), p)
            db += 5.0
        }
        for (f in ChartScale.FREQ_TICKS) {
            val x = s.xOf(f)
            p.style = Paint.Style.STROKE
            p.color = grid
            c.drawLine(x, top, x, bottom, p)
            p.style = Paint.Style.FILL
            p.color = ink
            p.textAlign = Paint.Align.CENTER
            c.drawText(ChartScale.freqLabel(f), x, bottom + context.dp(16), p)
        }

        c.save()
        c.clipRect(left, top, right, bottom)
        // Deviation area ±σ
        if (Curve.AVERAGE in visible && avg != null && std != null) {
            val path = Path()
            for (i in freqs.indices) {
                val x = s.xOf(freqs[i]); val y = s.yOf(avg[i] + std[i])
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            for (i in freqs.indices.reversed()) path.lineTo(s.xOf(freqs[i]), s.yOf(avg[i] - std[i]))
            path.close()
            p.style = Paint.Style.FILL
            p.color = (colorOf(Curve.AVERAGE) and 0x00FFFFFF) or 0x33000000
            c.drawPath(path, p)
        }
        // Drawing order: target and correction below, "after" result on top.
        for (cv in listOf(Curve.TARGET, Curve.CORRECTION, Curve.AVERAGE, Curve.AFTER, Curve.PREDICTED)) {
            if (cv !in visible) continue
            val v = series[cv] ?: continue
            val path = Path()
            for (i in freqs.indices) {
                val x = s.xOf(freqs[i]); val y = s.yOf(v[i])
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            CurveStyle.apply(context, cv, p)
            c.drawPath(path, p)
        }
        p.pathEffect = null
        p.strokeCap = Paint.Cap.BUTT
        c.restore()
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1f
        p.color = grid
        c.drawRect(left, top, right, bottom, p)
    }
}
