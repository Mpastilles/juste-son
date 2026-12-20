// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Test sine at a given peak level, with raised-cosine fades against clicks. */
object TestTone {
    fun generate(
        freqHz: Double,
        peakDbfs: Double,
        durationS: Double,
        sampleRate: Int = 48_000,
        fadeS: Double = 0.01,
    ): DoubleArray {
        require(freqHz > 0.0 && freqHz < sampleRate / 2.0)
        require(durationS > 0.0 && fadeS >= 0.0 && 2 * fadeS <= durationS)
        require(peakDbfs <= 0.0)
        val n = (durationS * sampleRate).roundToInt()
        val fadeLen = (fadeS * sampleRate).roundToInt()
        val amp = 10.0.pow(peakDbfs / 20.0)
        val w = 2.0 * PI * freqHz / sampleRate
        return DoubleArray(n) { i ->
            val pos = min(i, n - 1 - i)
            val g = if (fadeLen == 0 || pos >= fadeLen) 1.0 else 0.5 * (1.0 - cos(PI * pos / fadeLen))
            amp * g * sin(w * i)
        }
    }
}

/**
 * Level measurement of a sinusoid of known frequency, block by block.
 *
 * Each block (40 ms by default, Hann window) is projected onto cos and sin at the
 * frequency sought (windowed Goertzel). The result is the peak amplitude of the sinusoid: a sine at
 * −24 dBFS peak reads −24 dBFS. Noise only enters within the equivalent bandwidth of the window
 * (1.5 / 0.04 s ≈ 38 Hz): wideband noise, mains hum or voices away from 1 kHz
 * are rejected. A clock drift (a few hundred ppm, i.e. < 1 Hz) changes nothing.
 *
 * The "power" of a block is the squared peak amplitude (A²). For noise alone, its average
 * is the noise power in the window's band, in the same unit: the two can be
 * compared and subtracted directly.
 */
class ToneMeter(val freqHz: Double, val sampleRate: Int = 48_000, windowS: Double = 0.04) {
    val windowLength: Int = (windowS * sampleRate).roundToInt()
    private val wc = DoubleArray(windowLength)
    private val ws = DoubleArray(windowLength)
    private val norm: Double

    init {
        require(windowLength >= 16)
        var sum = 0.0
        val w = 2.0 * PI * freqHz / sampleRate
        for (i in 0 until windowLength) {
            val hann = 0.5 * (1.0 - cos(2.0 * PI * (i + 0.5) / windowLength))
            wc[i] = hann * cos(w * i)
            ws[i] = hann * sin(w * i)
            sum += hann
        }
        norm = 2.0 / sum
    }

    /** Squared peak amplitude of the sinusoid in the block starting at [start]. */
    fun blockPower(x: DoubleArray, start: Int): Double {
        var re = 0.0
        var im = 0.0
        for (i in 0 until windowLength) {
            val v = x[start + i]
            re += v * wc[i]
            im += v * ws[i]
        }
        return (re * re + im * im) * norm * norm
    }

    /** Power of each block, blocks spaced by [hop] samples (block k = [k·hop, k·hop + window)). */
    fun profile(x: DoubleArray, hop: Int): DoubleArray {
        if (x.size < windowLength) return DoubleArray(0)
        val count = (x.size - windowLength) / hop + 1
        return DoubleArray(count) { blockPower(x, it * hop) }
    }

    /** Peak level (dBFS) of the sinusoid between [from] and [to], energy average of blocks. */
    fun levelDbfs(x: DoubleArray, from: Int = 0, to: Int = x.size): Double {
        require(to - from >= windowLength)
        val hop = windowLength / 4
        var s = 0.0
        var n = 0
        var k = from
        while (k + windowLength <= to) { s += blockPower(x, k); n++; k += hop }
        return ToneLinearity.powerToDb(s / n)
    }
}

/**
 * Microphone linearity test (US-02): 1 kHz played at −24 then −12 dBFS peak, the captured difference must
 * be 12 dB ± 0.5 dB (spec). All the calculation is here; the app only plays and records.
 */
object ToneLinearity {

    enum class Verdict { LINEAR, LIMITER_DETECTED, TOO_QUIET, CLIPPING, INCONCLUSIVE }

