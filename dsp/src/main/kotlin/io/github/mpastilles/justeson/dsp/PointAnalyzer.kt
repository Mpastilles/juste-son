// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Reasons to redo a point (same names as PointIssue on the app side). */
enum class PointProblem { CLIPPING, LOW_SNR, SWEEPS_MISMATCH, GAIN_MOVED, NO_SIGNAL }

/**
 * What is needed to write a point's message: the problems and the figures quoted. [mismatchDb] and
 * [mismatchAtHz]: the deviation between sweeps shown (core of the band if it fails, elsewhere otherwise); [noiseChangeDb]:
 * noise after − before; [snrAtHz] NaN if unknown.
 */
data class PointMessageArgs(
    val problems: List<PointProblem>,
    val peakDbfs: Double,
    val snrDb: Double,
    val snrAtHz: Double,
    val minSnrDb: Double,
    val mismatchDb: Double,
    val mismatchAtHz: Double,
    val noiseChangeDb: Double,
)

/**
 * Thresholds of the checks of a point (US-04 CA2). Rationale:
 * - [maxPeakDbfs] −3 dBFS: capture headroom from the spec; beyond it, clipping of the microphone or of the
 *   converter is likely on the peaks.
 * - [minSnrDb] 20 dB, SNR PER FREQUENCY after deconvolution (and no longer 40 dB wideband on the
 *   raw signal, an ill-posed criterion: deconvolving a 6 s sweep rejects most of the noise,
 *   and low or high noise outside the useful band made correct measurements fail). The background
 *   noise measured before and after the sweeps (the louder of the two) goes through the same inverse
 *   filter and the same window as the response: the response is thus compared with the noise it actually
 *   contains, frequency by frequency, after 1/6-octave smoothing. At 20 dB, the noise is 0.1 times
 *   the response in amplitude: error ≤ 0.8 dB on an isolated bin in the worst case, 0.6 dB rms,
 *   and < 0.4 dB after the 1/6-octave smoothing (at least 3 independent 2 Hz bins from 40 Hz with
 *   the 500 ms window) and the average of 2 sweeps. Required over [snrCoreLoHz]–[snrCoreHiHz] (100 Hz–5 kHz),
 *   core of the correction band. Between 40 and 100 Hz (often below the speaker's cutoff) and
 *   above 5 kHz (outside the correction, uncalibrated microphone), a lower SNR does not fail
 *   the point: the reliable band ([PointAnalysis.reliableLowHz]–[PointAnalysis.reliableHighHz]) is
 *   exposed, passed on with the point's result, and the EQ calculation limits its corrected band to
 *   the intersection of the reliable bands of all points used ([ReliableBand]).
 *   The reported SNR ([PointAnalysis.snrDb]) is the MINIMUM over 100 Hz–5 kHz, not the median: the
 *   median would be comfortable even if a whole octave were buried in noise, whereas the
 *   correction needs every frequency of the band. The 1/6-octave smoothing prevents a single
 *   isolated bin (narrow room dip) from deciding alone.
 * - [maxMismatchDb] 1 dB between the sweeps of a point, checked AT THE RESOLUTION AND OVER THE BAND THAT
 *   THE CORRECTION ACTUALLY USES: curves smoothed as for the EQ calculation
 *   ([Smoothing.forCorrection]: 1/12 octave below 300 Hz, 1/3 above; above 500 Hz
 *   the EQ only places wide filters, Q ≤ 2, which a 1/6-octave detail does not move).
 *   Two sweeps played at the same spot should only differ by the noise; beyond that, a parasitic
 *   noise, a movement or a drifting gain has distorted a sweep. The threshold is therefore 1 dB BEYOND
 *   what the measured noise explains at this resolution (SNR at the same resolution, see
 *   [PointAnalyzer.mismatchToleranceDb]): at 1/3 octave (above 300 Hz), the noise
 *   adds only a few hundredths of a dB and the threshold stays 1 dB; at 1/12 octave below 300 Hz,
 *   only one to three independent bins, the noise alone creates 0.6 to 0.9 dB of deviation around
 *   100–160 Hz on the real measurements (SNR 23–27 dB) and the threshold rises there to 1.8–2.1 dB. Same rule
 *   in the core (100 Hz–[snrCoreHiHz], SNR ≥ [minSnrDb]) and elsewhere in the corrected band
 *   ([correctionLowHz]–100 Hz, or SNR < 20 dB, where the tolerance widens with the local noise);
 *   base 1 dB, or [mismatchHighBaseDb] 3 dB above [snrCoreHiHz] if the corrected band goes up there
 *   (calibrated microphone).
 *   ONLY the corrected band [correctionLowHz]–[correctionHighHz] can refuse the point: it follows
 *   [EqDesignConfig] (uncalibrated built-in microphone: 40 Hz–5 kHz; with a calibration file,
 *   20 Hz–20 kHz, see [forCorrection]). Above it (up to [mismatchHiHz]), the deviation, compared at
 *   third-octave, is only log information: uncorrected band, unreliable phone
 *   microphone, wavelengths of 2 to 7 cm that a millimetre movement (hand, head) is enough to
 *   change. The real measurements of sprint 2 show up to 3.7 dB of deviation at 1/6 octave around
 *   13–16 kHz with an SNR ≥ 40 dB, while the core stays below 0.9 dB.
 * - [gainMoveLimitDb] 1 dB (spec), in both directions: the background noise is compared before and after
 *   the sweeps in the band [gainLoHz]–[gainHiHz]. Wide band and above the rumble: the
 *   level there is mostly the microphone's self-noise, which follows its gain, and the estimate over 1.5 s is
 *   stable to a few hundredths of a dB. Sprint 1 saw the gain rise (+1.5 dB) at very low level.
 * - [minProminenceDb] 20 dB: peak of the impulse response against the noise that precedes it. For
 *   noise alone, the maximum of 10⁵ Gaussian samples is ≈ 14 dB above their root mean
 *   square; a real sweep far exceeds 40 dB thanks to the deconvolution gain.
 * - [irPreMs] 40 ms kept before the peak, with a fade-in of only [irFadeInMs] 10 ms at the start:
 *   real Bluetooth measurements (sprint 2) show a playback rate that varies during
 *   a sweep (up to ≈ 3,000 ppm); the bass then arrives up to 15 ms before the peak, which the old
 *   5 ms fade cut off. 30 ms flat tolerate ±5,000 ppm over 40 Hz–16 kHz; the distortion
 *   harmonics arrive much earlier (≥ 0.6 s before the peak) and stay out.
 */
