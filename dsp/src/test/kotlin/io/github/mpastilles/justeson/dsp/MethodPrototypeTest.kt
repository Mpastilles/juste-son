// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Prototype, NOT used by the app: two possible improvements of the measurement method, evaluated before any
 * decision (question of Mathias, 21/12/2026).
 *
 * 1. Noise-shaped sweep (Müller & Massarani, 2001): same amplitude, same duration, but more time spent where the
 *    noise is strong. The margin over the noise at a frequency is proportional to the time the sweep spends there.
 * 2. Coherent average of the sweeps (complex responses, aligned) instead of the energy average, and the noise
 *    estimated from the difference between two sweeps of the same point.
 *
 * The simulated part checks the mathematics (assertions). The part on real recordings (dsp/src/test/resources/
 * points/reel/, outside the repository) only prints a report: it is skipped without them.
 */
class MethodPrototypeTest {

    /** Sweep whose time spent per octave follows [weight] (relative, > 0), at the constant amplitude of [base]. */
    class ShapedSweep(val base: ExpSweep, val weight: (Double) -> Double) {
        private val steps = 4_096
        private val span = log2(base.endHz / base.startHz)
        private val cum = DoubleArray(steps + 1).also { c ->
            for (j in 1..steps) c[j] = c[j - 1] + weight(freqAt((j - 0.5) * span / steps)) * span / steps
        }

        private fun freqAt(u: Double) = base.startHz * 2.0.pow(u)

        /** Margin gained over the exponential sweep at [f] (dB): ratio of the times spent per octave. */
        fun gainDb(f: Double): Double = 10.0 * log10(weight(f) * span / cum[steps])

        /** Time per octave at [f] (s). */
        fun secondsPerOctave(f: Double): Double = base.durationS * weight(f) / cum[steps]

        fun generate(): DoubleArray {
            val n = base.length
            val fs = base.sampleRate.toDouble()
            val amp = 10.0.pow(base.peakDbfs / 20.0)
            val fadeLen = (base.fadeS * fs).roundToInt()
            var phase = 0.0
            var j = 0
            return DoubleArray(n) { i ->
                val target = (i + 0.5) / n * cum[steps]
                while (j < steps - 1 && cum[j + 1] < target) j++
                val frac = ((target - cum[j]) / (cum[j + 1] - cum[j])).coerceIn(0.0, 1.0)
                val f = freqAt((j + frac) * span / steps)
                val pos = min(i, n - 1 - i)
                val fade = if (fadeLen == 0 || pos >= fadeLen) 1.0 else 0.5 * (1.0 - cos(PI * pos / fadeLen))
                val s = amp * sin(phase) * fade
                phase += 2.0 * PI * f / fs
                s
            }
        }
    }

    private val fs = 48_000
    private val base = ExpSweep(sampleRate = fs, durationS = 6.0, peakDbfs = -18.0)
    private val grid = LogGrid.create()

    /** Generic shape: 4 times more time below about 100 Hz. */
    private val bassBoost: (Double) -> Double = { f -> 1.0 + 3.0 / (1.0 + (f / 120.0).pow(4)) }

    /** Response (dB, 1/6 octave) of a system measured with [samples]: nonlinear, 10 ms reflection, no noise. */
    private fun measure(samples: DoubleArray, inverse: SweepInverse): FrequencyResponse {
        val amp = 10.0.pow(base.peakDbfs / 20.0)
        val delay = 2_000
        val len = samples.size + fs
        val y = DoubleArray(len)
        for (i in samples.indices) {
            val z = samples[i] / amp
            val v = amp * (z + 0.1 * z * z + 0.05 * z * z * z)
            y[i + delay] += v
            y[i + delay + 480] += 0.3 * v
        }
        val raw = inverse.deconvolve(y, 0, len)
        val peak = raw.indices.maxByOrNull { abs(raw[it]) }!!
        val ir = Deconvolution.extractAt(raw, fs, peak, preMs = 40.0, fadeInMs = 10.0, lengthMs = 500.0)
        return Smoothing.fractionalOctave(FrequencyResponse.fromImpulse(ir, grid), 6.0)
    }