    /**
     * Played sequence: initial silence (the Bluetooth link wakes up during this silence, and the
     * background noise is measured), low tone, silence, high tone, short final silence.
     * 2 s tones: after 0.2 s of waiting, 1.7 s of analysis remain, enough to see a
     * slow gain control drift.
     */
    data class Schedule(
        val sampleRate: Int = 48_000,
        val freqHz: Double = 1_000.0,
        val lowPeakDbfs: Double = -24.0,
        val highPeakDbfs: Double = -12.0,
        val leadSilenceS: Double = 1.5,
        val toneS: Double = 2.0,
        val gapS: Double = 0.5,
        val tailSilenceS: Double = 0.3,
        val fadeS: Double = 0.01,
    ) {
        val expectedStepDb get() = highPeakDbfs - lowPeakDbfs
        val lowStartS get() = leadSilenceS
        val highStartS get() = leadSilenceS + toneS + gapS
        val totalS get() = leadSilenceS + 2 * toneS + gapS + tailSilenceS

        private fun n(s: Double) = (s * sampleRate).roundToInt()

        /** Full signal to play (mono). */
        fun playback(): DoubleArray {
            val out = DoubleArray(n(totalS))
            TestTone.generate(freqHz, lowPeakDbfs, toneS, sampleRate, fadeS).copyInto(out, n(lowStartS))
            TestTone.generate(freqHz, highPeakDbfs, toneS, sampleRate, fadeS).copyInto(out, n(highStartS))
            return out
        }
    }

    /** Measurement of a tone over its central part. */
    data class ToneStats(
        /** Peak level of the sinusoid, band noise subtracted (dBFS). */
        val levelDbfs: Double,
        /** Ratio to the noise power in the same band (dB). */
        val snrDb: Double,
        /** Level change between the start and end of the analysed part (dB, linear regression). */
        val driftDb: Double,
        /** Standard deviation of the block levels around the regression line (dB). */
        val roughnessDb: Double,
        /** Drift allowed given the noise (dB). */
        val driftLimitDb: Double,
        /** Irregularity allowed given the noise (dB). */
        val roughnessLimitDb: Double,
    )

    data class Analysis(
        val verdict: Verdict,
        /** Short explanation (diagnostic log). */
        val reason: String,
        val tonesFound: Boolean,
        val low: ToneStats,
        val high: ToneStats,
        val deltaDb: Double,
        /** Wideband background noise (RMS, dBFS) before the tones. */
        val noiseFloorDbfs: Double,
        /** Background noise in the measurement band around 1 kHz, same unit as the levels (dBFS). */
        val noiseInBandDbfs: Double,
        /** Sample peak over the tones area (whole recording if not found), dBFS. */
        val peakDbfs: Double,
        /** Delay between the playback command and the arrival of the sound at the microphone (s). */
        val latencyS: Double,
        /** 1 kHz level in the silence between the tones (dBFS). */
        val gapLevelDbfs: Double,
    )

    /** Peak above which the capture is considered clipped (spec). */
    const val CLIP_DBFS = -3.0

    /**
     * Minimum signal-to-noise ratio of the low tone in the band. At 20 dB, even if the
     * background noise rises by 6 dB during the tone (footsteps, ventilation), the level error
     * stays below 10·log10(1 + 10^−1.4) ≈ 0.17 dB, and random fluctuations averaged over
     * 1.7 s are below 0.05 dB: most of the ± 0.5 dB tolerance is kept for the microphone.
     * At 10 dB, a mere 3 dB change of the noise would already distort the level by 0.8 dB.
     */
    const val MIN_SNR_DB = 20.0

    /** Below this, the high tone is not considered found. */
    const val DETECT_SNR_DB = 10.0

    /**
     * Minimum drift reported as active gain control over 1.7 s. An AGC moving by 0.5 dB
     * in 1.7 s distorts a 6 s sweep by nearly 2 dB. A linear chain drifts by less than
     * 0.05 dB at 30 dB signal-to-noise ratio.
     */
    const val MAX_DRIFT_DB = 0.5

    /** Irregularity beyond which the measurement is disturbed (Bluetooth dropout, noise, movement). */
    const val MAX_ROUGHNESS_DB = 1.5

    /** The silence between the tones must be at least this many dB below the low tone. */
    const val MIN_GAP_DROP_DB = 6.0

    // Analysis step and margins in each tone.
    private const val HOP_S = 0.01
    private const val CORE_SKIP_START_S = 0.2
    private const val CORE_SKIP_END_S = 0.1
    private const val NOISE_START_S = 0.15
    private const val NOISE_MARGIN_S = 0.05

