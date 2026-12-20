// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import java.util.Locale
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Reading of imported files (sprint 5, US-14 to US-16): text only, no disk access.
 *
 * Formats:
 * - frequency response CSV / TXT (AutoEq, Squiglink, REW, FRD, own measurement): separators ","
 *   ";" tab or spaces, decimal comma, headers, comments (`*`, `#`, `;`, `//`);
 *   level column = column named raw / spl / db / magnitude / level, otherwise the 1st numeric
 *   column after the frequency;
 * - ParametricEQ.txt (Equalizer APO / AutoEq): `Preamp:` and `Filter N: ON PK|LSC|HSC|LS|HS Fc … Gain … Q …`
 *   (unsupported types ignored with a warning);
 * - microphone calibration (.cal / .txt, UMIK type): optional `"Sens Factor =…dB"` line, then
 *   frequency / dB pairs.
 *
 * Responses and calibrations are brought onto the 1/48-octave 20 Hz–20 kHz grid: linear
 * interpolation in log-frequency, average of the points when the measurement is denser than the grid
 * (REW exports with linear steps), level held (without extrapolation) beyond the data, with a
 * warning. Points outside 20 Hz–20 kHz are ignored. Responses normalized to 0 dB at 1 kHz;
 * calibrations keep their level (only the shape matters, the measurement being normalized afterwards).
 */
class TextFileImporter : FileImporter {

    override fun detect(fileName: String, text: String): ImportFormat? {
        if (text.length > MAX_CHARS) return null
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.take(4000).toList()
        if (lines.any { PREAMP.matches(it) || FILTER.containsMatchIn(it) }) return ImportFormat.PARAMETRIC_EQ
        if (lines.any { it.contains("sens factor", ignoreCase = true) } || ext == "cal") return ImportFormat.MIC_CALIBRATION
        if (lines.any { it.startsWith("*") && (it.contains("REW", ignoreCase = false) || it.contains("Freq(Hz)", ignoreCase = true)) }) {
            return ImportFormat.REW
        }
        val table = runCatching { parseTable(lines) }.getOrNull() ?: return null
        if (table.points.size < MIN_POINTS) return null
        return if (ext == "frd") ImportFormat.FRD else ImportFormat.FREQUENCY_RESPONSE
    }

    override fun import(fileName: String, text: String, hint: ImportFormat?): ImportResult {
        if (text.length > MAX_CHARS) {
            return failure(ImportIssue.TooBig(text.length / 1024, MAX_CHARS / 1024))
        }
        if (text.isBlank()) return failure(ImportIssue.Empty)
        val format = hint ?: detect(fileName, text)
            ?: return failure(ImportIssue.UnknownFormat)
        return try {
            when (format) {
                ImportFormat.PARAMETRIC_EQ -> parseParametricEq(text)
                ImportFormat.MIC_CALIBRATION -> parseCalibration(text)
                else -> parseResponse(format, text)
            }
        } catch (e: ImportException) {
            failure(e.issue)
        }
    }

    // --- Frequency response ---

    private fun parseResponse(format: ImportFormat, text: String): ImportResult {
        val warnings = mutableListOf<ImportIssue>()
        val table = parseTable(lines(text))
        warnings += table.warnings
        val r = toGrid(table.points, warnings, ImportIssue.Subject.MEASUREMENT)
        if (1_000.0 < table.points.first().first || 1_000.0 > table.points.last().first) {
            throw ImportException(ImportIssue.NoCover1k(table.points.first().first, table.points.last().first))
        }
        val normalized = r.offset(-r.valueAt(1_000.0))
        // Covered range: the file's ends, unless they are within the edge tolerance of the grid.
        val first = table.points.first().first
        val last = table.points.last().first
        val lo = if (log2(first / GRID_LO) > EDGE_TOLERANCE_OCT) first else GRID_LO
        val hi = if (log2(GRID_HI / last) > EDGE_TOLERANCE_OCT) last else GRID_HI
        return ImportResult.Response(format, normalized, warnings.map { it.french }, warnings, lo, hi)
    }

    // --- Microphone calibration ---

    private fun parseCalibration(text: String): ImportResult {
        val warnings = mutableListOf<ImportIssue>()
        var sensitivity: Double? = null
        val kept = mutableListOf<String>()
        for (line in lines(text)) {
            val m = SENS.find(line)
            if (m != null) {
                sensitivity = m.groupValues[1].replace(',', '.').toDoubleOrNull()
                continue
            }
            kept += line
        }
        val table = parseTable(kept)
        warnings += table.warnings
        val maxAbs = table.points.maxOf { abs(it.second) }
        if (maxAbs > 30.0) {
            throw ImportException(ImportIssue.CalibrationInvalid(maxAbs))
        }
        val r = toGrid(table.points, warnings, ImportIssue.Subject.CALIBRATION)
        return ImportResult.Calibration(
            r, sensitivity, warnings.map { it.french }, warnings,
            coverageLowHz = table.points.first().first, coverageHighHz = table.points.last().first,
        )
    }