    @Test
    fun `le sweep adapte gagne la marge prevue et rend la meme courbe`() {
        val shaped = ShapedSweep(base, bassBoost)
        val xs = shaped.generate()
        val xl = base.generate()
        val n = Fft.nextPowerOfTwo(xs.size + fs)
        val invS = SweepInverse(base, n, xs)
        val invL = SweepInverse(base, n, xl)
        // Margin: the noise let through by the inverse filter is the same everywhere apart from |H|².
        var worstGain = 0.0
        // From 40 Hz (base band): below, both sweep spectra ripple after their fade-in.
        for (f in grid) if (f in 40.0..15_000.0) {
            val measured = 10.0 * log10(invL.gainSquaredAt(f) / invS.gainSquaredAt(f))
            worstGain = max(worstGain, abs(measured - shaped.gainDb(f)))
        }
        // Same response with both sweeps, harmonics (2nd −20 dB, 3rd −26 dB) set aside by the window.
        val rs = measure(xs, invS)
        val rl = measure(xl, invL)
        val truth = FrequencyResponse.fromImpulse(
            Deconvolution.extractAt(DoubleArray(n).also { it[0] = 1.0; it[480] = 0.3 }, fs, 0, 40.0, 10.0, 500.0), grid,
        ).let { Smoothing.fractionalOctave(it, 6.0) }
        fun err(r: FrequencyResponse): Double {
            val off = r.meanDb(500.0, 2_000.0) - truth.meanDb(500.0, 2_000.0)
            return grid.indices.filter { grid[it] in 30.0..15_000.0 }.maxOf { abs(r.db[it] - off - truth.db[it]) }
        }
        println(String.format(Locale.ROOT, "gain prévu/mesuré : écart max %.2f dB ; erreur de courbe adapté %.2f dB, log %.2f dB",
            worstGain, err(rs), err(rl)))
        println(String.format(Locale.ROOT, "gain : 50 Hz %+.1f dB, 100 Hz %+.1f dB, 1 kHz %+.1f dB, 10 kHz %+.1f dB",
            shaped.gainDb(50.0), shaped.gainDb(100.0), shaped.gainDb(1_000.0), shaped.gainDb(10_000.0)))
        assertTrue(worstGain < 0.5, "gain mesuré éloigné du gain prévu : $worstGain dB")
        assertTrue(err(rs) < 0.5 && err(rs) <= err(rl) + 0.2, "courbe du sweep adapté : ${err(rs)} dB (log ${err(rl)} dB)")
    }

    @Test
    fun `biais du bruit moyenne en energie ou coherente`() {
        // Complex Gaussian noise at 10 dB under the signal, 2 sweeps, 20 000 frequency bins.
        val rnd = java.util.Random(3)
        val sigma = 10.0.pow(-10.0 / 20.0) / kotlin.math.sqrt(2.0)
        var pe = 0.0
        var pc = 0.0
        val bins = 20_000
        repeat(bins) {
            val a = doubleArrayOf(1 + sigma * rnd.nextGaussian(), sigma * rnd.nextGaussian())
            val b = doubleArrayOf(1 + sigma * rnd.nextGaussian(), sigma * rnd.nextGaussian())
            pe += (a[0] * a[0] + a[1] * a[1] + b[0] * b[0] + b[1] * b[1]) / 2
            val r = (a[0] + b[0]) / 2
            val i = (a[1] + b[1]) / 2
            pc += r * r + i * i
        }
        val be = 10 * log10(pe / bins)
        val bc = 10 * log10(pc / bins)
        println(String.format(Locale.ROOT, "biais à 10 dB de marge, 2 sweeps : énergie %+.2f dB, cohérente %+.2f dB", be, bc))
        assertTrue(abs(be - 10 * log10(1.1)) < 0.05 && abs(bc - 10 * log10(1.05)) < 0.05)
    }

    // ---- Real recordings: report only ----

