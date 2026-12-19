// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import io.github.mpastilles.justeson.flow.ChartScale
import io.github.mpastilles.justeson.measure.RoomResult
import java.util.Locale

/** Courbes affichables du graphe. */
enum class Curve { AVERAGE, TARGET, CORRECTION, PREDICTED, AFTER }

/** Graphe de courbes dessiné à la main : fréquence logarithmique 20 Hz–20 kHz, dB linéaire. */
class CurveChartView(context: Context) : View(context) {
    private var freqs = DoubleArray(0)
    private var series: Map<Curve, DoubleArray> = emptyMap()
    private var stdDev: DoubleArray? = null
    private var bandLow = 0.0
    private var bandHigh = 1e9
    private var hasData = false
    private val visible = Curve.values().toMutableSet()

    private val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
        android.content.res.Configuration.UI_MODE_NIGHT_YES
    private val grid = if (night) 0x33FFFFFF else 0x22000000
    private val ink = if (night) 0xFFE0E0E0.toInt() else 0xFF424242.toInt()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    fun colorOf(c: Curve): Int = when (c) {
        Curve.AVERAGE -> if (night) 0xFF64B5F6.toInt() else 0xFF1565C0.toInt()
        Curve.TARGET -> if (night) 0xFF81C784.toInt() else 0xFF2E7D32.toInt()
        Curve.CORRECTION -> if (night) 0xFFFFB74D.toInt() else 0xFFE65100.toInt()
        Curve.PREDICTED -> if (night) 0xFFE1A0F0.toInt() else 0xFF8E24AA.toInt()
        Curve.AFTER -> if (night) 0xFFFF8A80.toInt() else 0xFFC62828.toInt()
    }

    fun setData(r: RoomResult?) {
        if (r == null) { clear(); return }
        setCurves(
            r.freqsHz,
            mapOf(Curve.AVERAGE to r.averageDb, Curve.TARGET to r.targetDb, Curve.CORRECTION to r.correctionDb, Curve.PREDICTED to r.predictedDb),
            r.correctionLowHz, r.correctionHighHz, r.stdDevDb,
        )
    }

    /** Courbes quelconques sur la grille [freqsHz] ; [stdDevDb] (facultatif) dessine la zone d'écart autour de AVERAGE. */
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
        setMeasuredDimension(w, (w * 0.75f).toInt())
    }

    override fun onDraw(c: Canvas) {
        if (!hasData) return
        val left = context.dp(36).toFloat()
        val right = width - context.dp(10).toFloat()
        val top = context.dp(10).toFloat()
        val bottom = height - context.dp(24).toFloat()
        val avg = series[Curve.AVERAGE]
        val std = stdDev
        val band = if (avg != null && std != null)
            listOf(DoubleArray(avg.size) { avg[it] + std[it] }, DoubleArray(avg.size) { avg[it] - std[it] }) else emptyList()
        val (dbMin, dbMax) = ChartScale.dbRange(series.values.toList() + band)
        val s = ChartScale(left, top, right, bottom, dbMin, dbMax)

        // Hors bande de correction : grisé
        p.style = Paint.Style.FILL
        p.color = if (night) 0x33FFFFFF else 0x1F000000
        if (bandLow > s.fMin) c.drawRect(left, top, s.xOf(bandLow), bottom, p)
        if (bandHigh < s.fMax) c.drawRect(s.xOf(bandHigh), top, right, bottom, p)

        // Quadrillage et graduations
        p.strokeWidth = 1f
        p.textSize = context.dp(10).toFloat()
        var db = Math.ceil(dbMin / 5.0) * 5.0
        while (db <= dbMax) {
            val y = s.yOf(db)
            p.style = Paint.Style.STROKE
            p.color = if (db == 0.0) (if (night) 0x88FFFFFF.toInt() else 0x66000000) else grid
            c.drawLine(left, y, right, y, p)
            p.style = Paint.Style.FILL
            p.color = ink
            p.textAlign = Paint.Align.RIGHT
            c.drawText(String.format(Locale.US, "%+.0f", db).replace("+0", "0"), left - context.dp(4), y + context.dp(3), p)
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
            c.drawText(ChartScale.freqLabel(f), x, bottom + context.dp(14), p)
        }

        c.save()
        c.clipRect(left, top, right, bottom)
        // Zone d'écart ±σ
        if (Curve.AVERAGE in visible && avg != null && std != null) {
            val path = Path()
            for (i in freqs.indices) {
                val x = s.xOf(freqs[i]); val y = s.yOf(avg[i] + std[i])
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            for (i in freqs.indices.reversed()) path.lineTo(s.xOf(freqs[i]), s.yOf(avg[i] - std[i]))
            path.close()
            p.style = Paint.Style.FILL
            p.color = (colorOf(Curve.AVERAGE) and 0x00FFFFFF) or 0x40000000
            c.drawPath(path, p)
        }
        for (cv in Curve.values()) {
            if (cv !in visible) continue
            val v = series[cv] ?: continue
            val path = Path()
            for (i in freqs.indices) {
                val x = s.xOf(freqs[i]); val y = s.yOf(v[i])
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            p.style = Paint.Style.STROKE
            p.strokeWidth = context.dp(if (cv == Curve.PREDICTED) 3 else 2).toFloat()
            p.color = colorOf(cv)
            p.pathEffect = if (cv == Curve.TARGET) DashPathEffect(floatArrayOf(18f, 12f), 0f) else null
            c.drawPath(path, p)
        }
        p.pathEffect = null
        c.restore()
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1f
        p.color = ink
        c.drawRect(left, top, right, bottom, p)
    }
}