data class PointAnalysisConfig(
    val maxPeakDbfs: Double = -3.0,
    val minSnrDb: Double = 20.0,
    val snrCoreLoHz: Double = 100.0,
    val snrCoreHiHz: Double = 5_000.0,
    val maxMismatchDb: Double = 1.0,
    /**
     * Band corrected by the EQ (same values as [EqDesignConfig.correctionLowHz] and
     * [EqDesignConfig.correctionHighHz]): the only band where the deviation between sweeps can refuse the point.
     * By default uncalibrated built-in microphone (40 Hz–5 kHz); see [forCorrection].
     */
    val correctionLowHz: Double = 40.0,
    val correctionHighHz: Double = 5_000.0,
    /** Top of the band where the deviation between sweeps is recorded for the logs (beyond the corrected band). */
    val mismatchHiHz: Double = 16_000.0,
    /** Base of the tolerance above [snrCoreHiHz], before the noise term. */
    val mismatchHighBaseDb: Double = 3.0,
    val gainMoveLimitDb: Double = 1.0,
    val minProminenceDb: Double = 20.0,
    /** Band of the wideband levels in the logs (sweep, noise). */
    val levelLoHz: Double = 40.0,
    val levelHiHz: Double = 16_000.0,
    val gainLoHz: Double = 500.0,
    val gainHiHz: Double = 8_000.0,
    /** Window of the impulse response (spec: 500 ms). */
    val irLengthMs: Double = 500.0,
    val irPreMs: Double = 40.0,
    val irFadeInMs: Double = 10.0,
    /**
     * Deconvolves by a stretched sweep when the average rate deviation between sweeps exceeds
     * [driftCompensationMinPpm]. Correct for a CONSTANT sample rate deviation; the
     * real Bluetooth measurements show a rate that varies from one sweep to the next, and the wide
     * window ([irPreMs]) is then enough to keep the magnitude exact. Disabled by default (see the tests).
     */
    val compensateDrift: Boolean = false,
    val driftCompensationMinPpm: Double = 2.0,
) {
    init {
        require(correctionLowHz > 0 && correctionHighHz > correctionLowHz)
    }

    companion object {
        /** Checks aligned on the corrected band of [eq] (calibrated microphone: 20 Hz–20 kHz, for example). */
        fun forCorrection(eq: EqDesignConfig) = PointAnalysisConfig(
            correctionLowHz = eq.correctionLowHz,
            correctionHighHz = eq.correctionHighHz,
            mismatchHiHz = max(16_000.0, eq.correctionHighHz),
        )
    }
}