    // --- ParametricEQ.txt ---

    private fun parseParametricEq(text: String): ImportResult {
        val warnings = mutableListOf<ImportIssue>()
        var preamp: Double? = null
        val filters = mutableListOf<EqFilter>()
        var channelWarned = false
        for (line in lines(text)) {
            if (line.startsWith("#") || line.startsWith("//")) continue
            val p = PREAMP.matchEntire(line)
            if (p != null) {
                val v = number(p.groupValues[1]) ?: throw ImportException(ImportIssue.PreampUnreadable(line))
                preamp = (preamp ?: 0.0) + v
                continue
            }
            if (line.startsWith("preamp", ignoreCase = true)) throw ImportException(ImportIssue.PreampUnreadable(line))
            if (line.startsWith("Channel", ignoreCase = true) && !channelWarned) {
                warnings += ImportIssue.ChannelIgnored
                channelWarned = true
                continue
            }
            val m = FILTER.find(line) ?: continue
            val label = m.groupValues[1].trim().ifEmpty { "${filters.size + 1}" }
            if (m.groupValues[2].equals("OFF", ignoreCase = true)) continue
            val rest = line.substring(m.range.last + 1).trim()
            val typeCode = rest.substringBefore(' ').uppercase(Locale.ROOT)
            val params = rest.substringAfter(' ', "")
            val type = when (typeCode) {
                "PK", "PEQ", "MODAL" -> FilterType.PEAKING
                "LSC", "LS" -> FilterType.LOW_SHELF
                "HSC", "HS" -> FilterType.HIGH_SHELF
                else -> {
                    warnings += ImportIssue.FilterTypeIgnored(label, typeCode)
                    continue
                }
            }
            val fc = param(params, "Fc")
            val gain = param(params, "Gain")
            if (fc == null || gain == null) throw ImportException(ImportIssue.FilterUnreadable(label, line))
            if (fc !in 10.0..MAX_FILTER_HZ) throw ImportException(ImportIssue.FilterFreqOut(label, fc, MAX_FILTER_HZ))
            if (abs(gain) > 30.0) throw ImportException(ImportIssue.FilterGainOut(label, gain))
            val q = param(params, "Q")
                ?: param(params, "BW Oct")?.let { bw -> sqrt(2.0.pow(bw)) / (2.0.pow(bw) - 1.0) }
                ?: if (type == FilterType.PEAKING) throw ImportException(ImportIssue.FilterQMissing(label)) else SHELF_DEFAULT_Q
            if (!(q > 0.0 && q <= 50.0)) throw ImportException(ImportIssue.FilterQInvalid(label, q))
            // "LS 6dB" / "HS 12dB" (Equalizer APO): fixed slope, approximated by a shelf of given Q.
            if (SLOPE.containsMatchIn(params)) warnings += ImportIssue.FilterSlope(label)
            filters += EqFilter(type, fc, gain, q)
        }
        if (filters.isEmpty() && preamp == null) throw ImportException(ImportIssue.NoFilter)
        if (filters.size > MAX_FILTERS) throw ImportException(ImportIssue.TooManyFilters(filters.size, MAX_FILTERS))
        val profile = EqProfile(preamp ?: 0.0, filters, PROFILE_SAMPLE_RATE)
        // Anti-clipping: the preamp must cover the largest cumulative gain of the filters.
        val grid = LogGrid.create()
        val maxGain = profile.filtersResponseDb(grid).maxOrNull() ?: 0.0
        val needed = -kotlin.math.ceil(max(maxGain, 0.0) * 10.0) / 10.0
        val finalProfile = if (profile.preampDb > needed + 0.05) {
            warnings += if (preamp == null) ImportIssue.PreampAdded(needed) else ImportIssue.PreampRaised(profile.preampDb, needed)
            profile.copy(preampDb = needed)
        } else profile
        return ImportResult.Profile(finalProfile, warnings.map { it.french }, warnings)
    }

    private fun param(params: String, name: String): Double? {
        val m = Regex("(?i)\\b${Regex.escape(name)}\\s*[:=]?\\s*([-+]?[0-9]+(?:[.,][0-9]+)?)").find(params) ?: return null
        return number(m.groupValues[1])
    }

