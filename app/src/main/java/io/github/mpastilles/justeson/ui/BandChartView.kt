// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import io.github.mpastilles.justeson.R
import io.github.mpastilles.justeson.correction.BandExplanation
import io.github.mpastilles.justeson.correction.BandExplanation.HighCause
import io.github.mpastilles.justeson.correction.BandExplanation.LowCause
import io.github.mpastilles.justeson.correction.Correction
import io.github.mpastilles.justeson.flow.ChartScale
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.RoomResult
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Corrected band chart (D51), logarithmic frequency 20 Hz–20 kHz:
 * - [Mode.SOUND]: the measured sound and, under it, the background noise ([BandExplanation.noiseDb]); the gap between
 *   them is filled, in green where it reaches 20 dB and in orange where it does not;
 * - [Mode.MARGIN]: the margin itself with the 20 dB threshold (detail window).
 * Outside the corrected band, the background is greyed as on the curves chart, and both limits are written.
 */
class BandChartView(context: Context) : View(context) {
    enum class Mode { SOUND, MARGIN }

    /** What the chart shows; set before the data. */
    var mode = Mode.SOUND

    private var freqs = DoubleArray(0)
    private var sound = DoubleArray(0)
    private var margin = DoubleArray(0)

    /** Margin of each point (D53), drawn thin under the smallest margin in [Mode.MARGIN]. */
    var pointMargins: List<DoubleArray> = emptyList()

    /** Dips of the sound crossed by the band (D54): greyed like the outside, they are not corrected. */
    var gaps: List<Pair<Double, Double>> = emptyList()
    private var low = 20.0
    private var high = 20_000.0
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val d = context.dp(1).toFloat()

    fun set(freqsHz: DoubleArray, soundDb: DoubleArray, marginDb: DoubleArray, lowHz: Double, highHz: Double) {
        freqs = freqsHz; sound = soundDb; margin = marginDb; low = lowHz; high = highHz
        invalidate()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        val h = minOf((w * 0.62f).toInt(), (context.screenHeightPx() * 0.5f).toInt()).coerceAtLeast(context.dp(150))
        setMeasuredDimension(w, h)
    }

