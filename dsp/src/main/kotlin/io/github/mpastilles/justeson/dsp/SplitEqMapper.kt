// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.max
import kotlin.math.pow

/**
 * Translation for phones whose DynamicsProcessing only keeps a short block (D82; Pixel 8 Pro: 10 ms at most, i.e.
 * 94 Hz per bin at 48 kHz). Different gains from one bin to the next would then give almost no correction in the bass,
 * and audible false tones. The work is shared between two effects:
 * - below [SPLIT_HZ], the classic Android equalizer ([ClassicEq]): five wide bands, only ever used to CUT;
 * - DynamicsProcessing: ONE gain for everything below [SPLIT_HZ] (it raises the whole bass if needed), and its other
 *   bands above, where they also make up for what the classic bands do there.
 * Narrow bumps of the bass are out of reach: [realizedDb] says so honestly.
 *
 * [classic] false: no usable classic equalizer, the bass only gets the common gain.
 */
class SplitEqMapper(sampleRate: Int, fftSize: Int, val classic: Boolean) : AndroidEqMapper {
    private val dp = DynamicsProcessingMapper(sampleRate, fftSize)
    private val rate = sampleRate

    /** Fitting grid of the bass, and the response of each classic band at each level on it. */
    private val low = LogGrid.create(30.0, SPLIT_HZ, 24)
    private val table = Array(FITTED_BANDS) { b ->
        Array(-ClassicEq.MIN_DB + 1) { cut -> DoubleArray(low.size) { ClassicEq.bandDb(b, -cut, low[it], rate) } }
    }

    override fun map(profile: EqProfile, intensity: Double): DpEqSettings {
        val p = profile.withIntensity(intensity.coerceIn(0.0, 1.0))
        val want = p.filtersResponseDb(low)
        val (levels, common) = fitBass(want)
        val settings = dp.mapAbove(p.preampDb, SPLIT_HZ, common) { f ->
            // Beyond the range of the profile's filters, the last value is kept.
            val g = f.coerceAtMost(0.49 * minOf(p.sampleRate, rate))
            p.filtersResponseDb(g) - ClassicEq.responseDb(levels, g, rate)
        }
        return if (classic) settings.copy(classicDb = levels) else settings
    }

    override fun realizedDb(settings: DpEqSettings, freqsHz: DoubleArray): DoubleArray {
        val r = dp.realizedDb(settings, freqsHz)
        if (settings.classicDb.isEmpty()) return r
        return DoubleArray(r.size) { r[it] + ClassicEq.responseDb(settings.classicDb, freqsHz[it].coerceIn(1.0, 0.49 * rate), rate) }
    }

    /**
     * Whole-dB cuts of the first [FITTED_BANDS] classic bands, and the common gain of the bass, that come closest to
     * [want] on [low]: every combination is tried, the best common gain being the mean of what is left. Small cost per
     * dB, so that a useless pair of opposite gains is never chosen.
     */
    private fun fitBass(want: DoubleArray): Pair<List<Int>, Double> {
        val n = low.size
        var best = Double.MAX_VALUE
        var cuts = IntArray(FITTED_BANDS)
        var common = 0.0
        val left = DoubleArray(n)
        val top = if (classic) -ClassicEq.MIN_DB else 0
        for (a in 0..top) for (b in 0..top) {
            val ta = table[0][a]; val tb = table[1][b]
            var sum = 0.0
            for (i in 0 until n) { left[i] = want[i] - ta[i] - tb[i]; sum += left[i] }
            val g = (sum / n).coerceIn(-MAX_COMMON_DB, MAX_COMMON_DB)
            var cost = 0.0
            for (i in 0 until n) cost += (left[i] - g).pow(2)
            // What DynamicsProcessing has to raise: the whole bass, or what the 60 and 230 Hz bands take off higher up.
            val raised = max(g, -ClassicEq.bandDb(0, -a, SPILL_HZ, rate) - ClassicEq.bandDb(1, -b, SPILL_HZ, rate))
            cost = cost / n + LEVEL_COST * (a * a + b * b) + RAISE_COST * max(0.0, raised).pow(2)
            if (cost < best) { best = cost; cuts = intArrayOf(a, b); common = g }
        }
        return List(ClassicEq.CENTRES_HZ.size) { if (it < FITTED_BANDS) -cuts[it] else 0 } to common
    }

    companion object {
        const val SPLIT_HZ = 400.0
        /** 60 and 230 Hz. 910 Hz was tried: no gain in the bass unless 10 dB of volume are lost. */
        private const val FITTED_BANDS = 2
        private const val MAX_COMMON_DB = 12.0
        private const val LEVEL_COST = 1e-3
        private const val SPILL_HZ = 500.0
        /** Whatever is raised costs headroom, hence volume. On two measured rooms: about 2 dB lost, 0.1 to 0.3 dB of accuracy. */
        private const val RAISE_COST = 0.06
    }
}

/**
 * The classic Android equalizer as AOSP computes it (LVM bundle, `LVEQNB_CalcCoef.cpp`, read on 26/12/2026): five
 * peaking filters in series, Q 0.96, levels rounded to a whole dB. The width is that of 1 + G·bandpass: for a
 * cut, the bandpass is widened by 1/(1+G), so a cut is the exact inverse of the same boost. Any band above 0 dB makes
 * the bundle lower the whole volume (`limitLevel`): only cuts are used.
 */
object ClassicEq {
    val CENTRES_HZ: List<Int> = listOf(60, 230, 910, 3_600, 14_000)
    const val MIN_DB = -15
    private const val Q = 0.96

    fun bandDb(band: Int, levelDb: Int, f: Double, sampleRate: Int): Double {
        if (levelDb == 0) return 0.0
        val half = 10.0.pow(-kotlin.math.abs(levelDb) / 40.0)
        // Same curve written as the peaking filter of [EqFilter], whose Q is taken at half the gain in dB.
        return EqFilter(FilterType.PEAKING, CENTRES_HZ[band].toDouble(), levelDb.toDouble(), Q * half).magnitudeDb(f, sampleRate)
    }

    fun responseDb(levels: List<Int>, f: Double, sampleRate: Int): Double =
        levels.indices.sumOf { bandDb(it, levels[it], f, sampleRate) }
}
