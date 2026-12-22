// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Simulation of the recording of a point, as the app captures it: silence before playback,
 * [SweepPlan] sequence played by a known "speaker + room" (biquads + echoes), fractional Bluetooth
 * latency, exact clock drift (the sweep is recomputed in continuous time on
 * the playback clock), white noise + low rumble.
 *
 * Rate defects seen on the real measurements (sprint 2, Bose Solo over A2DP): [ratePpmAt] gives
 * a playback rate that VARIES over time (in ppm, as a function of the playback time in s since
 * the start of playback) and [gaps] inserts silences into the playback (underrun: the
 * playback stops for [duration] s at the given playback time, then resumes where it was).
 */
class PointScenario(
    val plan: SweepPlan = SweepPlan(),
    val latencyS: Double = 0.6,
    val driftPpm: Double = 0.0,
    val playStartIndex: Int = 12_000,
    /** Overall (linear) gain of the chain. */
    val gain: Double = 0.4,
    val system: List<BiquadCoefficients> = defaultSystem(plan.sampleRate),
    /** Echoes (delay in s, gain). */
    val echoes: List<Pair<Double, Double>> = listOf(0.0019 to 0.35, 0.0073 to -0.2),
    val whiteNoiseRms: Double = 3e-5,
    val rumbleRms: Double = 3e-4,
    val seed: Int = 7,
    val ratePpmAt: ((Double) -> Double)? = null,
    /** (playback time in s, duration of the inserted silence in s). */
    val gaps: List<Pair<Double, Double>> = emptyList(),
) {
    val fs = plan.sampleRate

    /** True response (dB) of the chain at frequency [f], gain included. */
    fun trueDb(f: Double): Double {
        var re = 1.0
        var im = 0.0
        for ((d, g) in echoes) {
            val dd = (d * fs).roundToInt().toDouble() / fs
            re += g * cos(2 * PI * f * dd)
            im -= g * sin(2 * PI * f * dd)
        }
        return 20 * log10(gain) + system.sumOf { it.magnitudeDb(f, fs) } + 10 * log10(re * re + im * im)
    }

    /**
     * True level (dB) of the grid cell around [f] (±1/96 octave): average of the power, as [FrequencyResponse.fromImpulse]
     * gives it (D64). Differs from [trueDb] where the echoes make a comb finer than the cell, from about 5 kHz.
     */
    fun trueCellDb(f: Double): Double {
        val n = 200
        val lo = f * 2.0.pow(-1.0 / 96)
        val hi = f * 2.0.pow(1.0 / 96)
        return 10 * log10((0 until n).sumOf { 10.0.pow(trueDb(lo + (hi - lo) * (it + 0.5) / n) / 10) } / n)
    }

    fun record(): DoubleArray {
        val total = playStartIndex + plan.playbackLength + plan.recordAfterPlayback
        val y = if (ratePpmAt != null || gaps.isNotEmpty()) playedWithTimeMap(total) else playedConstantRate(total)
        var out = y
        for (c in system) out = Biquad(c).process(out)
        val dry = out.copyOf()
        for ((d, g) in echoes) {
            val n = (d * fs).roundToInt()
            for (i in n until out.size) out[i] += g * dry[i - n]
        }
        val rnd = Random(seed)
        val rumble = DoubleArray(total) { gaussian(rnd) }
        val lp = Biquad(BandLimiter.lowPass(80.0, 0.7, fs)).process(rumble)
        val lpRms = sqrt(lp.sumOf { it * it } / lp.size)
        for (i in out.indices) out[i] = gain * out[i] + whiteNoiseRms * gaussian(rnd) + rumbleRms * lp[i] / lpRms
        return out
    }

    /** Sweeps captured with a constant drift (exact calculation in continuous time). */
    private fun playedConstantRate(total: Int): DoubleArray {
        val y = DoubleArray(total)
        val a = 1.0 + driftPpm * 1e-6
        val sweep = plan.sweep
        val rate = ln(sweep.endHz / sweep.startHz)
        val k = 2.0 * PI * sweep.startHz * sweep.durationS / rate
        val amp = 10.0.pow(sweep.peakDbfs / 20.0)
        val dur = (plan.sweepLength - 1).toDouble() / fs
        for (s in 0 until plan.sweepsPerPoint) {
            // Start of the sweep in capture time (s).
            val t0 = (playStartIndex.toDouble() / fs) + latencyS + plan.sweepStart(s).toDouble() / fs * a
            val i0 = (t0 * fs).toInt()
            val i1 = ((t0 + dur * a) * fs).toInt() + 2
            for (i in i0..i1) {
                if (i !in y.indices) continue
                val t = (i / fs.toDouble() - t0) / a // time on the playback clock
                if (t < 0 || t > dur) continue
                val pos = minOf(t, dur - t)
                val fade = if (pos >= sweep.fadeS) 1.0 else 0.5 * (1 - cos(PI * pos / sweep.fadeS))
                y[i] = amp * fade * sin(k * (exp(t / sweep.durationS * rate) - 1.0))
            }
        }
        return y
    }

    /**
     * Sweeps captured with a variable rate and gaps: table playback time → capture
     * time in 1 ms steps (integrated rate, jumps at the gaps), inverted sample by sample.
     */
    private fun playedWithTimeMap(total: Int): DoubleArray {
        val dt = 0.001
        val tau = ArrayList<Double>()
        val cap = ArrayList<Double>()
        var t = 0.0
        var c = playStartIndex.toDouble() / fs + latencyS
        val pending = gaps.sortedBy { it.first }.toMutableList()
        val end = plan.playbackLength.toDouble() / fs + 0.1
        tau += t; cap += c
        while (t < end) {
            val r = ratePpmAt?.invoke(t + dt / 2) ?: driftPpm
            t += dt
            c += dt * (1.0 + r * 1e-6)
            tau += t; cap += c
            while (pending.isNotEmpty() && pending[0].first <= t) {
                // Gap: the playback time stops, the capture continues.
                c += pending.removeAt(0).second
                tau += t; cap += c
            }
        }
        val sweep = plan.sweep
        val rate = ln(sweep.endHz / sweep.startHz)
        val k = 2.0 * PI * sweep.startHz * sweep.durationS / rate
        val amp = 10.0.pow(sweep.peakDbfs / 20.0)
        val dur = (plan.sweepLength - 1).toDouble() / fs
        val y = DoubleArray(total)
        var j = 0
        for (i in 0 until total) {
            val ci = i.toDouble() / fs
            if (ci < cap[0]) continue
            while (j + 1 < cap.size && cap[j + 1] <= ci) j++
            if (j + 1 >= cap.size) break
            if (tau[j + 1] == tau[j]) continue // during a gap: silence
            val p = tau[j] + (ci - cap[j]) / (cap[j + 1] - cap[j]) * (tau[j + 1] - tau[j])
            for (s in 0 until plan.sweepsPerPoint) {
                val ts = p - plan.sweepStart(s).toDouble() / fs
                if (ts < 0 || ts > dur) continue
                val pos = minOf(ts, dur - ts)
                val fade = if (pos >= sweep.fadeS) 1.0 else 0.5 * (1 - cos(PI * pos / sweep.fadeS))
                y[i] = amp * fade * sin(k * (exp(ts / sweep.durationS * rate) - 1.0))
            }
        }
        return y
    }

    companion object {
        /** Small speaker in a room: low cutoff, modes, bump, attenuated treble, microphone. */
        fun defaultSystem(fs: Int) = listOf(
            BandLimiter.highPass(65.0, 0.8, fs),
            EqFilter(FilterType.PEAKING, 45.0, 6.0, 5.0).coefficients(fs),
            EqFilter(FilterType.PEAKING, 130.0, -7.0, 4.0).coefficients(fs),
            EqFilter(FilterType.PEAKING, 900.0, 3.0, 1.4).coefficients(fs),
            EqFilter(FilterType.HIGH_SHELF, 6_000.0, -4.0, 0.7).coefficients(fs),
            BandLimiter.lowPass(17_000.0, 0.7, fs),
        )

        fun gaussian(rnd: Random): Double {
            var u: Double
            do { u = rnd.nextDouble() } while (u == 0.0)
            return sqrt(-2.0 * ln(u)) * cos(2 * PI * rnd.nextDouble())
        }
    }
}