    override fun onDraw(c: Canvas) {
        p.pathEffect = null
        p.style = Paint.Style.FILL
        p.color = context.col(R.color.js_surface)
        c.drawRoundRect(RectF(d, d, width - d, height - d), 12 * d, 12 * d, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = context.col(R.color.js_divider)
        c.drawRoundRect(RectF(d, d, width - d, height - d), 12 * d, 12 * d, p)
        if (freqs.isEmpty() || margin.size != freqs.size) return
        val noise = if (mode == Mode.SOUND) BandExplanation.noiseDb(sound, margin) else DoubleArray(0)
        val (lo, hi) = range(noise)
        val s = ChartScale(44 * d, 22 * d, width - 16 * d, height - 28 * d, lo, hi)
        val threshold = BandExplanation.MIN_MARGIN_DB

        // Outside the corrected band: greyed, as on the curves chart.
        p.style = Paint.Style.FILL; p.color = context.col(R.color.js_chart_outband)
        if (low > s.fMin) c.drawRect(s.left, s.top, s.xOf(low), s.bottom, p)
        if (high < s.fMax) c.drawRect(s.xOf(high), s.top, s.right, s.bottom, p)
        for ((a, b) in gaps) c.drawRect(s.xOf(a), s.top, s.xOf(b) + d, s.bottom, p)
        grid(c, s)

        c.save()
        c.clipRect(s.left, s.top, s.right, s.bottom)
        // Gap filled column by column: green where the margin reaches the threshold, orange where it does not.
        val okFill = context.col(R.color.js_ok_soft)
        val lowFill = context.col(R.color.js_warn_soft)
        p.style = Paint.Style.FILL
        for (i in 0 until freqs.size - 1) {
            val ok = margin[i] >= threshold
            p.color = if (ok) okFill else lowFill
            val x0 = s.xOf(freqs[i]); val x1 = s.xOf(freqs[i + 1]) + 0.5f
            if (mode == Mode.SOUND) {
                c.drawRect(x0, s.yOf(sound[i]), x1, s.yOf(noise[i]), p)
            } else if (!ok) {
                c.drawRect(x0, s.yOf(threshold), x1, s.yOf(margin[i]), p)
            } else {
                c.drawRect(x0, s.yOf(margin[i]), x1, s.yOf(threshold), p)
            }
        }
        if (mode == Mode.SOUND) {
            line(c, s, sound, context.col(R.color.js_curve_before), 2.5f)
            line(c, s, noise, context.col(R.color.js_text2), 2f)
        } else {
            p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d; p.color = context.col(R.color.js_warn)
            p.pathEffect = DashPathEffect(floatArrayOf(6 * d, 4 * d), 0f)
            c.drawLine(s.left, s.yOf(threshold), s.right, s.yOf(threshold), p)
            p.pathEffect = null
            val thin = context.col(R.color.js_text2).let { (it and 0x00FFFFFF) or 0x66000000 }
            for (m in pointMargins) if (m.size == freqs.size) line(c, s, m, thin, 1.2f)
            line(c, s, margin, context.col(R.color.js_accent), 2.5f)
        }
        c.restore()

        // Limits of the corrected band: vertical lines and their values above the plot.
        p.textSize = 11 * d
        for ((f, align) in listOf(low to Paint.Align.RIGHT, high to Paint.Align.LEFT)) {
            if (f <= s.fMin * 1.01 || f >= s.fMax / 1.01) continue
            val x = s.xOf(f)
            p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d; p.color = context.col(R.color.js_text)
            c.drawLine(x, s.top, x, s.bottom, p)
            p.style = Paint.Style.FILL; p.textAlign = align
            c.drawText(hz(context, f), x + if (align == Paint.Align.LEFT) 3 * d else -3 * d, s.top - 6 * d, p)
        }
        if (mode == Mode.MARGIN) {
            p.style = Paint.Style.FILL; p.color = context.col(R.color.js_warn); p.textAlign = Paint.Align.LEFT
            c.drawText(context.getString(R.string.band_threshold), maxOf(s.left, s.xOf(low)) + 6 * d, s.yOf(threshold) - 5 * d, p)
        }
    }

    /** dB axis: multiples of 10 around the drawn curves, bounded so that the useful part stays readable. */
    private fun range(noise: DoubleArray): Pair<Double, Double> {
        val values = if (mode == Mode.SOUND) sound + noise else margin
        var lo = Double.POSITIVE_INFINITY
        var hi = Double.NEGATIVE_INFINITY
        for (v in values) if (v.isFinite()) { lo = minOf(lo, v); hi = maxOf(hi, v) }
        if (!lo.isFinite()) return 0.0 to 1.0
        return if (mode == Mode.SOUND) {
            (floor(lo / 10) * 10).coerceIn(-90.0, -30.0) to (ceil(hi / 10) * 10).coerceIn(10.0, 20.0)
        } else {
            (floor(lo / 10) * 10).coerceIn(-20.0, 0.0) to (ceil(hi / 10) * 10).coerceIn(40.0, 90.0)
        }
    }

    private fun grid(c: Canvas, s: ChartScale) {
        p.strokeWidth = 1f
        p.textSize = 11 * d
        p.fontFeatureSettings = "tnum"
        val gridColor = context.col(R.color.js_chart_grid)
        val ink = context.col(R.color.js_text2)
        var db = ceil(s.dbMin / 10) * 10
        while (db <= s.dbMax) {
            val y = s.yOf(db)
            p.style = Paint.Style.STROKE; p.color = gridColor
            c.drawLine(s.left, y, s.right, y, p)
            p.style = Paint.Style.FILL; p.color = ink; p.textAlign = Paint.Align.RIGHT
            c.drawText(String.format(Locale.getDefault(), "%.0f", db), s.left - 6 * d, y + 4 * d, p)
            db += 10.0
        }
        for (f in ChartScale.FREQ_TICKS) {
            val x = s.xOf(f)
            p.style = Paint.Style.STROKE; p.color = gridColor
            c.drawLine(x, s.top, x, s.bottom, p)
            p.style = Paint.Style.FILL; p.color = ink; p.textAlign = Paint.Align.CENTER
            c.drawText(ChartScale.freqLabel(f), x, s.bottom + 16 * d, p)
        }
        p.style = Paint.Style.STROKE; p.color = gridColor
        c.drawRect(s.left, s.top, s.right, s.bottom, p)
    }

    private fun line(c: Canvas, s: ChartScale, v: DoubleArray, color: Int, widthDp: Float) {
        path.reset()
        for (i in freqs.indices) {
            val x = s.xOf(freqs[i]); val y = s.yOf(v[i])
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        p.style = Paint.Style.STROKE; p.strokeWidth = widthDp * d; p.color = color; p.pathEffect = null
        c.drawPath(path, p)
    }

    companion object {
        /** Frequency for the text, in the language of the app: "99 Hz", "5 kHz", "12,5 kHz". */
        fun hz(c: Context, f: Double): String = if (f < 1000.0) String.format(Locale.getDefault(), "%.0f Hz", f)
            else c.getString(R.string.band_khz, String.format(Locale.getDefault(), if (f % 1000.0 < 50.0 || f % 1000.0 > 950.0) "%.0f" else "%.1f", f / 1000.0))
    }
}

/**
 * "Why the correction goes from … to …" card (D51): sound and noise chart, the cause of each limit in words, and a
 * "Details" button opening the margin chart. Without a margin curve (profile measured before D51, demo), only the
 * words. Hidden for an imported profile (nothing was measured).
 */
class BandCard(private val activity: Activity) {
    val view: LinearLayout = activity.card()
    private val title = activity.label(size = 18f, bold = true)
    private val chart = BandChartView(activity)
    private val legend = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val text = activity.label(size = 14f)
    private val note = activity.label(R.string.band_chart_note, 13f)
    private val details: Button = activity.button(R.string.band_details) { openDetails() }.also { it.asTextButton() }
    private var freqs = DoubleArray(0)
    private var margin: DoubleArray? = null
    private var points: Map<String, DoubleArray>? = null
    private var gaps: List<Pair<Double, Double>> = emptyList()
    private var low = 0.0
    private var high = 0.0

    init {
        view.addView(title)
        view.addView(chart, LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(8) })
        for ((kind, res) in listOf(0 to R.string.band_legend_sound, 1 to R.string.band_legend_noise,
            2 to R.string.band_legend_ok, 3 to R.string.band_legend_low)) {
            val row = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(Swatch(activity, kind))
            row.addView(activity.label(res, 13f).apply { setPadding(activity.dp(8), activity.dp(2), 0, activity.dp(2)) })
            legend.addView(row)
        }
        view.addView(legend, LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(4) })
        view.addView(note, LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(4) })
        view.addView(text, LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(8) })
        view.addView(details)
        view.visibility = View.GONE
    }

    fun set(r: RoomResult?) {
        if (r == null) { view.visibility = View.GONE; return }
        show(r.freqsHz, r.averageDb, r.marginDb, r.correctionLowHz, r.correctionHighHz,
            r.reliableLowHz.takeIf { it.isFinite() }, r.reliableHighHz.takeIf { it.isFinite() }, r.micCalibrated, oldProfile = false,
            pointMargins = r.pointMarginsDb, gaps = r.gapsHz, pointGaps = r.pointGapsHz)
    }

    fun set(c: Correction?) {
        if (c == null || c.mode == MeasureMode.IMPORT) { view.visibility = View.GONE; return }
        show(c.freqsHz, c.measuredDb, c.marginDb, c.correctionLowHz, c.correctionHighHz,
            c.reliableLowHz, c.reliableHighHz, BandExplanation.calibrated(c), oldProfile = c.marginDb == null,
            pointMargins = c.pointMarginsDb, gaps = c.gapsHz.orEmpty(), pointGaps = c.pointGapsHz.orEmpty())
    }

    private fun show(
        freqsHz: DoubleArray, soundDb: DoubleArray, marginDb: DoubleArray?, lowHz: Double, highHz: Double,
        reliableLowHz: Double?, reliableHighHz: Double?, calibrated: Boolean, oldProfile: Boolean,
        pointMargins: Map<String, DoubleArray>?,
        gaps: List<Pair<Double, Double>>, pointGaps: Map<String, List<Pair<Double, Double>>>,
    ) {
        // The card is part of the technical explanations: Expert mode only (D55).
        view.visibility = if (io.github.mpastilles.justeson.AppMode.expert(activity)) View.VISIBLE else View.GONE
        freqs = freqsHz; low = lowHz; high = highHz; this.gaps = gaps
        chart.gaps = gaps
        margin = marginDb?.takeIf { it.size == freqsHz.size }
        val a = activity
        title.text = a.getString(R.string.band_title, BandChartView.hz(a, lowHz), BandChartView.hz(a, highHz))
        val m = margin
        val withChart = m != null && soundDb.size == freqsHz.size
        if (withChart) chart.set(freqsHz, soundDb, m!!, lowHz, highHz)
        for (v in listOf(chart, legend, note, details)) v.visibility = if (withChart) View.VISIBLE else View.GONE
        val lowCause = BandExplanation.lowCause(lowHz, reliableLowHz, calibrated, freqsHz, m)
        val highCause = BandExplanation.highCause(highHz, reliableHighHz, calibrated, freqsHz, m)
        val lo = BandChartView.hz(a, lowHz)
        val hi = BandChartView.hz(a, highHz)
        val sb = StringBuilder()
        sb.append(a.getString(when (lowCause) {
            LowCause.SPEAKER -> R.string.band_low_speaker
            LowCause.NOISE -> R.string.band_low_noise
            LowCause.MICROPHONE -> if (calibrated) R.string.band_low_mic_cal else R.string.band_low_mic
        }, lo))
        sb.append("\n\n").append(a.getString(when (highCause) {
            HighCause.NOISE -> R.string.band_high_noise
            HighCause.MICROPHONE -> if (calibrated) R.string.band_high_mic_cal else R.string.band_high_mic
        }, hi))
        // Which point sets a noise limit, and where the limit would be without it (D53).
        points = pointMargins?.takeIf { m != null }
        val base = BandExplanation.baseBand(calibrated)
        if (lowCause == LowCause.NOISE) BandExplanation.lowLimiter(freqsHz, points, lowHz, base.first, pointGaps)?.let {
            sb.append("\n\n").append(limiterText(it, low = true))
        }
        if (highCause == HighCause.NOISE) BandExplanation.highLimiter(freqsHz, points, highHz, base.second, pointGaps)?.let {
            sb.append("\n\n").append(limiterText(it, low = false))
        }
        // Dips of the sound crossed (D54): where, at which seats, and why they are left alone.
        for ((gl, gh) in gaps) {
            val seats = pointGaps.filterValues { l -> l.any { it.second >= gl && it.first <= gh } }.keys.map { pointName(it) }
            val range = a.getString(R.string.band_gap_range, BandChartView.hz(a, gl), BandChartView.hz(a, gh))
            sb.append("\n\n").append(
                if (seats.isEmpty()) a.getString(R.string.band_gap, range)
                else a.getString(R.string.band_gap_seats, range, seats.joinToString(", ") { a.getString(R.string.band_quoted, it) }),
            )
        }
        if (lowCause == LowCause.NOISE || highCause == HighCause.NOISE) sb.append("\n\n").append(a.getString(R.string.band_noise_tip))
        if (oldProfile) sb.append("\n\n").append(a.getString(R.string.band_no_chart))
        text.text = sb.toString()
    }

    private fun pointName(key: String): String = runCatching {
        activity.getString(io.github.mpastilles.justeson.flow.PositionId.valueOf(key).labelRes())
    }.getOrDefault(key)

    private fun limiterText(l: BandExplanation.Limiter, low: Boolean): String {
        val a = activity
        val name = pointName(l.name)
        val without = l.withoutHz
        return when {
            !l.alone -> a.getString(R.string.band_limiter_many, name)
            without == null -> a.getString(if (low) R.string.band_limiter_free_low else R.string.band_limiter_free_high, name)
            else -> a.getString(if (low) R.string.band_limiter_gain_low else R.string.band_limiter_gain_high, name, BandChartView.hz(a, without))
        }
    }

    private fun openDetails() {
        val m = margin ?: return
        val a = activity
        val col = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(a.dp(20), a.dp(8), a.dp(20), a.dp(8))
        }
        col.addView(BandChartView(a).also {
            it.mode = BandChartView.Mode.MARGIN
            it.pointMargins = points?.values?.toList().orEmpty()
            it.gaps = gaps
            it.set(freqs, DoubleArray(freqs.size), m, low, high)
        })
        if (points != null) col.addView(a.label(R.string.band_details_points, 13f).apply { setPadding(0, a.dp(6), 0, 0) })
        col.addView(a.label(R.string.band_details_text, 14f).apply { setPadding(0, a.dp(12), 0, 0) })
        AlertDialog.Builder(a)
            .setTitle(R.string.band_details_title)
            .setView(ScrollView(a).apply { addView(col) })
            .setPositiveButton(R.string.guide_ok, null)
            .show()
    }

    /** Legend sample: 0 sound line, 1 noise line, 2 green fill, 3 orange fill. */
    private class Swatch(context: Context, private val kind: Int) : View(context) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(context.dp(32), context.dp(20))
        override fun onDraw(c: Canvas) {
            val d = context.dp(1).toFloat()
            val y = height / 2f
            when (kind) {
                0, 1 -> {
                    p.style = Paint.Style.STROKE
                    p.strokeWidth = (if (kind == 0) 2.5f else 2f) * d
                    p.color = context.col(if (kind == 0) R.color.js_curve_before else R.color.js_text2)
                    c.drawLine(2 * d, y, width - 2 * d, y, p)
                }
                else -> {
                    p.style = Paint.Style.FILL
                    p.color = context.col(if (kind == 2) R.color.js_ok_soft else R.color.js_warn_soft)
                    c.drawRect(2 * d, y - 6 * d, width - 2 * d, y + 6 * d, p)
                    p.style = Paint.Style.STROKE; p.strokeWidth = d
                    p.color = context.col(if (kind == 2) R.color.js_ok else R.color.js_warn)
                    c.drawRect(2 * d, y - 6 * d, width - 2 * d, y + 6 * d, p)
                }
            }
        }
    }
}
