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

/** Courbes affichables du graphe. */
enum class Curve { AVERAGE, TARGET, CORRECTION, PREDICTED, AFTER }

/**
 * Style d'une courbe : couleur de la charte, épaisseur et motif. Le motif distingue les courbes sans passer par la couleur seule
 * (daltonisme) : mesure « avant » en tirets, cible en pointillé fin, correction en tiret-point, résultat « après » en trait plein épais.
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

/** Échantillon de trait pour la légende (même style que la courbe). */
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
 * Légende des courbes : échantillon de trait + nom. Avec [onToggle], chaque ligne est une case à cocher qui masque / montre la courbe ;
 * [onBox] reçoit la case de chaque courbe.
 */
fun Context.curveLegend(
    items: List<Pair<Curve, Int>>,
    onToggle: ((Curve, Boolean) -> Unit)? = null,
    onBox: ((Curve, CheckBox) -> Unit)? = null,
): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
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
        addView(row, LinearLayout.LayoutParams(-1, -2))
    }
}

/** Graphe de courbes dessiné à la main : fréquence logarithmique 20 Hz–20 kHz, dB linéaire. */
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
        // Hauteur : 3/4 de la largeur en portrait ; en paysage, plafonnée à 65 % de la hauteur de l'écran pour que les boutons restent accessibles.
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
        // Fond de carte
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

        // Hors bande de correction : grisé
        p.style = Paint.Style.FILL
        p.color = outBand
        if (bandLow > s.fMin) c.drawRect(left, top, s.xOf(bandLow), bottom, p)
        if (bandHigh < s.fMax) c.drawRect(s.xOf(bandHigh), top, right, bottom, p)

        // Quadrillage discret et graduations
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
            p.color = (colorOf(Curve.AVERAGE) and 0x00FFFFFF) or 0x33000000
            c.drawPath(path, p)
        }
        // Ordre de tracé : la cible et la correction dessous, le résultat « après » dessus.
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