    private class Rec(val name: String, val samples: DoubleArray, val plan: SweepPlan, val playStart: Int)

    private fun recordings(): List<Rec> {
        val dir = javaClass.getResource("/points/reel")?.let { File(it.toURI()) } ?: return emptyList()
        return dir.listFiles { f -> f.name.endsWith(".wav") }.orEmpty().sortedBy { it.name }.mapNotNull { f ->
            val wav = Wav.read(f.readBytes())
            val (plan, start) = SweepPlan.fromComment(wav.comment) ?: return@mapNotNull null
            Rec(f.name, wav.samples, plan, start)
        }
    }

    /** Low and high limits of the continuous band around 1 kHz where [m] ≥ 20 dB, within 40 Hz–5 kHz. */
    private fun band(freqs: DoubleArray, m: DoubleArray): Pair<Double, Double> {
        val c = freqs.indices.minByOrNull { abs(log2(freqs[it] / 1_000.0)) }!!
        var lo = c
        while (lo - 1 >= 0 && freqs[lo - 1] >= 40.0 && m[lo - 1] >= 20.0) lo--
        var hi = c
        while (hi + 1 < freqs.size && freqs[hi + 1] <= 5_000.0 && m[hi + 1] >= 20.0) hi++
        return freqs[lo] to freqs[hi]
    }

    /**
     * Low limit when a gap under 20 dB no wider than 1/3 octave is crossed, provided the noise in it
     * ([level] − [m]) is no more than 3 dB above the noise at its edges: the gap is a dip of the sound.
     */
    private fun bridgedLow(freqs: DoubleArray, m: DoubleArray, level: DoubleArray): Double {
        // Sound at the resolution of the margin (1/6 octave), then noise smoothed to 1/3 octave: compared at a
        // resolution coarser than the dip, so that the smoothing does not invent a rise of the noise.
        val sound = Smoothing.fractionalOctave(FrequencyResponse(freqs, level), 6.0).db
        val noise = Smoothing.fractionalOctave(FrequencyResponse(freqs, DoubleArray(freqs.size) { sound[it] - m[it] }), 3.0).db
        var i = freqs.indices.minByOrNull { abs(log2(freqs[it] / 1_000.0)) }!!
        var low = freqs[i]
        while (i - 1 >= 0 && freqs[i - 1] >= 40.0) {
            if (m[i - 1] >= 20.0) { i--; low = freqs[i]; continue }
            var j = i - 1
            while (j >= 0 && freqs[j] >= 40.0 && m[j] < 20.0) j--
            if (j < 0 || freqs[j] < 40.0 || log2(freqs[i] / freqs[j]) > 1.0 / 3.0 + 1e-9) break
            val edgeNoise = max(noise[i], noise[j])
            if ((j + 1 until i).any { noise[it] > edgeNoise + 3.0 }) break
            i = j
            low = freqs[i]
        }
        return low
    }

    private fun minIn(freqs: DoubleArray, m: DoubleArray, lo: Double, hi: Double) =
        freqs.indices.filter { freqs[it] in lo..hi }.minOf { m[it] }