/** Result of the analysis of a point. All curves on [freqs] (1/48 octave, 20 Hz–20 kHz). */
class PointAnalysis(
    val problems: List<PointProblem>,
    /** Message in French ready to display (empty if no problem): default text, see [messageArgs]. */
    val message: String,
    /** The same information as data, so that the application writes the message in the chosen language. */
    val messageArgs: PointMessageArgs,
    val freqs: DoubleArray,
    /** Energy average of the sweeps, unsmoothed, normalized to 0 dB over 500 Hz–2 kHz (zeros if NO_SIGNAL). */
    val levelDb: DoubleArray,
    /** Response of each sweep, not normalized (dB re full scale). */
    val sweepResponses: List<FrequencyResponse>,
    /**
     * Raw level of the point: mean (dB) of the sweeps' average response over 500 Hz–2 kHz BEFORE
     * normalization, i.e. what the normalization subtracts to obtain [levelDb]. Independent of the
     * level of the played sweep (inverse filter computed on the played sweep) and of any microphone calibration; follows
     * the speaker volume and the distance. Used for the volume check between points ([LevelConsistency]),
     * never in the calculation. NaN if NO_SIGNAL.
     */
    val rawLevelDb: Double,
    /** Minimum SNR (dB) over 100 Hz–5 kHz, per frequency after deconvolution, smoothed 1/6 octave. */
    val snrDb: Double,
    /** Frequency of this minimum. */
    val snrAtHz: Double,
    /** SNR per frequency on [freqs] (dB, smoothed 1/6 octave; empty if NO_SIGNAL). */
    val snrByFreqDb: DoubleArray,
    /** Continuous band around 1 kHz where the SNR reaches the threshold (NaN if 1 kHz itself is not in it). */
    val reliableLowHz: Double,
    val reliableHighHz: Double,
    val peakDbfs: Double,
    /**
     * Largest deviation between sweeps over 100 Hz–5 kHz in the corrected band (where the SNR is sufficient),
     * curves smoothed as for the correction calculation (1/12 octave below 300 Hz, 1/3 above).
     */
    val sweepMismatchDb: Double,
    /** Frequency where this deviation is largest. */
    val mismatchAtHz: Double,
    /**
     * Elsewhere in the corrected band (below 100 Hz, or insufficient SNR): deviation where it is
     * closest to its tolerance (or furthest beyond), and its frequency. 0 and NaN if no frequency.
     */
    val mismatchOutsideDb: Double,
    val mismatchOutsideAtHz: Double,
    /**
     * Above the corrected band (up to 16 kHz), third octave: largest deviation and its
     * frequency. Information only, never blocking; [mismatchAboveWarning] if it exceeds the
     * treble tolerance (3 dB + noise).
     */
    val mismatchAboveDb: Double,
    val mismatchAboveAtHz: Double,
    val mismatchAboveWarning: Boolean,
    /**
     * Deviation minus its tolerance, at the point of the corrected band closest to the threshold (or furthest beyond),
     * dB: > 0 if SWEEPS_MISMATCH. Used for logs and tests (clear or narrow verdict).
     */
    val sweepMismatchMarginDb: Double,
    val latencyMs: Double,
    /**
     * Average rate deviation between sweeps (ppm): measured spacing between peaks / expected spacing − 1;
     * > 0: the recording is longer than expected. 0 if a single sweep.
     */
    val clockDriftPpm: Double,
    val driftCompensated: Boolean,
    /**
     * For each sweep after the first: delay relative to the first in the treble (4–10 kHz) minus
     * in the midrange (300 Hz–1 kHz), ms. ≈ 0 if the rate is the same during both sweeps
     * (same constant); ≠ 0 if it varies during the measurement (Bluetooth link).
     */
    val warpMs: DoubleArray,
    /** RMS level of the captured sweep in the level band, dBFS. */
    val sweepLevelDbfs: Double,
    /** Background noise before the sweeps in the level band, dBFS. */
    val noiseDbfs: Double,
    /** Noise before and after in the gain check band, dBFS (NaN if not measurable). */
    val noiseBeforeDbfs: Double,
    val noiseAfterDbfs: Double,
    /** Weakest prominence of the impulse response peaks, dB. */
    val prominenceDb: Double,
    /** Positions of the sweeps' peaks in the recording (samples). */
    val arrivals: IntArray,
    val analysisMs: Long,
) {
    val ok: Boolean get() = problems.isEmpty()

    /** Wideband SNR of the raw signal (diagnostics only, old criterion). */
    val broadbandSnrDb: Double get() =
        if (sweepLevelDbfs.isNaN() || noiseDbfs.isNaN()) Double.NaN
        else 10 * log10(max(10.0.pow(sweepLevelDbfs / 10) - 10.0.pow(noiseDbfs / 10), 1e-30)) - noiseDbfs

    /** Summary for the logs. */
    fun summary(): String {
        fun f(v: Double) = String.format(Locale.ROOT, "%.2f", v)
        fun hz(v: Double) = if (v.isNaN()) "?" else v.roundToInt().toString()
        return "problèmes=$problems latence=${f(latencyMs)} ms cadence=${f(clockDriftPpm)} ppm " +
            "(compensée=$driftCompensated) déformation=${warpMs.joinToString(",") { f(it) }} ms " +
            "rsbMin=${f(snrDb)} dB à ${hz(snrAtHz)} Hz bandeFiable=${hz(reliableLowHz)}–${hz(reliableHighHz)} Hz " +
            "rsbLargeBande=${f(broadbandSnrDb)} dB sweep=${f(sweepLevelDbfs)} dBFS bruit=${f(noiseDbfs)} dBFS " +
            "niveauBrut=${f(rawLevelDb)} dB (500 Hz–2 kHz, avant normalisation) " +
            "pic=${f(peakDbfs)} dBFS écartSweeps=${f(sweepMismatchDb)} dB à ${hz(mismatchAtHz)} Hz " +
            "(marge au seuil ${f(sweepMismatchMarginDb)} dB) " +
            "(hors cœur ${f(mismatchOutsideDb)} dB à ${hz(mismatchOutsideAtHz)} Hz ; " +
            "au-dessus de la bande corrigée ${f(mismatchAboveDb)} dB à ${hz(mismatchAboveAtHz)} Hz, non bloquant" +
            "${if (mismatchAboveWarning) ", AVERTISSEMENT" else ""}) " +
            "bruitAvant=${f(noiseBeforeDbfs)} bruitAprès=${f(noiseAfterDbfs)} dBFS " +
            "proéminence=${f(prominenceDb)} dB pics=${arrivals.joinToString(",")} analyse=$analysisMs ms"
    }

    /** Smoothed SNR at a few frequencies, for the logs. */
    fun snrSummary(): String {
        if (snrByFreqDb.isEmpty()) return ""
        val fr = FrequencyResponse(freqs, snrByFreqDb)
        return listOf(40.0, 63.0, 100.0, 200.0, 500.0, 1_000.0, 2_000.0, 5_000.0, 10_000.0, 16_000.0)
            .joinToString(" ") { String.format(Locale.ROOT, "%.0f:%.0f", it, fr.valueAt(it)) }
    }
}

