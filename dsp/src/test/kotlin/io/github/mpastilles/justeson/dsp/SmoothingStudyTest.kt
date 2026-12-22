// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Study (22/12/2026), no effect on the app: what the smoothing loses by averaging a few interpolated values of the
 * 1/48-octave grid ([FrequencyResponse.fromImpulse], [Smoothing]) instead of every FFT line of the window.
 * Written before D64 and the reason for it: since then the app's response IS the "cellules" variant, and "actuel"
 * equals it. Also lists the dips that make points refused (LOW_SNR), for the width limit of D54.
 *
 * Skipped unless STUDY_OUT gives the file to write; STUDY_EXTRA: folder of recordings added to points/reel.
 */
class SmoothingStudyTest {

    private val grid = LogGrid.create()
    private val fs = 48_000

    /** Power spectrum of a windowed response with its running integral: exact average over any interval. */
    private class Spectrum(val power: DoubleArray, val binHz: Double) {
        private val sum = DoubleArray(power.size).also { for (i in 1 until power.size) it[i] = it[i - 1] + 0.5 * (power[i - 1] + power[i]) }
        private fun integral(f: Double): Double {
            val x = (f / binHz).coerceIn(0.0, (power.size - 1).toDouble())
            val k = x.toInt().coerceAtMost(power.size - 2)
            val t = x - k
            return sum[k] + t * power[k] + 0.5 * t * t * (power[k + 1] - power[k])
        }
        fun mean(lo: Double, hi: Double) = (integral(hi) - integral(lo)) * binHz / (hi - lo)
        fun window(f: Double, octaves: Double) = mean(f * 2.0.pow(-octaves / 2), f * 2.0.pow(octaves / 2))
        /** One value per grid cell: average of all that falls in it (candidate for fromImpulse). */
        fun cells(g: DoubleArray) = FrequencyResponse(g, DoubleArray(g.size) { FrequencyResponse.powerToDb(window(g[it], 1.0 / 48)) })
    }

    private fun spectrum(irs: List<ImpulseResponse>): Spectrum {
        val n = 65_536
        val p = DoubleArray(n / 2 + 1)
        for (ir in irs) {
            val re = ir.samples.copyOf(n)
            val im = DoubleArray(n)
            Fft.transform(re, im)
            for (k in p.indices) p[k] += (re[k] * re[k] + im[k] * im[k]) / irs.size
        }
        return Spectrum(p, fs.toDouble() / n)
    }

    private class Rec(val name: String, val a: PointAnalysis, val spectrum: Spectrum)

    private fun load(f: File): Rec? {
        val wav = Wav.read(f.readBytes())
        val (plan, start) = SweepPlan.fromComment(wav.comment) ?: return null
        val a = PointAnalyzer(plan).analyse(wav.samples, start)
        if (a.sweepResponses.isEmpty()) return null
        val c = PointAnalysisConfig()
        fun sec(s: Double) = (s * fs).roundToInt()
        val length = sec(0.1) + sec(plan.maxLatencyS) + plan.sweepLength + sec(0.5)
        val inverse = SweepInverse.cached(plan.sweep, Fft.nextPowerOfTwo(length))
        val irs = a.keptSweeps.map { k ->
            val from = start + plan.sweepStart(k) - sec(0.1)
            val raw = inverse.deconvolve(wav.samples, from, length)
            Deconvolution.extractAt(raw, fs, a.arrivals[k] - from, c.irPreMs, c.irFadeInMs, c.irLengthMs).also {
                // Same response as the app's: the study really bears on what the app computes.
                val r = FrequencyResponse.fromImpulse(it, grid)
                assertTrue(grid.indices.all { i -> grid[i] !in 40.0..16_000.0 || abs(r.db[i] - a.sweepResponses[k].db[i]) < 1e-3 }, f.name)
            }
        }
        return Rec(f.name.removePrefix("point-").removeSuffix(".wav"), a, spectrum(irs))
    }

    private val bands = listOf(40.0 to 300.0, 300.0 to 5_000.0, 5_000.0 to 16_000.0)