    // --- Generic numeric table ---

    private class Table(val points: List<Pair<Double, Double>>, val warnings: List<ImportIssue>)

    private fun lines(text: String) = text.lineSequence().map { it.trim().trimStart('\uFEFF') }.filter { it.isNotEmpty() }.toList()

    private fun isComment(line: String) =
        line.startsWith("*") || line.startsWith("#") || line.startsWith(";") || line.startsWith("//") || line.startsWith("\"")

    /**
     * Reads the frequency / level lines. Decimal comma recognized if no data line has a
     * decimal point and the lines split into at least two numbers without the comma.
     */
    private fun parseTable(allLines: List<String>): Table {
        val warnings = mutableListOf<ImportIssue>()
        // Comment lines that look like a header (REW: "* Freq(Hz) SPL(dB) Phase(degrees)").
        var header: List<String>? = null
        val data = mutableListOf<String>()
        for (line in allLines) {
            if (isComment(line)) {
                val body = line.trimStart('*', '#', ';', '/', '"', ' ')
                if (data.isEmpty() && looksLikeHeader(body)) header = splitAny(body)
                continue
            }
            data += line
        }
        if (data.isEmpty()) throw ImportException(ImportIssue.NoData)
        val decimalComma = data.none { DOT_DECIMAL.containsMatchIn(it) } &&
            data.count { l -> l.contains(',') && l.split(WS_SEMI_TAB).count { number(it) != null } >= 2 } >= data.size / 2 &&
            data.any { it.contains(',') }
        val splitter = if (decimalComma) WS_SEMI_TAB else ANY_SEP
        var freqCol = 0
        var valueCol = -1
        var skipped = 0
        val points = ArrayList<Pair<Double, Double>>()
        var headerSeen = header != null
        header?.let { h -> pickColumns(h)?.let { (f, v) -> freqCol = f; valueCol = v } }
        for (line in data) {
            val tokens = line.split(splitter).map { it.trim() }.filter { it.isNotEmpty() }
            val nums = tokens.map { number(it, decimalComma) }
            if (nums.count { it != null } < 2 || nums[0] == null) {
                // Header line (before the data) or stray line.
                if (points.isEmpty() && !headerSeen && tokens.any { t -> t.any { it.isLetter() } }) {
                    pickColumns(tokens)?.let { (f, v) -> freqCol = f; valueCol = v }
                    headerSeen = true
                } else skipped++
                continue
            }
            val f = nums.getOrNull(freqCol)
            val vIdx = if (valueCol >= 0) valueCol else (freqCol + 1 until nums.size).firstOrNull { nums[it] != null } ?: -1
            val v = nums.getOrNull(vIdx)
            if (f == null || v == null || !f.isFinite() || !v.isFinite()) { skipped++; continue }
            if (points.size >= MAX_POINTS) throw ImportException(ImportIssue.TooManyLines(MAX_POINTS))
            points += f to v
        }
        if (skipped > 0) warnings += ImportIssue.SkippedLines(skipped)
        if (points.isEmpty()) throw ImportException(ImportIssue.NoReadableLine)
        if (points.any { it.first <= 0.0 }) throw ImportException(ImportIssue.BadFrequency)
        if (points.any { abs(it.second) > 250.0 }) throw ImportException(ImportIssue.BadLevel)
        // Sorting and removal of duplicate frequencies.
        val sorted = points.sortedBy { it.first }
        val unique = ArrayList<Pair<Double, Double>>(sorted.size)
        for (p in sorted) if (unique.isEmpty() || p.first > unique.last().first) unique += p
        if (unique.size < sorted.size) warnings += ImportIssue.DuplicateFreqs(sorted.size - unique.size)
        val inBand = unique.filter { it.first in GRID_LO..GRID_HI }
        val outside = unique.size - inBand.size
        if (outside > 0) warnings += ImportIssue.OutOfBand(outside)
        if (inBand.size < MIN_POINTS) {
            throw ImportException(ImportIssue.TooFewPoints(inBand.size, MIN_POINTS))
        }
        return Table(inBand, warnings)
    }

    private fun looksLikeHeader(s: String): Boolean {
        val l = s.lowercase(Locale.ROOT)
        return (l.contains("freq") || l.contains("hz")) && splitAny(s).size >= 2
    }

    private fun splitAny(s: String) = s.split(ANY_SEP).map { it.trim() }.filter { it.isNotEmpty() }