/**
 * Analysis of a point: locating the sweeps without knowing the latency, rate, deconvolution,
 * frequency response, SNR per frequency, checks. Pure Kotlin; no assumption about the device.
 *
 * Cost (target < 3 s on an entry-level phone): a single pair of 2¹⁹ FFTs to
 * deconvolve two sweeps at once (excerpts long enough to cover the whole searched latency,
 * hence no separate coarse pass), inverse filter kept from one point to the next, FFT tables
 * computed once, level filters applied to the useful excerpts only.
 */
class PointAnalyzer(val plan: SweepPlan, val config: PointAnalysisConfig = PointAnalysisConfig()) {

    private val fs = plan.sampleRate
    private val grid = LogGrid.create()

    private fun sec(s: Double) = (s * fs).roundToInt()

    /** Length of the deconvolved excerpts and corresponding FFT size. */
    private val extractLength get() = sec(0.1) + sec(plan.maxLatencyS) + plan.sweepLength + sec(0.5)
    private val fftSize get() = Fft.nextPowerOfTwo(extractLength)

    /**
     * Precomputes what depends only on the plan (inverse filter, FFT tables): to be called
     * during the recording, the analysis that follows then takes half as long (85 ms instead of 190 ms on the JVM).
     */
    fun prepare() {
        SweepInverse.cached(plan.sweep, fftSize)
        for (m in intArrayOf(65_536, 32_768, 8_192, 2_048)) Fft.transform(DoubleArray(m), DoubleArray(m))
    }