    fun powerToDb(p: Double) = 10.0 * log10(max(p, 1e-15))

    /**
     * Analyses a recording.
     *
     * @param playStartSample position in the recording where playback was started (lower bound:
     *   the sound cannot arrive earlier). The background noise is measured from 0.15 s up to the expected
     *   start of the low tone, the latency (Bluetooth: 100 to 300 ms, sometimes more) being unknown.
     * @param maxLatencyS maximum delay searched.
     */
    fun analyse(
        recording: DoubleArray,
        schedule: Schedule = Schedule(),
        playStartSample: Int = 0,
        maxLatencyS: Double = 1.2,
    ): Analysis {
        val fs = schedule.sampleRate
        val meter = ToneMeter(schedule.freqHz, fs)
        val w = meter.windowLength
        val hop = (HOP_S * fs).roundToInt()
        val p = meter.profile(recording, hop)
        val prefix = DoubleArray(p.size + 1).also { for (i in p.indices) it[i + 1] = it[i] + p[i] }
        fun mean(a: Int, b: Int): Double = if (b <= a) 0.0 else (prefix[b] - prefix[a]) / (b - a)
        fun blocksS(s: Double) = (s * fs / hop).roundToInt()

        // Background noise, before any possible arrival of the sound.
        val nominalLow = playStartSample + (schedule.lowStartS * fs).roundToInt()
        val noiseFrom = (NOISE_START_S * fs).roundToInt()
        val noiseTo = min(nominalLow - (NOISE_MARGIN_S * fs).roundToInt(), recording.size)
        val noiseOk = noiseTo - noiseFrom >= 4 * w
        val noiseFloorDbfs = if (noiseOk) MeasurementChecks.rmsDbfs(recording, noiseFrom, noiseTo) else -150.0
        val kNoiseA = (noiseFrom + hop - 1) / hop
        val kNoiseB = (noiseTo - w) / hop + 1
        val noiseP = if (noiseOk) mean(kNoiseA, kNoiseB) else 1e-15
        val wholePeak = MeasurementChecks.peakDbfs(recording)

        // Latency search: "two tones" model slid over the 1 kHz energy profile.
        // The sum is maximal when the high tone (16 times more energy) is well aligned.
        val nTone = ((schedule.toneS * fs - w) / hop).toInt() + 1
        val offHigh = blocksS(schedule.toneS + schedule.gapS)
        val bFrom = max(0, (nominalLow - (NOISE_MARGIN_S * fs).roundToInt()) / hop)
        val bTo = min((nominalLow + (maxLatencyS * fs).roundToInt()) / hop, p.size - (offHigh + nTone))
        if (!noiseOk || bTo < bFrom) {
            val none = ToneStats(-150.0, 0.0, 0.0, 0.0, MAX_DRIFT_DB, MAX_ROUGHNESS_DB)
            return Analysis(
                if (wholePeak > CLIP_DBFS) Verdict.CLIPPING else Verdict.INCONCLUSIVE,
                "enregistrement trop court", false, none, none, 0.0, noiseFloorDbfs, powerToDb(noiseP), wholePeak, 0.0, -150.0,
            )
        }
        var best = bFrom
        var bestScore = -1.0
        for (b in bFrom..bTo) {
            val score = mean(b, b + nTone) + mean(b + offHigh, b + offHigh + nTone)
            if (score > bestScore) { bestScore = score; best = b }
        }
        val startSample = best * hop
        val latencyS = (startSample - nominalLow).toDouble() / fs

        // Central part of each tone.
        val coreA = blocksS(CORE_SKIP_START_S)
        val coreB = ((schedule.toneS - CORE_SKIP_END_S) * fs - w).toInt() / hop + 1
        val low = toneStats(p, best + coreA, best + coreB, noiseP, hop, fs, w)
        val high = toneStats(p, best + offHigh + coreA, best + offHigh + coreB, noiseP, hop, fs, w)
        val delta = high.levelDbfs - low.levelDbfs
        val gapA = best + blocksS(schedule.toneS + 0.15)
        val gapB = best + ((schedule.toneS + schedule.gapS - 0.05) * fs - w).toInt() / hop + 1
        val gapDb = powerToDb(mean(gapA, gapB))

        val spanFrom = max(0, startSample - (NOISE_MARGIN_S * fs).roundToInt())
        val spanTo = min(recording.size, startSample + ((schedule.highStartS - schedule.lowStartS + schedule.toneS + 0.3) * fs).roundToInt())
        val spanPeak = MeasurementChecks.peakDbfs(recording.copyOfRange(spanFrom, spanTo))

        val found = high.snrDb >= DETECT_SNR_DB
        val (verdict, reason) = when {
            !found && wholePeak > CLIP_DBFS -> Verdict.CLIPPING to "tonalités non trouvées, enregistrement saturé"
            // No 1 kHz captured without clipping: the sound does not reach the microphone (volume too low, speaker off).
            !found -> Verdict.TOO_QUIET to "aucun 1 kHz détecté (%.1f dB au-dessus du bruit)".format(high.snrDb)
            spanPeak > CLIP_DBFS -> Verdict.CLIPPING to "pic %.1f dBFS > %.0f dBFS".format(spanPeak, CLIP_DBFS)
            low.snrDb < MIN_SNR_DB -> Verdict.TOO_QUIET to "tonalité basse %.1f dB au-dessus du bruit (< %.0f)".format(low.snrDb, MIN_SNR_DB)
            gapDb > low.levelDbfs - MIN_GAP_DROP_DB -> Verdict.INCONCLUSIVE to "le 1 kHz ne s'arrête pas entre les tonalités"
            delta < -3.0 || delta > 2 * schedule.expectedStepDb - 4.0 -> Verdict.INCONCLUSIVE to "écart incohérent %.2f dB".format(delta)
            abs(low.driftDb) > low.driftLimitDb || abs(high.driftDb) > high.driftLimitDb ->
                Verdict.LIMITER_DETECTED to "gain qui dérive : %.2f dB (basse), %.2f dB (haute)".format(low.driftDb, high.driftDb)
            low.roughnessDb > low.roughnessLimitDb || high.roughnessDb > high.roughnessLimitDb ->
                Verdict.INCONCLUSIVE to "niveau instable : %.2f / %.2f dB".format(low.roughnessDb, high.roughnessDb)
            MeasurementChecks.isLinear(low.levelDbfs, high.levelDbfs, schedule.expectedStepDb) ->
                Verdict.LINEAR to "écart %.2f dB".format(delta)
            else -> Verdict.LIMITER_DETECTED to "écart %.2f dB au lieu de %.0f".format(delta, schedule.expectedStepDb)
        }
        return Analysis(verdict, reason, found, low, high, delta, noiseFloorDbfs, powerToDb(noiseP), if (found) spanPeak else wholePeak, latencyS, gapDb)
    }

