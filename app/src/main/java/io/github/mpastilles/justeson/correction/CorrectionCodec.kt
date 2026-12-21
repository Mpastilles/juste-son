// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.correction

import io.github.mpastilles.justeson.dsp.EqFilter
import io.github.mpastilles.justeson.dsp.EqProfile
import io.github.mpastilles.justeson.dsp.FilterType
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.TargetKind
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * In-house text format of the saved correction (one "key=value" line per field), readable and without
 * Android dependency: testable on the JVM. [decode] returns null for any unreadable or inconsistent content.
 */
object CorrectionCodec {
    private const val HEADER = "justeson-correction 1"

    fun encode(c: Correction): String = buildString {
        append(HEADER).append('\n')
        line("intensity", c.intensity)
        line("active", c.active)
        line("target", c.target.name)
        line("mode", c.mode.name)
        line("low", c.correctionLowHz)
        line("high", c.correctionHighHz)
        line("rmsBefore", c.rmsErrorBeforeDb)
        line("edited", c.edited)
        c.outputName?.let { line("output", URLEncoder.encode(it, "UTF-8")) }
        line("created", c.createdAtMs)
        line("pointCount", c.pointCount)
        profile("", c.profile)
        c.originalProfile?.let { profile("orig", it) }
        line("freqs", c.freqsHz.joinToString(","))
        line("measured", c.measuredDb.joinToString(","))
        line("targetDb", c.targetDb.joinToString(","))
        c.designInputDb?.let { line("designInput", it.joinToString(",")) }
        c.stdDevDb?.let { line("stdDev", it.joinToString(",")) }
        // Sprint 7: optional lines (absent from an old file).
        if (c.reliableLowHz != null && c.reliableHighHz != null) {
            line("reliableLow", c.reliableLowHz)
            line("reliableHigh", c.reliableHighHz)
        }
        c.micCalibrated?.let { line("micCalibrated", it) }
        c.referenceLevelDb?.takeIf { it.isFinite() }?.let { line("referenceLevel", it) }
        // 0.1 dB is plenty for a chart and keeps the file small; rounded down so that a margin under 20 dB stays under.
        c.pointWeights?.takeIf { it.isNotEmpty() }?.let { line("pointWeights", io.github.mpastilles.justeson.flow.PointWeights.encode(it)) }
        c.marginDb?.let { m -> line("noiseMargin", m.joinToString(",") { String.format(java.util.Locale.ROOT, "%.1f", Math.floor(it * 10) / 10) }) }
        // One line per point (D53): "NAME;v,v,…", same rounding.
        c.pointMarginsDb?.forEach { (k, m) -> line("pointMargin", k + ";" + m.joinToString(",") { String.format(java.util.Locale.ROOT, "%.1f", Math.floor(it * 10) / 10) }) }
        // Dips of the sound crossed (D54): one line per dip "low,high", and per point "NAME;low,high". Kept to the Hz
        // (rounded outwards) so that a saved dip still covers the measured one.
        c.gapsHz?.forEach { line("gap", gapText(it)) }
        c.pointGapsHz?.forEach { (k, l) -> l.forEach { line("pointGap", k + ";" + gapText(it)) } }
    }

    private fun StringBuilder.line(k: String, v: Any) { append(k).append('=').append(v).append('\n') }

    private fun gapText(g: Pair<Double, Double>) = "${Math.floor(g.first).toLong()},${Math.ceil(g.second).toLong()}"

    /** "low,high" → dip, or null if unreadable or inconsistent. */
    private fun gapOf(s: String): Pair<Double, Double>? {
        val p = s.split(',')
        if (p.size != 2) return null
        val lo = p[0].toDoubleOrNull() ?: return null
        val hi = p[1].toDoubleOrNull() ?: return null
        return if (lo.isFinite() && hi.isFinite() && lo > 0 && hi >= lo) lo to hi else null
    }

    private fun StringBuilder.profile(prefix: String, p: EqProfile) {
        line(if (prefix.isEmpty()) "preamp" else "${prefix}Preamp", p.preampDb)
        line(if (prefix.isEmpty()) "sampleRate" else "${prefix}SampleRate", p.sampleRate)
        for (f in p.filters) line(if (prefix.isEmpty()) "filter" else "${prefix}Filter", "${f.type.name},${f.freqHz},${f.gainDb},${f.q}")
    }

    fun decode(text: String): Correction? = try {
        parse(text)
    } catch (e: Exception) {
        null
    }