    /**
     * @param recording full recording, as floats (−1 to 1).
     * @param playStartIndex index of the recording where playback was started (lower bound:
     *   the latency is searched from −50 ms to [SweepPlan.maxLatencyS] beyond). 0 if unknown.
     * @param onProgress progress from 0 to 1.
     */
    fun analyse(recording: DoubleArray, playStartIndex: Int = 0, onProgress: (Double) -> Unit = {}): PointAnalysis {
        val t0 = System.nanoTime()
        val sweep = plan.sweep
        val len = plan.sweepLength
        val count = plan.sweepsPerPoint
        // Excerpt of each sweep: 0.1 s before its expected position without latency, the whole searched
        // latency, the sweep and at least 0.5 s of response.
        val margin = sec(0.1)
        val extractLength = this.extractLength
        val n = fftSize
        val nominal = SweepInverse.cached(sweep, n)
        onProgress(0.15)

        // 1. Deconvolution of all sweeps (in pairs) at their nominal positions.
        val starts = IntArray(count) { playStartIndex + plan.sweepStart(it) - margin }
        var raws = deconvolveAll(nominal, recording, starts, extractLength)
        onProgress(0.55)

        // 2. Peak of sweep 1 over the whole latency range, then of the following ones around the same position.
        val searchFrom = max(margin - sec(0.05), 0)
        val searchTo = margin + sec(plan.maxLatencyS)
        val peaks = IntArray(count)
        peaks[0] = peak(raws[0], searchFrom, searchTo)
        var minProminence = prominenceDb(raws[0], peaks[0], searchFrom)
        if (minProminence < config.minProminenceDb) return noSignal(recording, minProminence, t0)
        for (k in 1 until count) {
            peaks[k] = peak(raws[k], peaks[0] - sec(0.1), peaks[0] + sec(0.1))
            minProminence = min(minProminence, prominenceDb(raws[k], peaks[k], searchFrom))
        }
        if (minProminence < config.minProminenceDb) return noSignal(recording, minProminence, t0)

        // 3. Average rate: fine delay between the peak of sweep 1 and those of the following ones.
        var driftPpm = 0.0
        if (count >= 2) {
            val spacings = DoubleArray(count - 1) { (plan.sweepStart(it + 1) - plan.sweepStart(0)).toDouble() }
            val delays = DoubleArray(count - 1) { j ->
                val k = j + 1
                ClockDrift.delaySamples(raws[0], peaks[0], raws[k], peaks[k], fs) + (starts[k] - starts[0])
            }
            driftPpm = ClockDrift.driftPpm(spacings, delays)
        }
        var compensated = false
        if (config.compensateDrift && abs(driftPpm) >= config.driftCompensationMinPpm) {
            val inverse = SweepInverse(ClockDrift.stretched(sweep, driftPpm), n)
            raws = deconvolveAll(inverse, recording, starts, extractLength)
            for (k in 0 until count) peaks[k] = peak(raws[k], peaks[k] - sec(0.02), peaks[k] + sec(0.02))
            compensated = true
        }
        onProgress(0.75)

        // 4. Frequency responses of each sweep, then energy average.
        val irs = (0 until count).map { k ->
            Deconvolution.extractAt(
                raws[k], fs, peaks[k], preMs = config.irPreMs, fadeInMs = config.irFadeInMs, lengthMs = config.irLengthMs,
            )
        }
        val responses = irs.map { FrequencyResponse.fromImpulse(it, grid) }
        val mean = if (responses.size == 1) responses[0] else SpatialAverage.average(responses).mean
        val level = mean.normalized()
        // Level that the normalization subtracts: volume check between points only.
        val rawLevel = mean.meanDb(LevelConsistency.LEVEL_LO_HZ, LevelConsistency.LEVEL_HI_HZ)
        val warp = DoubleArray(count - 1) { warpMs(irs[0], irs[it + 1]) }
        val arrivals = IntArray(count) { starts[it] + peaks[it] }
        onProgress(0.85)

        // 5. SNR per frequency: background noise passed through the same inverse filter and the same window.
        val noiseFrom = arrivals[0] - sec(plan.noiseS + 0.1)
        val noiseTo = arrivals[0] - sec(0.1)
        val lastEnd = arrivals.last() + len
        val afterFrom = lastEnd + sec(plan.decayS)
        val afterTo = afterFrom + sec(plan.noiseAfterS)
        val noise = NoiseSpectrum.louder(
            NoiseSpectrum.welch(recording, noiseFrom, noiseTo, fs),
            NoiseSpectrum.welch(recording, afterFrom, afterTo, fs),
        )
        // SNR at two resolutions: 1/6 octave (LOW_SNR check, reliable band) and that of the correction
        // calculation (tolerance of the deviation between sweeps, compared at this same resolution).
        var snrForCorrection = DoubleArray(grid.size) { Double.POSITIVE_INFINITY }
        val snr = if (noise == null) DoubleArray(grid.size) { Double.POSITIVE_INFINITY } else {
            val w = Deconvolution.window(fs, config.irPreMs, config.irFadeInMs, config.irLengthMs, 0.2)
            val wEnergy = w.sumOf { it * it }
            val noiseResponse = FrequencyResponse(
                grid, DoubleArray(grid.size) { FrequencyResponse.powerToDb(wEnergy * noise.at(grid[it]) * nominal.gainSquaredAt(grid[it])) },
            )
            val sc = Smoothing.forCorrection(mean)
            val nc = Smoothing.forCorrection(noiseResponse)
            snrForCorrection = DoubleArray(grid.size) { sc.db[it] - nc.db[it] }
            val s = Smoothing.forDisplay(mean)
            val nz = Smoothing.forDisplay(noiseResponse)
            DoubleArray(grid.size) { s.db[it] - nz.db[it] }
        }
        var snrMin = Double.POSITIVE_INFINITY
        var snrAt = Double.NaN
        for (i in grid.indices) {
            if (grid[i] < config.snrCoreLoHz || grid[i] > config.snrCoreHiHz) continue
            if (snr[i] < snrMin) { snrMin = snr[i]; snrAt = grid[i] }
        }
        val (reliableLo, reliableHi) = reliableBand(snr)

        // 6. Deviation between sweeps, at the resolution of the correction calculation. Only the corrected band
        //    can refuse the point: 1 dB beyond what the noise explains (see [mismatchToleranceDb]);
        //    above it, the third-octave deviation is only recorded for the logs.
        var mismatch = 0.0
        var mismatchAt = Double.NaN
        var coreMargin = Double.NEGATIVE_INFINITY
        var coreWorst = 0.0 to Double.NaN
        var outside = 0.0
        var outsideAt = Double.NaN
        var outsideMargin = Double.NEGATIVE_INFINITY
        var above = 0.0
        var aboveAt = Double.NaN
        var aboveWarning = false
        if (responses.size >= 2) {
            val smoothed = responses.map { Smoothing.forCorrection(it) }
            // Above the corrected band: third octave (tonal balance, not narrow interferences).
            val third = responses.map { Smoothing.fractionalOctave(it, 3.0) }
            for (k in 1 until smoothed.size) {
                for (i in grid.indices) {
                    val f = grid[i]
                    if (f < config.correctionLowHz) continue
                    if (f > config.correctionHighHz) {
                        if (f > config.mismatchHiHz) break
                        val d = abs(third[0].db[i] - third[k].db[i])
                        if (d > above) { above = d; aboveAt = f }
                        if (d > mismatchToleranceDb(f, snrForCorrection[i], 3.0)) aboveWarning = true
                        continue
                    }
                    val d = abs(smoothed[0].db[i] - smoothed[k].db[i])
                    val m = d - mismatchToleranceDb(f, snrForCorrection[i], Smoothing.correctionFraction(f))
                    val core = f >= config.snrCoreLoHz && f <= config.snrCoreHiHz && snrForCorrection[i] >= config.minSnrDb
                    if (core) {
                        if (d > mismatch) { mismatch = d; mismatchAt = f }
                        if (m > coreMargin) { coreMargin = m; coreWorst = d to f }
                    } else if (m > outsideMargin) {
                        // Point closest to its tolerance (or furthest beyond).
                        outsideMargin = m; outside = d; outsideAt = f
                    }
                }
            }
        }

        val coreFails = coreMargin > 0.0
        val outsideFails = outsideMargin > 0.0

        // 7. Levels: peak, wideband levels (logs), noise before/after in the gain band.
        val peakDbfs = MeasurementChecks.peakDbfs(slice(recording, arrivals[0] - sec(0.2), lastEnd + sec(0.5)))
        val levelBand = { from: Int, to: Int -> bandPower(recording, from, to, config.levelLoHz, config.levelHiHz) }
        val noiseP = levelBand(noiseFrom, noiseTo)
        var sweepP = 0.0
        for (a in arrivals) sweepP += levelBand(a, a + len)
        sweepP /= arrivals.size
        val before = dbfs(bandPower(recording, noiseFrom, noiseTo, config.gainLoHz, config.gainHiHz))
        val after = dbfs(bandPower(recording, afterFrom, afterTo, config.gainLoHz, config.gainHiHz))

        val problems = mutableListOf<PointProblem>()
        if (peakDbfs > config.maxPeakDbfs) problems += PointProblem.CLIPPING
        if (snrMin < config.minSnrDb) problems += PointProblem.LOW_SNR
        if (coreFails || outsideFails) problems += PointProblem.SWEEPS_MISMATCH
        if (!before.isNaN() && !after.isNaN() &&
            (MeasurementChecks.gainMoved(before, after, config.gainMoveLimitDb) ||
                MeasurementChecks.gainMoved(after, before, config.gainMoveLimitDb))
        ) problems += PointProblem.GAIN_MOVED
        onProgress(1.0)

        val shownMismatch = if (coreFails) coreWorst else outside to outsideAt
        val latencyMs = (arrivals[0] - (playStartIndex + plan.sweepStart(0))) * 1000.0 / fs
        val args = PointMessageArgs(
            problems, peakDbfs, snrMin, snrAt, config.minSnrDb, shownMismatch.first, shownMismatch.second, after - before,
        )
        return PointAnalysis(
            problems = problems,
            message = message(args),
            messageArgs = args,
            freqs = grid,
            levelDb = level.db,
            sweepResponses = responses,
            rawLevelDb = rawLevel,
            snrDb = snrMin,
            snrAtHz = snrAt,
            snrByFreqDb = snr,
            reliableLowHz = reliableLo,
            reliableHighHz = reliableHi,
            peakDbfs = peakDbfs,
            sweepMismatchDb = mismatch,
            mismatchAtHz = mismatchAt,
            mismatchOutsideDb = outside,
            mismatchOutsideAtHz = outsideAt,
            mismatchAboveDb = above,
            mismatchAboveAtHz = aboveAt,
            mismatchAboveWarning = aboveWarning,
            sweepMismatchMarginDb = max(coreMargin, outsideMargin),
            latencyMs = latencyMs,
            clockDriftPpm = driftPpm,
            driftCompensated = compensated,
            warpMs = warp,
            sweepLevelDbfs = dbfs(sweepP),
            noiseDbfs = dbfs(noiseP),
            noiseBeforeDbfs = before,
            noiseAfterDbfs = after,
            prominenceDb = minProminence,
            arrivals = arrivals,
            analysisMs = (System.nanoTime() - t0) / 1_000_000,
        )
    }

