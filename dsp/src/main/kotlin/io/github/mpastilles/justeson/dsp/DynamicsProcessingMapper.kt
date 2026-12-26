// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Translation of a parametric profile into DynamicsProcessing pre-EQ bands, with a model of the
 * response actually obtained.
 *
 * ## How AOSP applies the bands (frameworks/av, libeffects/dynamicsproc, read on 19/12/2026)
 * - `DPFrequency` (the only implementation, whatever the variant) works by overlapping FFT:
 *   block of N samples, hop N/2, analysis AND synthesis window = square root of a
 *   symmetric Hann (`fill_window(RDSP_WINDOW_HANNING_FLAT_TOP, N, N/2)` then `sqrt`, i.e.
 *   sin(πn/(N−1))).
 * - N = power of 2 immediately above `preferredFrameDuration × fs / 1000`
 *   (`DP_configureVariant`, and `DynamicsProcessingContext` on the AIDL side), clamped to 8..16384.
 *   The Java API's default duration is 10 ms, i.e. N = 512 at 48 kHz: 94 Hz per bin, unusable
 *   in the bass. So [frameDurationMs] is imposed (N = 8192 by default: 5.86 Hz per bin at 48 kHz).
 * - Each band b covers the bins [end of the previous band + 1 .. ⌊0.5 + fc·N/fs⌋] and applies
 *   a CONSTANT factor 10^(gain/20) × input gain to them (`ChannelBuffer::computeBinStartStop`,
 *   `updateParameters`). No interpolation between bands. Bins beyond the last band
 *   keep their initial value 1.0 (without the input gain!): the last band must go up
 *   to fs/2. The Nyquist bin is never multiplied.
 * - The spectrum is multiplied by these real factors (zero phase), then real inverse FFT, synthesis
 *   window and overlap-add. Latency ≈ N samples (≈ 170 ms for N = 8192 at 48 kHz).
 *
 * ## Response model
 * For a stationary sinusoid of angular frequency ω, the output component at ω (averaged over blocks)
 * is exactly H(ω) = Σ_k G_k |W(ω − 2πk/N)|² / (R·N), where W is the transform of the window and
 * G_k the factor of bin k (negative images included). The kernel |W|² (sine window) is positive,
 * about ±1.5 bins wide: the realized response is the staircase of gains, smoothed over about one bin.
 * The kernel is truncated to ±[KERNEL_HALF_WIDTH] bins and normalized (exact unity gain if all G = 1).
 * Spurious components (time aliasing, modulation at the block rate) are ignored:
 * they stay small as long as the gains vary smoothly from one bin to the next.
 *
 * ## Uncertainties (to check on the phone)
 * - Actual sample rate of the output mixer (48 kHz assumed; in A2DP 44.1 kHz
 *   is possible: bins are then 5.38 Hz wide and band edges shift by about 9 %).
 * - The phone maker may have replaced the AOSP effect with its own implementation.
 * - The model describes the steady-state response; a sweep measurement finds it within the resolution.
 *
 * ## Band placement
 * A FIXED number of bands ([bandCount]) so that the effect is updated in place without being recreated.
 * Fine initial partition: one bin per segment up to 500 Hz, then 1/48 octave. Neighbouring segments
 * that cost the least to merge are then merged (Ward's criterion, weighted by the logarithmic
 * width), down to [bandCount]: bands concentrate where the correction varies. The gains
 * are finally optimized (damped Gauss–Newton, in dB) so that the modelled response fits the profile on
 * a 1/48-octave grid, with a strong weight from 35 Hz to 6 kHz.
 */