    private fun parse(text: String): Correction? {
        val lines = text.lines().filter { it.isNotBlank() }
        if (lines.firstOrNull()?.trim() != HEADER) return null
        val single = HashMap<String, String>()
        val filters = ArrayList<String>()
        val origFilters = ArrayList<String>()
        val pointMargins = ArrayList<String>()
        val gaps = ArrayList<String>()
        val pointGaps = ArrayList<String>()
        for (l in lines.drop(1)) {
            val i = l.indexOf('=')
            if (i <= 0) return null
            val k = l.substring(0, i)
            val v = l.substring(i + 1)
            when (k) {
                "filter" -> filters.add(v)
                "origFilter" -> origFilters.add(v)
                "pointMargin" -> pointMargins.add(v)
                "gap" -> gaps.add(v)
                "pointGap" -> pointGaps.add(v)
                else -> single[k] = v
            }
        }
        fun req(k: String) = single[k] ?: throw IllegalArgumentException(k)
        fun arr(k: String): DoubleArray {
            val s = single[k] ?: throw IllegalArgumentException(k)
            return DoubleArray(if (s.isEmpty()) 0 else s.split(',').size).also { out ->
                if (s.isNotEmpty()) s.split(',').forEachIndexed { i, x -> out[i] = x.toDouble() }
            }
        }
        fun filter(s: String): EqFilter {
            val p = s.split(',')
            require(p.size == 4)
            return EqFilter(FilterType.valueOf(p[0]), p[1].toDouble(), p[2].toDouble(), p[3].toDouble())
        }
        fun profile(preKey: String, rateKey: String, fs: List<String>): EqProfile {
            val rate = single[rateKey]?.toInt() ?: 48_000
            return EqProfile(single.getValue(preKey).toDouble(), fs.map { filter(it) }, rate)
        }

        val freqs = arr("freqs")
        val measured = arr("measured")
        val target = arr("targetDb")
        if (freqs.isEmpty() || freqs.size != measured.size || freqs.size != target.size) return null
        if ((freqs + measured + target).any { it.isNaN() || it.isInfinite() }) return null
        val intensity = req("intensity").toDouble()
        if (!(intensity in 0.0..1.0)) return null
        val profile = profile("preamp", "sampleRate", filters)
        // Curves of the recalculation (sprint 7): optional; ignored if absent or inconsistent.
        fun optArr(k: String): DoubleArray? = if (!single.containsKey(k)) null
            else runCatching { arr(k) }.getOrNull()?.takeIf { a -> a.size == freqs.size && a.all { it.isFinite() } }
        // Reliable band (sprint 7): optional; ignored (no restriction) if absent or inconsistent.
        val relLo = single["reliableLow"]?.toDoubleOrNull()
        val relHi = single["reliableHigh"]?.toDoubleOrNull()
        val reliable = relLo != null && relHi != null && relLo.isFinite() && relHi.isFinite() && relLo > 0 && relHi > relLo
        val orig = if (single.containsKey("origPreamp")) profile("origPreamp", "origSampleRate", origFilters) else null
        val c = Correction(
            profile = profile,
            intensity = intensity,
            active = parseBool(req("active")) ?: return null,
            target = TargetKind.valueOf(req("target")),
            mode = MeasureMode.valueOf(req("mode")),
            freqsHz = freqs, measuredDb = measured, targetDb = target,
            correctionLowHz = req("low").toDouble(),
            correctionHighHz = req("high").toDouble(),
            rmsErrorBeforeDb = req("rmsBefore").toDouble(),
            edited = parseBool(req("edited")) ?: return null,
            outputName = single["output"]?.let { URLDecoder.decode(it, "UTF-8") },
            createdAtMs = req("created").toLong(),
            originalProfile = orig,
            pointCount = single["pointCount"]?.toInt() ?: 0,
            designInputDb = optArr("designInput"),
            stdDevDb = optArr("stdDev"),
            reliableLowHz = if (reliable) relLo else null,
            reliableHighHz = if (reliable) relHi else null,
            micCalibrated = single["micCalibrated"]?.let { parseBool(it) },
            // Reference level (sprint 7): optional; absent or unreadable → no volume check.
            referenceLevelDb = single["referenceLevel"]?.toDoubleOrNull()?.takeIf { it.isFinite() },
            // Margin over the noise (D51): optional; absent or inconsistent → no chart.
            marginDb = optArr("noiseMargin"),
            // Weights of the points (D52): optional; absent or unreadable → default weights.
            pointWeights = single["pointWeights"]?.let { io.github.mpastilles.justeson.flow.PointWeights.decode(it) },
            // Margins of the points (D53): optional; an unreadable line is left out.
            pointMarginsDb = pointMargins.mapNotNull { s ->
                val i = s.indexOf(';')
                if (i <= 0) return@mapNotNull null
                val v = runCatching { s.substring(i + 1).split(',').map { it.toDouble() }.toDoubleArray() }.getOrNull()
                v?.takeIf { a -> a.size == freqs.size && a.all { it.isFinite() } }?.let { s.substring(0, i) to it }
            }.toMap().takeIf { it.isNotEmpty() },
            // Dips crossed (D54): optional; an unreadable line is left out.
            gapsHz = gaps.mapNotNull { gapOf(it) }.takeIf { it.isNotEmpty() },
            pointGapsHz = pointGaps.mapNotNull { s ->
                val i = s.indexOf(';')
                if (i <= 0) null else gapOf(s.substring(i + 1))?.let { s.substring(0, i) to it }
            }.groupBy({ it.first }, { it.second }).takeIf { it.isNotEmpty() },
        )
        if (!c.profile.preampDb.isFinite() || c.profile.filters.any { !it.gainDb.isFinite() }) return null
        return c
    }

    private fun parseBool(s: String): Boolean? = when (s) { "true" -> true; "false" -> false; else -> null }
}