    /**
     * Tolerated deviation between two sweeps at [f], curves smoothed to 1/[fraction] octave, where the SNR at the
     * same resolution is [snrDb]: base ([maxMismatchDb], or [mismatchHighBaseDb] above
     * [snrCoreHiHz]) plus the deviation that the measured noise can create between two sweeps,
     * 2 × 20·log10(1 + k·10^(−SNR/20)). The smoothing averages N independent bins (spaced by
     * 1/window duration, 2 Hz for 500 ms): the deviation due to noise on the average power has a
     * relative standard deviation of 2·10^(−SNR/20)/√(2N); k = 3/√(2N) covers 99.7 % of cases. At 1/12 octave,
     * N ≈ 1 at 40 Hz (k ≈ 2), 3 at 100 Hz (k ≈ 1.2); at 1/3 octave, N ≈ 35 at 300 Hz (k ≈ 0.36), and
     * the noise explains only a few hundredths of a dB from 1 kHz. Blocking in the corrected
     * band, warning threshold for the logs above it.
     */
    fun mismatchToleranceDb(f: Double, snrDb: Double, fraction: Double): Double {
        val bandwidthHz = f * (2.0.pow(0.5 / fraction) - 2.0.pow(-0.5 / fraction))
        val lines = max(1.0, bandwidthHz * config.irLengthMs / 1000.0)
        val k = 3.0 / kotlin.math.sqrt(2.0 * lines)
        return (if (f > config.snrCoreHiHz) config.mismatchHighBaseDb else config.maxMismatchDb) +
            2 * 20 * log10(1 + k * 10.0.pow(-max(snrDb, -20.0) / 20))
    }