class DynamicsProcessingMapper(
    val sampleRate: Int = 48_000,
    val fftSize: Int = DEFAULT_FFT_SIZE,
    val bandCount: Int = DEFAULT_BAND_COUNT,
) : AndroidEqMapper {

    init {
        require(fftSize in 64..16_384 && fftSize and (fftSize - 1) == 0) { "taille de FFT invalide : $fftSize" }
        require(bandCount in 4..128) { "nombre de bandes invalide : $bandCount" }
        require(sampleRate >= 8_000)
    }

    private val half = fftSize / 2
    private val binHz = sampleRate.toDouble() / fftSize

    /** Block duration to give to `DynamicsProcessing.Config.Builder.setPreferredFrameDuration`. */
    val frameDurationMs: Float get() = frameDurationMsFor(fftSize)

    /** Latency added by the effect (ms), about one block. */
    val latencyMs: Double get() = 1000.0 * fftSize / sampleRate

    // ---------------------------------------------------------------- overlapping FFT kernel

    /** |W(δ)|² up to a constant, δ in bins, for the window sin(πn/(N−1)). */
    private fun kernelRaw(dBins: Double): Double {
        val n = fftSize.toDouble()
        val a = PI / (n - 1)
        val delta = 2.0 * PI * dBins / n
        val s = dirichlet(a - delta) + dirichlet(a + delta)
        return s * s
    }

    private fun dirichlet(phi: Double): Double {
        val den = sin(phi / 2)
        return if (abs(den) < 1e-12) fftSize.toDouble() else sin(fftSize * phi / 2) / den
    }

    /** Kernel at one frequency: bins (folded into 0..N/2) and normalized weights. */
    private class Kernel(val bins: IntArray, val weights: DoubleArray)

    private fun foldBin(k: Int): Int {
        var p = Math.floorMod(k, fftSize)
        if (p > half) p = fftSize - p
        return p
    }

    private fun kernelAt(f: Double): Kernel {
        val c = f / binHz
        val k0 = c.roundToInt()
        val m = KERNEL_HALF_WIDTH
        val bins = IntArray(2 * m + 1)
        val w = DoubleArray(2 * m + 1)
        var sum = 0.0
        for (j in 0..2 * m) {
            val k = k0 - m + j
            bins[j] = foldBin(k)
            w[j] = kernelRaw(c - k)
            sum += w[j]
        }
        for (j in w.indices) w[j] /= sum
        return Kernel(bins, w)
    }

    // ---------------------------------------------------------------- AOSP rule bands → bins

    /** Linear factors per bin (0..N/2), as in `DPFrequency::updateParameters`. */
    private fun binFactors(settings: DpEqSettings): DoubleArray {
        val inputGain = dbToLin(settings.inputGainDb.toDouble())
        val factors = DoubleArray(half + 1) { 1.0 }
        var next = 0
        for (b in settings.bands) {
            val stop = floor(0.5 + b.cutoffHz.toDouble() * fftSize / sampleRate).toInt()
            val g = dbToLin(b.gainDb.toDouble()) * inputGain
            var k = next
            while (k <= stop && k < half) { factors[k] = g; k++ }
            next = stop + 1
        }
        // Nyquist bin never multiplied.
        factors[half] = 1.0
        return factors
    }

    override fun realizedDb(settings: DpEqSettings, freqsHz: DoubleArray): DoubleArray {
        val factors = binFactors(settings)
        return DoubleArray(freqsHz.size) { i ->
            val f = freqsHz[i].coerceIn(0.0, sampleRate / 2.0)
            val k = kernelAt(f)
            var h = 0.0
            for (j in k.bins.indices) h += k.weights[j] * factors[k.bins[j]]
            linToDb(h)
        }
    }

    // ---------------------------------------------------------------- cached grids

    /** Fitting grid: 1/48 octave from 10 Hz to min(20 kHz, 0.45·fs). */
    private val grid: DoubleArray = LogGrid.create(10.0, min(20_000.0, 0.45 * sampleRate), 48)
    private val gridWeight = DoubleArray(grid.size) { if (grid[it] in 35.0..6_000.0) 1.0 else 0.2 }
    private val gridKernels: Array<Kernel> = Array(grid.size) { kernelAt(grid[it]) }

    /** Kernels for the maximum search: bin centre and midpoint between two bins. */
    private val kernelOnBin: DoubleArray
    private val kernelMidBin: DoubleArray
    init {
        val m = KERNEL_HALF_WIDTH
        kernelOnBin = DoubleArray(2 * m + 1) { kernelRaw((m - it).toDouble()) }.also { normalizeInPlace(it) }
        kernelMidBin = DoubleArray(2 * m + 1) { kernelRaw(m - it + 0.5) }.also { normalizeInPlace(it) }
    }

    /** Maximum (dB) of the realized response, over all bins and half-bins up to 20 kHz. */
    private fun maxRealizedDb(factors: DoubleArray): Double {
        val m = KERNEL_HALF_WIDTH
        val top = min(half - 1, floor(20_000.0 / binHz).toInt())
        var best = 0.0
        for (k0 in 1..top) {
            var h0 = 0.0
            var h1 = 0.0
            for (j in 0..2 * m) {
                val k = k0 - m + j
                h0 += kernelOnBin[j] * factors[foldBin(k)]
                // Midpoint between k0 and k0 + 1: shift of +0.5 bin.
                h1 += kernelMidBin[j] * factors[foldBin(k + 1)]
            }
            best = max(best, max(h0, h1))
        }
        return linToDb(best)
    }

    // ---------------------------------------------------------------- translation

    /** Neutral settings (all gains at 0 dB), with the default band placement. */
    fun neutral(): DpEqSettings {
        // Boundary bins spread logarithmically from 20 Hz to fs/2, at least one bin per band.
        val stops = IntArray(bandCount)
        val lo = max(1.0, 20.0 / binHz)
        var prev = -1
        for (b in 0 until bandCount - 1) {
            val s = floor(lo * (half / lo).pow((b + 1.0) / bandCount)).toInt()
            stops[b] = max(s, prev + 1)
            prev = stops[b]
        }
        stops[bandCount - 1] = half
        return DpEqSettings(0f, stops.map { DpBand(cutoffFor(it), 0f) })
    }

    override fun map(profile: EqProfile, intensity: Double): DpEqSettings {
        val p = profile.withIntensity(intensity.coerceIn(0.0, 1.0))
        val target = p.filtersResponseDb(grid)
        if (p.filters.all { abs(it.gainDb) < 1e-9 }) {
            return neutral().copy(inputGainDb = min(0.0, p.preampDb).toFloat())
        }
        return settings(p.preampDb, placeBands(p.sampleRate, p::filtersResponseDb), target, p.sampleRate, p::filtersResponseDb)
    }

    /**
     * D82 ([SplitEqMapper]): bands that follow [response] above [splitHz], and a single band held at [lowGainDb] below, so
     * that a short block has no difference of gain between the bins of the bass. From one to the other over an octave: a step
     * would make false tones (up to −37 dB in simulation, against −50 or less).
     */
    internal fun mapAbove(preampDb: Double, splitHz: Double, lowGainDb: Double, response: (Double) -> Double): DpEqSettings {
        val lowStop = max(1, (splitHz / binHz).roundToInt())
        val edge = (lowStop + 0.5) * binHz
        val whole = { f: Double -> lowGainDb + log2(f / edge).coerceIn(0.0, 1.0) * (response(max(f, edge)) - lowGainDb) }
        val target = DoubleArray(grid.size) { whole(grid[it]) }
        return settings(preampDb, placeBands(sampleRate, whole, lowStop), target, sampleRate, whole, holdFirst = true)
    }

    private fun settings(
        preampDb: Double, stops: IntArray, target: DoubleArray, rate: Int, response: (Double) -> Double, holdFirst: Boolean = false,
    ): DpEqSettings {
        val gains = fitGains(stops, target, rate, response, holdFirst)
        val bands = stops.indices.map { DpBand(cutoffFor(stops[it]), gains[it].toFloat()) }
        val bandsOnly = DpEqSettings(0f, bands)
        val peak = maxRealizedDb(binFactors(bandsOnly))
        // 0.05 dB margin: the maximum is only searched at bins and half-bins.
        val headroom = if (peak <= 0.0) 0.0 else -ceil((peak + 0.05) * 10.0) / 10.0
        val input = minOf(0.0, preampDb, headroom)
        return DpEqSettings(input.toFloat(), bands)
    }

    /** Rms deviation (dB) between the realized response of the bands (without input gain) and that of the profile's filters. */
    fun fitErrorDb(profile: EqProfile, settings: DpEqSettings, loHz: Double = 40.0, hiHz: Double = 5_000.0): Double {
        val freqs = grid.filter { it in loHz..hiHz }.toDoubleArray()
        val real = realizedDb(settings.copy(inputGainDb = 0f), freqs)
        val want = profile.filtersResponseDb(freqs)
        return sqrt(freqs.indices.sumOf { (real[it] - want[it]).pow(2) } / freqs.size)
    }

    /** Cutoff frequency that falls on bin [stop] (quarter-bin margin against rounding). */
    private fun cutoffFor(stop: Int): Float =
        if (stop >= half) (sampleRate / 2.0).toFloat() else ((stop + 0.25) * binHz).toFloat()

    /**
     * Placement: fine partition then Ward merges down to [bandCount] segments. Returns the last bin of each band.
     * [lowStop] ≥ 0: the bins up to it make one band, never split.
     */
    private fun placeBands(rate: Int, response: (Double) -> Double, lowStop: Int = -1): IntArray {
        val wanted = if (lowStop >= 0) bandCount - 1 else bandCount
        val segStop = ArrayList<Int>()
        val segW = ArrayList<Double>()
        val segV = ArrayList<Double>()
        val perBinTop = min(half - 1, floor(500.0 / binHz).toInt())
        for (k in lowStop + 1..perBinTop) {
            val kk = max(k, 1).toDouble()
            val f = k * binHz
            segStop += k
            segW += ln((kk + 0.5) / (kk - 0.5)) * importance(f)
            segV += response(max(f, 1.0))
        }
        var k = perBinTop + 1
        while (k <= half) {
            val group = floor(48.0 * log2(k * binHz / 500.0)).toInt()
            var e = k
            while (e + 1 <= half && floor(48.0 * log2((e + 1) * binHz / 500.0)).toInt() == group) e++
            val fLo = (k - 0.5) * binHz
            val fHi = (e + 0.5) * binHz
            val fc = sqrt(fLo * fHi).coerceAtMost(0.49 * rate)
            segStop += e
            segW += ln(fHi / fLo) * importance(fc)
            segV += response(fc)
            k = e + 1
        }
        // Ward merges: at each step, merge the two neighbours whose merging adds the least error.
        while (segStop.size > wanted) {
            var best = 0
            var bestCost = Double.MAX_VALUE
            for (i in 0 until segStop.size - 1) {
                val w1 = segW[i]; val w2 = segW[i + 1]
                val d = segV[i] - segV[i + 1]
                val cost = w1 * w2 / (w1 + w2) * d * d
                if (cost < bestCost) { bestCost = cost; best = i }
            }
            val w = segW[best] + segW[best + 1]
            segV[best] = (segW[best] * segV[best] + segW[best + 1] * segV[best + 1]) / w
            segW[best] = w
            segStop[best] = segStop[best + 1]
            segStop.removeAt(best + 1); segW.removeAt(best + 1); segV.removeAt(best + 1)
        }
        return if (lowStop >= 0) intArrayOf(lowStop) + segStop.toIntArray() else segStop.toIntArray()
    }

    /** Importance of a frequency for placement: the corrected band counts, the rest much less. */
    private fun importance(f: Double) = if (f in 35.0..6_000.0) 1.0 else 0.05

    /** Damped Gauss–Newton (Levenberg–Marquardt) on the band gains, in dB. [holdFirst]: the first band keeps its value. */
    private fun fitGains(
        stops: IntArray, target: DoubleArray, rate: Int, response: (Double) -> Double, holdFirst: Boolean,
    ): DoubleArray {
        val nb = stops.size
        // Bin → band.
        val bandOf = IntArray(half + 1) { -1 }
        var start = 0
        for (b in 0 until nb) {
            for (k in start..min(stops[b], half - 1)) bandOf[k] = b
            start = stops[b] + 1
        }
        // Starting value: profile response at the centre of each band.
        val x = DoubleArray(nb)
        start = 0
        val reg = DoubleArray(nb)
        for (b in 0 until nb) {
            val fLo = max(start * binHz, 1.0)
            val fHi = max(stops[b] * binHz, fLo)
            x[b] = response(sqrt(fLo * fHi).coerceAtMost(0.49 * rate))
            // Bands outside the useful range (below 25 Hz, above 10 kHz): weakly constrained by the grid,
            // they are held close to the profile to avoid aberrant gains that would cost headroom.
            val centre = sqrt(fLo * fHi)
            reg[b] = if (centre < 25.0 || centre > 10_000.0) 0.05 else REGULARIZATION
            start = stops[b] + 1
        }
        if (holdFirst) reg[0] = 1e6
        val x0 = x.copyOf()

        // Grid kernels grouped by band (the Nyquist bin, fixed, is apart).
        val nG = grid.size
        val gBands = arrayOfNulls<IntArray>(nG)
        val gW = arrayOfNulls<DoubleArray>(nG)
        val gFixed = DoubleArray(nG)
        for (i in 0 until nG) {
            val kern = gridKernels[i]
            val acc = LinkedHashMap<Int, Double>()
            for (j in kern.bins.indices) {
                val b = bandOf[kern.bins[j]]
                if (b < 0) gFixed[i] += kern.weights[j] else acc[b] = (acc[b] ?: 0.0) + kern.weights[j]
            }
            gBands[i] = acc.keys.toIntArray()
            gW[i] = acc.values.toDoubleArray()
        }
        val sw = DoubleArray(nG) { sqrt(gridWeight[it]) }


        fun evaluate(xs: DoubleArray, h: DoubleArray): Double {
            var cost = 0.0
            for (i in 0 until nG) {
                var s = gFixed[i]
                val bs = gBands[i]!!; val ws = gW[i]!!
                for (j in bs.indices) s += ws[j] * dbToLin(xs[bs[j]])
                h[i] = s
                val r = sw[i] * (linToDb(s) - target[i])
                cost += r * r
            }
            for (b in 0 until nb) { val d = xs[b] - x0[b]; cost += reg[b] * d * d }
            return cost
        }

        val h = DoubleArray(nG)
        var cost = evaluate(x, h)
        var lambda = 1e-3
        val a = Array(nb) { DoubleArray(nb) }
        val g = DoubleArray(nb)
        val trialH = DoubleArray(nG)
        repeat(MAX_ITERATIONS) {
            for (row in a) row.fill(0.0)
            g.fill(0.0)
            for (i in 0 until nG) {
                val bs = gBands[i]!!; val ws = gW[i]!!
                val r = sw[i] * (linToDb(h[i]) - target[i])
                // d(dB)/dx_b = K_ib · g_b / H_i
                val jac = DoubleArray(bs.size) { sw[i] * ws[it] * dbToLin(x[bs[it]]) / h[i] }
                for (u in bs.indices) {
                    g[bs[u]] -= jac[u] * r
                    for (v in bs.indices) a[bs[u]][bs[v]] += jac[u] * jac[v]
                }
            }
            for (b in 0 until nb) { a[b][b] += reg[b]; g[b] -= reg[b] * (x[b] - x0[b]) }
            var accepted = false
            while (!accepted && lambda < 1e6) {
                val damped = Array(nb) { r -> DoubleArray(nb) { c -> a[r][c] + if (r == c) lambda * (a[r][r] + 1e-6) else 0.0 } }
                val step = solve(damped, g.copyOf())
                if (step == null) { lambda *= 10; continue }
                val trial = DoubleArray(nb) { (x[it] + step[it]).coerceIn(MIN_GAIN_DB, MAX_GAIN_DB) }
                val trialCost = evaluate(trial, trialH)
                if (trialCost < cost) {
                    val gain = (cost - trialCost) / max(cost, 1e-12)
                    System.arraycopy(trial, 0, x, 0, nb)
                    System.arraycopy(trialH, 0, h, 0, nG)
                    cost = trialCost
                    lambda = max(lambda / 4, 1e-7)
                    accepted = true
                    if (gain < 1e-5) return x
                } else {
                    lambda *= 8
                }
            }
            if (!accepted) return x
        }
        return x
    }

    companion object {
        const val DEFAULT_FFT_SIZE = 8_192
        /**
         * 32, not 64 (D79): on a Pixel 8 Pro (Android 17), an effect asked for 64 bands kept 32 of them and the default
         * 10 ms block. Cost of 32 on two measured rooms: 0.31 dB rms of fit error (40 Hz–5 kHz) instead of 0.17.
         */
        const val DEFAULT_BAND_COUNT = 32
        const val KERNEL_HALF_WIDTH = 8
        private const val MAX_ITERATIONS = 25
        private const val REGULARIZATION = 1e-4
        private const val MIN_GAIN_DB = -40.0
        private const val MAX_GAIN_DB = 24.0

        /**
         * Block duration (ms) that gives an FFT of [fftSize] points at 44.1 and 48 kHz: AOSP takes the
         * power of 2 above duration × fs / 1000. 0.9 × N / 48 kHz suits both.
         */
        fun frameDurationMsFor(fftSize: Int): Float = (0.9 * fftSize * 1000.0 / 48_000.0).toFloat()

        /**
         * FFT size AOSP picks for a block duration [frameDurationMs] at [sampleRate]:
         * power of 2 greater than or equal to duration × fs / 1000, clamped to 8..16384.
         * With the effect's duration (153.6 ms): 8192 at 44.1 and 48 kHz, 16384 at 88.2 and 96 kHz
         * (LDAC without hardware offload), 16384 (limit) at 176.4 and 192 kHz.
         */
        fun fftSizeAt(sampleRate: Int, frameDurationMs: Float = frameDurationMsFor(DEFAULT_FFT_SIZE)): Int {
            val target = (frameDurationMs.toDouble() * sampleRate / 1000.0).toInt()
            var n = 8
            while (n < target && n < 16_384) n *= 2
            return n
        }

        /**
         * Translation for an output whose mixer runs at [sampleRate], with the FFT size that
         * the effect (created with [frameDurationMsFor] of [DEFAULT_FFT_SIZE]) will actually have at that rate.
         */
        fun forOutput(sampleRate: Int): DynamicsProcessingMapper =
            DynamicsProcessingMapper(sampleRate = sampleRate, fftSize = fftSizeAt(sampleRate))

        private fun dbToLin(db: Double) = 10.0.pow(db / 20.0)
        private fun linToDb(v: Double) = 20.0 * log10(max(v, 1e-12))
        private fun normalizeInPlace(v: DoubleArray) { val s = v.sum(); for (i in v.indices) v[i] /= s }

        /** Gaussian elimination with partial pivoting; null if singular. */
        private fun solve(a: Array<DoubleArray>, b: DoubleArray): DoubleArray? {
            val n = b.size
            for (col in 0 until n) {
                var piv = col
                for (r in col + 1 until n) if (abs(a[r][col]) > abs(a[piv][col])) piv = r
                if (abs(a[piv][col]) < 1e-14) return null
                if (piv != col) {
                    val t = a[piv]; a[piv] = a[col]; a[col] = t
                    val tb = b[piv]; b[piv] = b[col]; b[col] = tb
                }
                for (r in col + 1 until n) {
                    val factor = a[r][col] / a[col][col]
                    if (factor == 0.0) continue
                    for (c in col until n) a[r][c] -= factor * a[col][c]
                    b[r] -= factor * b[col]
                }
            }
            val out = DoubleArray(n)
            for (r in n - 1 downTo 0) {
                var s = b[r]
                for (c in r + 1 until n) s -= a[r][c] * out[c]
                out[r] = s / a[r][r]
            }
            return out
        }
    }
}