    private class Stat { var s = 0.0; var n = 0; var m = 0.0
        fun add(d: Double) { s += d * d; n++; m = max(m, abs(d)) }
        override fun toString() = String.format(Locale.ROOT, "%.2f / %.2f", sqrt(s / max(n, 1)), m) }

    /** Reference: average of all the FFT lines of the smoothing window. */
    private fun reference(s: Spectrum, fraction: (Double) -> Double) =
        FrequencyResponse(grid, DoubleArray(grid.size) { FrequencyResponse.powerToDb(s.window(grid[it], 1.0 / fraction(grid[it]))) })

    private fun compare(stats: List<Stat>, a: FrequencyResponse, b: FrequencyResponse) {
        val x = a.normalized(); val y = b.normalized()
        for (i in grid.indices) bands.forEachIndexed { k, (lo, hi) -> if (grid[i] >= lo && grid[i] < hi) stats[k].add(x.db[i] - y.db[i]) }
    }

    private fun stats() = bands.map { Stat() }

    @Test fun study() {
        val out = System.getenv("STUDY_OUT")?.ifEmpty { null } ?: return
        val dirs = listOfNotNull(javaClass.getResource("/points/reel")?.let { File(it.toURI()) }, System.getenv("STUDY_EXTRA")?.let(::File))
        val recs = dirs.flatMap { it.listFiles { f -> f.name.endsWith(".wav") }.orEmpty().toList() }.sortedBy { it.name }.mapNotNull(::load)
        val o = StringBuilder()
        fun p(s: String) { o.append(s).append('\n') }
        val display = { _: Double -> 6.0 }

        p("${recs.size} enregistrements ; écarts en dB (rms / max), bandes 40–300, 300–5000, 5000–16000 Hz")
        p("=== 1. Par point : actuel − référence ; cellules − référence ===")
        val tot = List(4) { stats() }
        for (r in recs) {
            val now = SpatialAverage.average(r.a.keptSweeps.map { r.a.sweepResponses[it] }).mean
            val cells = r.spectrum.cells(grid)
            val one = List(4) { stats() }
            for (st in listOf(one, tot)) {
                compare(st[0], Smoothing.forCorrection(now), reference(r.spectrum, Smoothing::correctionFraction))
                compare(st[1], Smoothing.forCorrection(cells), reference(r.spectrum, Smoothing::correctionFraction))
                compare(st[2], Smoothing.forDisplay(now), reference(r.spectrum, display))
                compare(st[3], Smoothing.forDisplay(cells), reference(r.spectrum, display))
            }
            p("${r.name} ${if (r.a.ok) "ok" else r.a.problems.toString()} correction ${one[0]} ; affichage ${one[2]}")
        }
        listOf("correction actuel", "correction cellules", "affichage actuel", "affichage cellules").forEachIndexed { i, n -> p("TOTAL $n : ${tot[i]}") }

        p("=== 2. Par séance (points acceptés, moins de 10 min d'écart) ===")
        fun minutes(r: Rec) = r.name.let { it.substring(6, 8).toInt() * 1440 + it.substring(9, 11).toInt() * 60 + it.substring(11, 13).toInt() }
        val sessions = mutableListOf<MutableList<Rec>>()
        for (r in recs.filter { it.a.ok }) if (sessions.isNotEmpty() && minutes(r) - minutes(sessions.last().last()) <= 10) sessions.last().add(r) else sessions.add(mutableListOf(r))
        val st = List(4) { stats() }
        for (s in sessions.filter { it.size >= 3 }) {
            val base = EqDesignConfig.uncalibratedInternalMic()
            val band = ReliableBand.intersect(base.correctionLowHz, base.correctionHighHz, s.map { it.a.reliableLowHz to it.a.reliableHighHz }, gaps = s.flatMap { it.a.reliableGapsHz })
            val cfg = ReliableBand.apply(base, band)
            val w = List(s.size) { 1.0 }
            val cellCurves = s.map { it.spectrum.cells(grid) }
            val now = RoomAnalysis.analyse(s.map { FrequencyResponse(it.a.freqs, it.a.levelDb) }, w, TargetCurve.ROOM, cfg)
            val cells = RoomAnalysis.analyse(cellCurves, w, TargetCurve.ROOM, cfg)
            val gains = cellCurves.map { FrequencyResponse.dbToPower(-it.meanDb(500.0, 2_000.0)) }
            val all = Spectrum(DoubleArray(s[0].spectrum.power.size) { k -> s.indices.sumOf { gains[it] * s[it].spectrum.power[k] } / s.size }, s[0].spectrum.binHz)
            val one = List(4) { stats() }
            for (x in listOf(one, st)) {
                compare(x[0], FrequencyResponse(grid, now.averageForCorrectionDb), reference(all, Smoothing::correctionFraction))
                compare(x[1], FrequencyResponse(grid, cells.averageForCorrectionDb), reference(all, Smoothing::correctionFraction))
                compare(x[2], FrequencyResponse(grid, now.averageDb), reference(all, display))
                compare(x[3], FrequencyResponse(grid, cells.averageDb), reference(all, display))
            }
            val eq = Stat()
            for (i in grid.indices) if (grid[i] in band.lowHz..band.highHz) eq.add(cells.correctionDb[i] - now.correctionDb[i])
            fun fl(r: RoomAnalysisResult) = r.profile.filters.joinToString(" ; ") { String.format(Locale.ROOT, "%s %.0f Hz %.1f dB Q%.2f", it.type.name.take(4), it.freqHz, it.gainDb, it.q) }
            p("séance ${s[0].name} : ${s.size} points, bande ${band.lowHz.toInt()}–${band.highHz.toInt()} Hz ; correction ${one[0]} → cellules ${one[1]} ; affichage ${one[2]} → ${one[3]}")
            p("   égaliseur : écart ${eq} dB ; rms restant prévu ${"%.2f".format(now.design.rmsErrorAfterDb)} → ${"%.2f".format(cells.design.rmsErrorAfterDb)}")
            // Sensitivity of the EQ calculation itself: same curves, each value moved by at most 0.001 dB.
            val jitter = (1..10).map { seed ->
                val rnd = kotlin.random.Random(seed)
                val moved = s.map { r -> FrequencyResponse(grid, DoubleArray(grid.size) { r.a.levelDb[it] + rnd.nextDouble(-0.001, 0.001) }) }
                val e = RoomAnalysis.analyse(moved, w, TargetCurve.ROOM, cfg)
                Stat().also { x -> for (i in grid.indices) if (grid[i] in band.lowHz..band.highHz) x.add(e.correctionDb[i] - now.correctionDb[i]) }
            }
            p("   égaliseur, courbes identiques à 0,001 dB près (10 essais, rms / max) : ${jitter.joinToString(" | ")}")
            p("   actuel   : ${fl(now)}")
            p("   cellules : ${fl(cells)}")
        }
        listOf("correction actuel", "correction cellules", "affichage actuel", "affichage cellules").forEachIndexed { i, n -> p("TOTAL SÉANCES $n : ${st[i]}") }

        p("=== 3. Zones sous 20 dB de marge entre 45 Hz et 5 kHz (creux) ===")
        for (r in recs) {
            val snr = r.a.snrByFreqDb
            val sound = Smoothing.forDisplay(FrequencyResponse(grid, r.a.levelDb)).db
            val noise = Smoothing.fractionalOctave(FrequencyResponse(grid, DoubleArray(grid.size) { sound[it] - snr[it] }), 3.0).db
            var i = grid.indexOfFirst { it >= 45.0 }
            while (i < grid.size && grid[i] <= 5_000.0) {
                if (snr[i] >= 20.0) { i++; continue }
                val a = i - 1
                while (i < grid.size && snr[i] < 20.0) i++
                if (i >= grid.size) break
                val inside = (a + 1 until i)
                p(String.format(Locale.ROOT, "%s %s : %.0f–%.0f Hz, largeur %.3f oct, marge min %.0f dB, son %.0f dB sous les bords, bruit %+.1f dB",
                    r.name, r.a.problems, grid[a + 1], grid[i - 1], log2(grid[i] / grid[a]), inside.minOf { snr[it] },
                    minOf(sound[a], sound[i]) - inside.minOf { sound[it] }, inside.maxOf { noise[it] } - max(noise[a], noise[i])))
            }
        }
        File(out).writeText(o.toString())
    }
}