    /** Deconvolution of the excerpts [starts] by [inverse], two at a time. */
    private fun deconvolveAll(inverse: SweepInverse, recording: DoubleArray, starts: IntArray, length: Int): List<DoubleArray> {
        val out = arrayOfNulls<DoubleArray>(starts.size)
        var k = 0
        while (k < starts.size) {
            if (k + 1 < starts.size) {
                val (a, b) = inverse.deconvolvePair(recording, starts[k], starts[k + 1], length)
                out[k] = a
                out[k + 1] = b
                k += 2
            } else {
                out[k] = inverse.deconvolve(recording, starts[k], length)
                k++
            }
        }
        return out.map { it!! }
    }

    /** Continuous band around 1 kHz where the SNR reaches [PointAnalysisConfig.minSnrDb]. */
    private fun reliableBand(snr: DoubleArray): Pair<Double, Double> {
        val i = grid.indices.minByOrNull { abs(log10(grid[it] / 1_000.0)) } ?: return Double.NaN to Double.NaN
        if (snr[i] < config.minSnrDb) return Double.NaN to Double.NaN
        var lo = i
        while (lo > 0 && snr[lo - 1] >= config.minSnrDb) lo--
        var hi = i
        while (hi < grid.size - 1 && snr[hi + 1] >= config.minSnrDb) hi++
        return grid[lo] to grid[hi]
    }

    /**
     * Delay of [b] relative to [a] in the treble minus in the midrange (ms), from the phase slope of their
     * cross-spectrum in each band (both responses are taken at their own peak: only a
     * difference in shape counts). Room reflections, common to both, cancel out.
     */
    private fun warpMs(a: ImpulseResponse, b: ImpulseResponse): Double {
        val m = Fft.nextPowerOfTwo(max(a.samples.size, b.samples.size))
        val ar = a.samples.copyOf(m); val ai = DoubleArray(m)
        val br = b.samples.copyOf(m); val bi = DoubleArray(m)
        Fft.transform(ar, ai)
        Fft.transform(br, bi)
        fun delay(lo: Double, hi: Double): Double {
            var sr = 0.0
            var si = 0.0
            var prevR = 0.0
            var prevI = 0.0
            for (k in (lo * m / fs).toInt()..(hi * m / fs).toInt()) {
                // C = B · conj(A); if b(t) = a(t − τ), C ∝ e^(−iωτ).
                val cr = br[k] * ar[k] + bi[k] * ai[k]
                val ci = bi[k] * ar[k] - br[k] * ai[k]
                // Sum of C(k) · conj(C(k−1)): its phase is −Δω·τ.
                sr += cr * prevR + ci * prevI
                si += ci * prevR - cr * prevI
                prevR = cr; prevI = ci
            }
            return -atan2(si, sr) / (2 * PI / m)
        }
        return (delay(4_000.0, 10_000.0) - delay(300.0, 1_000.0)) * 1000.0 / fs
    }

    private fun noSignal(recording: DoubleArray, prominence: Double, t0: Long) = PointAnalysis(
        problems = listOf(PointProblem.NO_SIGNAL),
        message = message(NO_SIGNAL_ARGS),
        messageArgs = NO_SIGNAL_ARGS,
        freqs = grid,
        levelDb = DoubleArray(grid.size),
        sweepResponses = emptyList(),
        rawLevelDb = Double.NaN,
        snrDb = 0.0,
        snrAtHz = Double.NaN,
        snrByFreqDb = DoubleArray(0),
        reliableLowHz = Double.NaN,
        reliableHighHz = Double.NaN,
        peakDbfs = MeasurementChecks.peakDbfs(recording),
        sweepMismatchDb = 0.0,
        mismatchAtHz = 0.0,
        mismatchOutsideDb = 0.0,
        mismatchOutsideAtHz = Double.NaN,
        mismatchAboveDb = 0.0,
        mismatchAboveAtHz = Double.NaN,
        mismatchAboveWarning = false,
        sweepMismatchMarginDb = Double.NEGATIVE_INFINITY,
        latencyMs = 0.0,
        clockDriftPpm = 0.0,
        driftCompensated = false,
        warpMs = DoubleArray(0),
        sweepLevelDbfs = Double.NaN,
        noiseDbfs = Double.NaN,
        noiseBeforeDbfs = Double.NaN,
        noiseAfterDbfs = Double.NaN,
        prominenceDb = prominence,
        arrivals = IntArray(0),
        analysisMs = (System.nanoTime() - t0) / 1_000_000,
    )