    /** Columns (frequency, level) from the header names, or null. */
    private fun pickColumns(names: List<String>): Pair<Int, Int>? {
        val low = names.map { it.lowercase(Locale.ROOT) }
        val f = low.indexOfFirst { it.startsWith("freq") || it.startsWith("fréq") || it == "hz" || it.startsWith("f(") || it == "f" }.takeIf { it >= 0 } ?: 0
        val v = low.indices.firstOrNull { i ->
            i != f && VALUE_NAMES.any { n -> low[i] == n || low[i].startsWith("$n(") || low[i].startsWith("$n ") || low[i].startsWith("${n}_") }
        } ?: low.indices.firstOrNull { i -> i != f && low[i].contains("db") && !low[i].contains("phase") } ?: -1
        return f to v
    }

    private fun number(s: String, decimalComma: Boolean = true): Double? {
        val t = s.trim().trim('"', '\'')
        val n = if (decimalComma) t.replace(',', '.') else t
        if (!NUMBER.matches(n)) return null
        return n.toDoubleOrNull()
    }

    /** Brings points (sorted, within 20 Hz–20 kHz) onto the grid; outside their range, the edge value is extended (flagged by a warning). */
    private fun toGrid(points: List<Pair<Double, Double>>, warnings: MutableList<ImportIssue>, what: ImportIssue.Subject): FrequencyResponse {
        val grid = LogGrid.create()
        val src = FrequencyResponse(DoubleArray(points.size) { points[it].first }, DoubleArray(points.size) { points[it].second })
        val first = src.freqs.first()
        val last = src.freqs.last()
        if (log2(first / GRID_LO) > EDGE_TOLERANCE_OCT) warnings += ImportIssue.StartsAt(what, first)
        if (log2(GRID_HI / last) > EDGE_TOLERANCE_OCT) warnings += ImportIssue.EndsAt(what, last)
        val half = 1.0 / 96.0
        val out = DoubleArray(grid.size) { i ->
            // Data denser than the grid: average of the points of the bin (±1/96 octave).
            val lo = grid[i] * 2.0.pow(-half)
            val hi = grid[i] * 2.0.pow(half)
            var s = 0.0
            var c = 0
            var k = lowerBound(src.freqs, lo)
            while (k < src.size && src.freqs[k] < hi) { s += src.db[k]; c++; k++ }
            if (c >= 2) s / c else src.valueAt(grid[i])
        }
        return FrequencyResponse(grid, out)
    }

    private fun lowerBound(a: DoubleArray, x: Double): Int {
        var lo = 0
        var hi = a.size
        while (lo < hi) { val mid = (lo + hi) ushr 1; if (a[mid] < x) lo = mid + 1 else hi = mid }
        return lo
    }

    private class ImportException(val issue: ImportIssue) : Exception(issue.french)

    private fun failure(issue: ImportIssue) = ImportResult.Failure(issue.french, issue = issue)

    companion object {
        /** Maximum text size (≈ 2 MB): a text measurement weighs a few tens of KB, a raw REW export ≈ 1 MB. */
        const val MAX_CHARS = 2_000_000
        const val MAX_POINTS = 200_000
        const val MIN_POINTS = 10
        const val MAX_FILTERS = 20
        /** Sample rate of imported profiles (that of the whole engine). */
        const val PROFILE_SAMPLE_RATE = 48_000
        private const val MAX_FILTER_HZ = 0.45 * PROFILE_SAMPLE_RATE
        private const val SHELF_DEFAULT_Q = 0.71
        private const val GRID_LO = 20.0
        private const val GRID_HI = 20_000.0
        /** Deviation tolerated at the grid edges before warning (octave). */
        private const val EDGE_TOLERANCE_OCT = 1.0 / 24.0
        private val VALUE_NAMES = listOf("raw", "spl", "db", "magnitude", "level", "gain", "amplitude", "mag", "value", "response")
        private val PREAMP = Regex("(?i)^\\s*preamp\\s*:\\s*([-+]?[0-9]+(?:[.,][0-9]+)?)\\s*(db)?\\s*$")
        private val FILTER = Regex("(?i)^\\s*filter\\s*([0-9]*)\\s*:\\s*(ON|OFF)\\b")
        private val SLOPE = Regex("(?i)^[0-9]+\\s*dB\\b")
        private val SENS =Regex("(?i)sens(?:itivity)?\\s*factor\\s*[=:]\\s*([-+]?[0-9]+(?:[.,][0-9]+)?)")
        private val NUMBER = Regex("[-+]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][-+]?[0-9]+)?")
        private val DOT_DECIMAL = Regex("[0-9]\\.[0-9]")
        private val WS_SEMI_TAB = Regex("[;\\t ]+")
        private val ANY_SEP = Regex("[;,\\t ]+")


    }
}