    @Test
    fun `rapport sur les enregistrements reels`() {
        val recs = recordings()
        if (recs.isEmpty()) { println("pas d'enregistrements réels (points/reel) : rapport sauté"); return }
        val out = StringBuilder()
        fun p(s: String) { out.appendLine(s) }
        p("=== 1. Sweep adapté : bande et marges projetées (même durée, même amplitude) ===")
        p("fichier | actuel : bande, min 1–5 kHz, min 5–16 kHz | générique ×4 grave | adapté au bruit | oracle (2 passes)")
        val gains = mutableMapOf<String, MutableList<Double>>()
        for (r in recs) {
            val a = PointAnalyzer(r.plan).analyse(r.samples, r.playStart)
            val f = a.freqs
            val m = a.snrByFreqDb
            if (m.size != f.size || m.none { it.isFinite() }) continue
            val fsR = r.plan.sampleRate
            // Noise heard before the sweeps, per octave, relative to the mid band.
            val nz = NoiseSpectrum.welch(r.samples, r.playStart + (0.5 * fsR).toInt(), r.playStart + r.plan.sweepStart(0), fsR)
                ?: continue
            val nOct = Smoothing.fractionalOctave(FrequencyResponse(f, DoubleArray(f.size) {
                FrequencyResponse.powerToDb(nz.at(f[it]) * f[it])
            }), 3.0)
            val ref = f.indices.filter { f[it] in 300.0..3_000.0 }.map { nOct.db[it] }.sorted().let { it[it.size / 2] }
            val margin = FrequencyResponse(f, m)
            val strategies = listOf(
                "générique" to bassBoost,
                "bruit" to { x: Double -> 10.0.pow((nOct.valueAt(x) - ref) / 10.0).coerceIn(1.0, 8.0) },
                "oracle" to { x: Double -> 10.0.pow((30.0 - margin.valueAt(x)) / 10.0).coerceIn(1.0, 8.0) },
            )
            val (lo0, _) = band(f, m)
            val line = StringBuilder(String.format(Locale.ROOT, "%s | %.0f Hz, %.0f, %.0f",
                r.name.removePrefix("point-").removeSuffix(".wav"), lo0, minIn(f, m, 1_000.0, 5_000.0), minIn(f, m, 5_000.0, 16_000.0)))
            for ((name, w) in strategies) {
                val s = ShapedSweep(r.plan.sweep, w)
                val m2 = DoubleArray(f.size) { m[it] + s.gainDb(f[it]) }
                val (lo, _) = band(f, m2)
                gains.getOrPut(name) { mutableListOf() }.add(lo0 / lo)
                line.append(String.format(Locale.ROOT, " | %.0f Hz, %.0f, %.0f (100 Hz %+.1f dB)",
                    lo, minIn(f, m2, 1_000.0, 5_000.0), minIn(f, m2, 5_000.0, 16_000.0), s.gainDb(100.0)))
            }
            p(line.toString())
        }
        p("")
        p("=== 3. Enjamber un creux étroit (≤ 1/3 oct) dû au son, pas au bruit (rien n'est corrigé dans le creux) ===")
        for (r in recs) {
            val a = PointAnalyzer(r.plan).analyse(r.samples, r.playStart)
            val (lo0, _) = band(a.freqs, a.snrByFreqDb)
            val lo = bridgedLow(a.freqs, a.snrByFreqDb, a.levelDb)
            if (lo < lo0 / 1.01) p(String.format(Locale.ROOT, "%s : %.0f Hz → %.0f Hz", r.name.removePrefix("point-").removeSuffix(".wav"), lo0, lo))
            if (r.name.startsWith("point-20261221") && lo0 > 80.0) {
                val sound = Smoothing.fractionalOctave(FrequencyResponse(a.freqs, a.levelDb), 6.0)
                val noise = Smoothing.fractionalOctave(FrequencyResponse(a.freqs, DoubleArray(a.freqs.size) { sound.db[it] - a.snrByFreqDb[it] }), 3.0)
                val hz = doubleArrayOf(63.0, 75.0, 85.0, 95.0, 100.0, 105.0, 115.0, 130.0, 160.0)
                p("  " + r.name.substring(6, 21) + " son   " + hz.joinToString(" ") { String.format(Locale.ROOT, "%.0f:%+.0f", it, sound.valueAt(it)) })
                p("  " + r.name.substring(6, 21) + " bruit " + hz.joinToString(" ") { String.format(Locale.ROOT, "%.0f:%+.0f", it, noise.valueAt(it)) })
            }
        }
        p("(autres enregistrements : inchangés)")
        p("")
        p("=== 4. Par séance (points à moins de 10 min d'écart) : bande = intersection des points (D42) ===")
        val sessions = mutableListOf<MutableList<Rec>>()
        fun minutes(r: Rec) = r.name.substring(15, 17).toInt() * 60 + r.name.substring(17, 19).toInt() + r.name.substring(6, 14).toInt() * 10_000
        for (r in recs) if (sessions.isNotEmpty() && minutes(r) - minutes(sessions.last().last()) <= 10) sessions.last().add(r) else sessions.add(mutableListOf(r))
        for (s in sessions) {
            val an = s.map { PointAnalyzer(it.plan).analyse(it.samples, it.playStart) }.filter { it.problems.isEmpty() }
            if (an.isEmpty()) continue
            val now = an.maxOf { band(it.freqs, it.snrByFreqDb).first }
            val bridged = an.maxOf { bridgedLow(it.freqs, it.snrByFreqDb, it.levelDb) }
            p(String.format(Locale.ROOT, "%s → %s (%d points) : actuel %.0f Hz, creux enjambé %.0f Hz",
                s.first().name.substring(6, 19), s.last().name.substring(15, 19), s.size, now, bridged))
        }
        p("")
        p("=== 2. Moyenne cohérente des 2 sweeps et bruit tiré de leur différence (1/6 oct) ===")
        val bands = doubleArrayOf(40.0, 50.0, 63.0, 80.0, 100.0, 125.0, 200.0, 500.0, 1_000.0, 2_000.0, 5_000.0, 10_000.0, 16_000.0)
        p("fréquences : " + bands.joinToString(" ") { if (it >= 1_000) "${(it / 1_000).toInt()}k" else "${it.toInt()}" })
        val synth = javaClass.getResource("/points/point-synthetique.wav")?.let { File(it.toURI()) }?.let { f ->
            val wav = Wav.read(f.readBytes())
            SweepPlan.fromComment(wav.comment)?.let { (pl, st) -> Rec(f.name, wav.samples, pl, st) }
        }
        for (r in listOfNotNull(synth) + recs) coherence(r, bands)?.let { (ec, diff) ->
            p(r.name.removePrefix("point-").removeSuffix(".wav"))
            p("  énergie − cohérente (dB)      : " + ec.joinToString(" ") { String.format(Locale.ROOT, "%.2f", it) })
            p("  bruit (différence − silences) : " + diff.joinToString(" ") { String.format(Locale.ROOT, "%+.1f", it) })
            p("  décalage par octave 63 Hz…8 kHz (µs) : " + lastDelays.joinToString(" ") { String.format(Locale.ROOT, "%+.0f", it) })
        }
        println(out)
        File("build/method-prototype.txt").writeText(out.toString())
    }