    private fun peak(x: DoubleArray, from: Int, to: Int): Int {
        var best = max(from, 0)
        var bestAbs = -1.0
        for (i in max(from, 0) until min(to, x.size)) {
            val a = abs(x[i])
            if (a > bestAbs) { bestAbs = a; best = i }
        }
        return best
    }

    /** Peak against the noise of the response before it (from [from] to 5 ms before the peak), in dB. */
    private fun prominenceDb(x: DoubleArray, peakIndex: Int, from: Int): Double {
        val to = peakIndex - sec(0.005)
        val (a, b) = if (to - from >= sec(0.02)) max(from, 0) to to
        else (peakIndex + sec(0.6)) to min(peakIndex + sec(1.0), x.size) // fallback: after the response
        var s = 0.0
        for (i in a until b) s += x[i] * x[i]
        val p = s / max(b - a, 1)
        val pk = x[peakIndex] * x[peakIndex]
        if (pk == 0.0) return Double.NEGATIVE_INFINITY
        return 10 * log10(pk / max(p, 1e-300))
    }

    private fun slice(x: DoubleArray, from: Int, to: Int): DoubleArray {
        val a = from.coerceIn(0, x.size)
        val b = to.coerceIn(a, x.size)
        return x.copyOfRange(a, b)
    }

    /**
     * Average power of [x][from, to[ filtered in [lo]–[hi]; NaN if less than 0.25 s. The filter
     * only sees the excerpt (and 0.1 s before, discarded, while the filter settles).
     */
    private fun bandPower(x: DoubleArray, from: Int, to: Int, lo: Double, hi: Double): Double {
        val a = max(from, 0)
        val b = min(to, x.size)
        if (b - a < sec(0.25)) return Double.NaN
        val lead = min(sec(0.1), a)
        val y = BandLimiter(lo, hi, fs).process(x.copyOfRange(a - lead, b))
        var s = 0.0
        for (i in lead until y.size) s += y[i] * y[i]
        return s / (b - a)
    }

    private fun dbfs(p: Double) = if (p.isNaN()) Double.NaN else 10 * log10(max(p, 1e-30))

    companion object {
        private fun fr(v: Double, decimals: Int = 1): String =
            String.format(Locale.FRANCE, "%.${decimals}f", v).replace('-', '−')

        private val NO_SIGNAL_ARGS = PointMessageArgs(listOf(PointProblem.NO_SIGNAL), 0.0, 0.0, Double.NaN, 20.0, 0.0, 0.0, 0.0)

        /** Message in French, one sentence per problem, with the action to take. */
        fun message(args: PointMessageArgs): String = with(args) { problems.joinToString(" ") { p ->
            when (p) {
                PointProblem.NO_SIGNAL ->
                    "Aucun sweep n'a été détecté dans l'enregistrement. Vérifiez que l'enceinte est allumée, " +
                        "connectée au téléphone et que son volume n'est pas à zéro, puis refaites le point."
                PointProblem.CLIPPING ->
                    "Le son capté sature (pic à ${fr(peakDbfs)} dBFS, −3 dBFS au plus). " +
                        "Ne changez pas le volume entre les points : " +
                        "baissez-le, puis recommencez toute la mesure (contrôle de niveau compris)."
                PointProblem.LOW_SNR ->
                    "Le sweep ne dépasse le bruit de fond que de ${fr(snrDb, 0)} dB" +
                        (if (snrAtHz.isNaN()) "" else " vers ${hz(snrAtHz)}") +
                        " (${fr(minSnrDb, 0)} dB nécessaires de 100 Hz à 5 kHz). " +
                        "Faites le silence autour (ventilation, TV, conversation) et refaites le point, sans toucher au " +
                        "volume. Si le point reste refusé, le volume est trop bas pour toute la mesure : montez-le, puis " +
                        "recommencez toute la mesure (contrôle de niveau compris)."
                PointProblem.SWEEPS_MISMATCH ->
                    "Les deux sweeps diffèrent de ${fr(mismatchDb)} dB (vers ${hz(mismatchAtHz)}) : un bruit ou un " +
                        "mouvement a perturbé la mesure. Gardez le téléphone immobile, faites le silence et refaites le point."
                PointProblem.GAIN_MOVED ->
                    "Le bruit de fond a ${if (noiseChangeDb > 0) "augmenté" else "baissé"} de ${fr(abs(noiseChangeDb))} dB " +
                        "entre avant et après les sweeps : le gain du micro a bougé ou un bruit extérieur est apparu. " +
                        "Refaites le point dans le calme."
            }
        } }

        private fun hz(f: Double) = if (f.isNaN()) "?" else if (f >= 1_000.0) "${fr(f / 1_000.0)} kHz" else "${f.roundToInt()} Hz"
    }
}