    private fun toneStats(p: DoubleArray, a: Int, b: Int, noiseP: Double, hop: Int, fs: Int, w: Int): ToneStats {
        val n = b - a
        var meanP = 0.0
        for (k in a until b) meanP += p[k]
        meanP /= n
        val toneP = max(meanP - noiseP, 1e-15)
        val snr = powerToDb(toneP) - powerToDb(noiseP)

        // Linear regression of the level (dB) over time.
        val tMean = (n - 1) / 2.0
        var yMean = 0.0
        for (k in a until b) yMean += powerToDb(p[k])
        yMean /= n
        var sxy = 0.0
        var sxx = 0.0
        for (k in a until b) {
            val t = (k - a) - tMean
            sxy += t * (powerToDb(p[k]) - yMean)
            sxx += t * t
        }
        val slope = if (sxx > 0) sxy / sxx else 0.0
        var res = 0.0
        for (k in a until b) {
            val r = powerToDb(p[k]) - (yMean + slope * ((k - a) - tMean))
            res += r * r
        }
        val roughness = sqrt(res / max(n - 2, 1))
        val drift = slope * (n - 1)

        // Expected fluctuation of a block due to noise alone: 8.686 · √(Pb / 2Ps) dB.
        val sigma = 8.686 * sqrt(noiseP / (2.0 * toneP))
        // Overlapping Hann blocks: about one independent block per half window.
        val nIndep = max(2.0, n * hop / (w / 2.0))
        val driftLimit = max(MAX_DRIFT_DB, 4.0 * sigma * sqrt(12.0 / nIndep))
        val roughLimit = max(MAX_ROUGHNESS_DB, 3.0 * sigma)
        return ToneStats(powerToDb(toneP), snr, drift, roughness, driftLimit, roughLimit)
    }
}