    private var lastDelays: List<Double> = emptyList()

    /** (energy − coherent level, noise from the sweep difference − noise from the silences), in dB, at [bands]. */
    private fun coherence(r: Rec, bands: DoubleArray): Pair<DoubleArray, DoubleArray>? {
        val plan = r.plan
        if (plan.sweepsPerPoint < 2) return null
        val fsR = plan.sampleRate
        fun sec(s: Double) = (s * fsR).roundToInt()
        val extract = sec(0.1) + sec(plan.maxLatencyS) + plan.sweepLength + sec(0.5)
        val n = Fft.nextPowerOfTwo(extract)
        val inv = SweepInverse(plan.sweep, n)
        val starts = IntArray(2) { r.playStart + plan.sweepStart(it) - sec(0.1) }
        val raws = starts.map { inv.deconvolve(r.samples, it, extract) }
        val searchTo = sec(0.1) + sec(plan.maxLatencyS) + sec(0.05)
        val peaks = raws.map { raw -> (0 until searchTo).maxByOrNull { abs(raw[it]) }!! }
        val irs = (0..1).map { Deconvolution.extractAt(raws[it], fsR, peaks[it], 40.0, 10.0, 500.0) }
        val fftN = 65_536
        val spectra = irs.map { ir ->
            val re = ir.samples.copyOf(fftN)
            val im = DoubleArray(fftN)
            Fft.transform(re, im)
            re to im
        }
        val (r1, i1) = spectra[0]
        val (r2, i2) = spectra[1]
        val binHz = fsR.toDouble() / fftN
        // Fractional delay of sweep 2 against sweep 1: phase slope of the cross spectrum over 200 Hz–2 kHz.
        var sr = 0.0
        var si = 0.0
        var pr = 0.0
        var pi = 0.0
        for (k in (200 / binHz).toInt()..(2_000 / binHz).toInt()) {
            val cr = r1[k] * r2[k] + i1[k] * i2[k]
            val ci = i1[k] * r2[k] - r1[k] * i2[k]
            if (pr != 0.0 || pi != 0.0) { sr += cr * pr + ci * pi; si += ci * pr - cr * pi }
            pr = cr; pi = ci
        }
        val tau = atan2(si, sr) / (2 * PI * binHz)
        // Delay of sweep 2 against sweep 1 per octave (µs, around the overall delay): constant if the timing is stable.
        val octaves = doubleArrayOf(63.0, 125.0, 250.0, 500.0, 1_000.0, 2_000.0, 4_000.0, 8_000.0)
        lastDelays = octaves.map { lo ->
            var ar = 0.0
            var ai = 0.0
            var qr = 0.0
            var qi = 0.0
            for (k in (lo / binHz).toInt()..(2 * lo / binHz).toInt()) {
                val cr = r1[k] * r2[k] + i1[k] * i2[k]
                val ci = i1[k] * r2[k] - r1[k] * i2[k]
                if (qr != 0.0 || qi != 0.0) { ar += cr * qr + ci * qi; ai += ci * qr - cr * qi }
                qr = cr; qi = ci
            }
            (atan2(ai, ar) / (2 * PI * binHz) - tau) * 1e6
        }
        val half = fftN / 2
        val pe = DoubleArray(half + 1)
        val pc = DoubleArray(half + 1)
        val pd = DoubleArray(half + 1)
        for (k in 0..half) {
            val ph = 2 * PI * k * binHz * tau
            val c = cos(ph)
            val s = sin(ph)
            val br = r2[k] * c - i2[k] * s
            val bi = r2[k] * s + i2[k] * c
            pe[k] = (r1[k] * r1[k] + i1[k] * i1[k] + br * br + bi * bi) / 2
            pc[k] = ((r1[k] + br).pow(2) + (i1[k] + bi).pow(2)) / 4
            pd[k] = ((r1[k] - br).pow(2) + (i1[k] - bi).pow(2)) / 4
        }
        fun onGrid(p: DoubleArray) = Smoothing.fractionalOctave(FrequencyResponse(grid, DoubleArray(grid.size) { i ->
            val pos = (grid[i] / binHz).coerceIn(0.0, half.toDouble())
            val k = pos.toInt().coerceAtMost(half - 1)
            FrequencyResponse.powerToDb(p[k] * (1 - (pos - k)) + p[k + 1] * (pos - k))
        }), 6.0)
        val e = onGrid(pe)
        val co = onGrid(pc)
        val d = onGrid(pd)
        // Noise of the silences through the same inverse filter and window, for the mean of 2 sweeps (−3 dB).
        val afterFrom = starts[1] + peaks[1] + plan.sweepLength + sec(plan.decayS)
        val noise = NoiseSpectrum.louder(
            NoiseSpectrum.welch(r.samples, r.playStart + sec(0.5), r.playStart + plan.sweepStart(0), fsR),
            NoiseSpectrum.welch(r.samples, afterFrom, min(afterFrom + sec(plan.noiseAfterS), r.samples.size), fsR),
        ) ?: return null
        val wEnergy = Deconvolution.window(fsR, 40.0, 10.0, 500.0, 0.2).sumOf { it * it }
        val silence = Smoothing.fractionalOctave(FrequencyResponse(grid, DoubleArray(grid.size) {
            FrequencyResponse.powerToDb(wEnergy * noise.at(grid[it]) * inv.gainSquaredAt(grid[it]) / 2)
        }), 6.0)
        return DoubleArray(bands.size) { e.valueAt(bands[it]) - co.valueAt(bands[it]) } to
            DoubleArray(bands.size) { d.valueAt(bands[it]) - silence.valueAt(bands[it]) }
    }
}
