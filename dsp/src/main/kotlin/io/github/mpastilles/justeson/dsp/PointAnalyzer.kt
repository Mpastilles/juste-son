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

/**
 * Deviation between two sweeps of a point, over the corrected band and above it (see [PointAnalyzer.mismatchToleranceDb]):
 * in the core (100 Hz–5 kHz, SNR ≥ 20 dB) the largest deviation [coreDb] and the one closest to (or furthest beyond) its
 * tolerance, [coreMargin] = deviation − tolerance; elsewhere in the corrected band the same with [outsideMargin]; above
 * it, third-octave information only.
 */
data class PairDeviation(
    val coreDb: Double = 0.0,
    val coreAtHz: Double = Double.NaN,
    val coreMargin: Double = Double.NEGATIVE_INFINITY,
    val coreWorstDb: Double = 0.0,
    val coreWorstAtHz: Double = Double.NaN,
    val outsideDb: Double = 0.0,
    val outsideAtHz: Double = Double.NaN,
    val outsideMargin: Double = Double.NEGATIVE_INFINITY,
    val aboveDb: Double = 0.0,
    val aboveAtHz: Double = Double.NaN,
    val aboveWarning: Boolean = false,
) {
    /** > 0: this pair alone refuses the point. */
    val margin: Double get() = max(coreMargin, outsideMargin)

    companion object {
        /** The worst of each figure over several pairs ([PairDeviation()] if none: a single sweep). */
        fun worst(pairs: Collection<PairDeviation>): PairDeviation = pairs.fold(PairDeviation()) { w, p ->
            var r = w
            if (p.coreDb > r.coreDb) r = r.copy(coreDb = p.coreDb, coreAtHz = p.coreAtHz)
            if (p.coreMargin > r.coreMargin) r = r.copy(coreMargin = p.coreMargin, coreWorstDb = p.coreWorstDb, coreWorstAtHz = p.coreWorstAtHz)
            if (p.outsideMargin > r.outsideMargin) r = r.copy(outsideMargin = p.outsideMargin, outsideDb = p.outsideDb, outsideAtHz = p.outsideAtHz)
            if (p.aboveDb > r.aboveDb) r = r.copy(aboveDb = p.aboveDb, aboveAtHz = p.aboveAtHz)
            r.copy(aboveWarning = r.aboveWarning || p.aboveWarning)
        }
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
    /**
     * Minimum SNR (dB) over 100 Hz–5 kHz, per frequency after deconvolution, smoothed 1/6 octave, of the average of
     * the [keptSweeps], referred to the average of 2 sweeps for which the 20 dB threshold was set: SNR of one sweep
     * + [averagingGainDb] (D47). Same for [snrByFreqDb] and the reliable band.
     */
    val snrDb: Double,
    /** Frequency of this minimum. */
    val snrAtHz: Double,
    /** SNR per frequency on [freqs] (dB, smoothed 1/6 octave; empty if NO_SIGNAL). */
    val snrByFreqDb: DoubleArray,
    /**
     * Band around 1 kHz where the SNR reaches the threshold, crossing the narrow dips of the sound (D54,
     * [ReliableBand.pointBand]); NaN if 1 kHz itself is not in it.
     */
    val reliableLowHz: Double,
    val reliableHighHz: Double,
    /** Dips of the sound crossed by the reliable band (D54), Hz; not corrected, and not counted by LOW_SNR. */
    val reliableGapsHz: List<Pair<Double, Double>> = emptyList(),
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
    /** Sweeps averaged into the point (indices from 0): all of them, or all but one disturbed sweep (D47). */
    val keptSweeps: IntArray,
    /** 10·log10(N/2) for N kept sweeps (D47): what [snrDb] adds to the SNR of one sweep. 0 for 2 sweeps. */
    val averagingGainDb: Double = 0.0,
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

    /** Minimum SNR of ONE sweep over 100 Hz–5 kHz (dB): chooses the number of sweeps of the next point ([SweepCount]). */
    val sweepSnrDb: Double get() = snrDb - averagingGainDb

    /** Wideband SNR of the raw signal (diagnostics only, old criterion). */
    val broadbandSnrDb: Double get() =
        if (sweepLevelDbfs.isNaN() || noiseDbfs.isNaN()) Double.NaN
        else 10 * log10(max(10.0.pow(sweepLevelDbfs / 10) - 10.0.pow(noiseDbfs / 10), 1e-30)) - noiseDbfs

    /** Summary for the logs. */
    fun summary(): String {
        fun f(v: Double) = String.format(Locale.ROOT, "%.2f", v)
        fun hz(v: Double) = if (v.isNaN()) "?" else v.roundToInt().toString()
        return "problèmes=$problems latence=${f(latencyMs)} ms cadence=${f(clockDriftPpm)} ppm " +
            "(compensée=$driftCompensated) sweepsGardés=${keptSweeps.joinToString(",") { (it + 1).toString() }}/${sweepResponses.size} " +
            "gainMoyenne=${f(averagingGainDb)} dB déformation=${warpMs.joinToString(",") { f(it) }} ms " +
            "rsbMin=${f(snrDb)} dB à ${hz(snrAtHz)} Hz bandeFiable=${hz(reliableLowHz)}–${hz(reliableHighHz)} Hz " +
            "creux=${reliableGapsHz.joinToString(",", "[", "]") { "${hz(it.first)}–${hz(it.second)}" }} " +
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

        // 2. Peak of each sweep over the whole latency range, on its own. The reference is the clear sweep (prominence
        //    ≥ threshold) whose relative position is shared by the most sweeps (±0.1 s), the clearest one if tied; the
        //    peaks of the others are then searched around that position. A sweep whose sound did not arrive where the
        //    others did is illegible there: seen on the phone (20/12), a Bluetooth link renegotiation (role change)
        //    during sweep 3 of 4 made the point NO_SIGNAL (prominence 12.9 dB) although the other sweeps were clean.
        //    From 3 sweeps, ONE illegible sweep is the disturbed sweep of D47: set aside, and the others must then all
        //    agree (no second removal). NO_SIGNAL is kept when no sweep, or not enough of them, can be read.
        val searchFrom = max(margin - sec(0.05), 0)
        val searchTo = margin + sec(plan.maxLatencyS)
        val peaks = IntArray(count) { peak(raws[it], searchFrom, searchTo) }
        val prominence = DoubleArray(count) { prominenceDb(raws[it], peaks[it], searchFrom) }
        val clear = (0 until count).filter { prominence[it] >= config.minProminenceDb }
        if (clear.isEmpty()) return noSignal(recording, prominence.maxOrNull() ?: 0.0, t0)
        val ref = clear.maxWithOrNull(
            compareBy<Int>({ c -> clear.count { abs(peaks[it] - peaks[c]) <= sec(0.1) } }, { prominence[it] }),
        )!!
        for (k in 0 until count) {
            if (k == ref) continue
            peaks[k] = peak(raws[k], peaks[ref] - sec(0.1), peaks[ref] + sec(0.1))
            prominence[k] = prominenceDb(raws[k], peaks[k], searchFrom)
        }
        val legible = (0 until count).filter { prominence[it] >= config.minProminenceDb }
        val illegible = count - legible.size
        if (illegible > 0 && (count < 3 || illegible > 1)) {
            return noSignal(recording, (0 until count).minOf { prominence[it] }, t0)
        }
        // An illegible sweep has no reliable peak: placed at the reference's relative position (noise windows only).
        for (k in 0 until count) if (k !in legible) peaks[k] = peaks[ref]
        val minProminence = legible.minOf { prominence[it] }
        val first = legible.first()

        // 3. Average rate: fine delay between the peak of the first legible sweep and those of the following ones.
        var driftPpm = 0.0
        if (legible.size >= 2) {
            val others = legible.drop(1)
            val spacings = DoubleArray(others.size) { (plan.sweepStart(others[it]) - plan.sweepStart(first)).toDouble() }
            val delays = DoubleArray(others.size) { j ->
                val k = others[j]
                ClockDrift.delaySamples(raws[first], peaks[first], raws[k], peaks[k], fs) + (starts[k] - starts[first])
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

        // 4. Frequency responses of each sweep (their energy average comes after step 6, which may set one aside).
        val irs = (0 until count).map { k ->
            Deconvolution.extractAt(
                raws[k], fs, peaks[k], preMs = config.irPreMs, fadeInMs = config.irFadeInMs, lengthMs = config.irLengthMs,
            )
        }
        val responses = irs.map { FrequencyResponse.fromImpulse(it, grid) }
        fun average(kept: List<Int>) =
            if (kept.size == 1) responses[kept[0]] else SpatialAverage.average(kept.map { responses[it] }).mean
        val warp = legible.drop(1).map { warpMs(irs[first], irs[it]) }.toDoubleArray()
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
        // SNR of ONE sweep, per frequency, at a given smoothing: 1/6 octave (LOW_SNR check, reliable band) or that
        // of the correction calculation (tolerance of the deviation between two sweeps, compared at this resolution).
        val noiseResponse = noise?.let { nz ->
            val w = Deconvolution.window(fs, config.irPreMs, config.irFadeInMs, config.irLengthMs, 0.2)
            val wEnergy = w.sumOf { it * it }
            FrequencyResponse(
                grid, DoubleArray(grid.size) { FrequencyResponse.powerToDb(wEnergy * nz.at(grid[it]) * nominal.gainSquaredAt(grid[it])) },
            )
        }
        fun snrOf(m: FrequencyResponse, smooth: (FrequencyResponse) -> FrequencyResponse): DoubleArray {
            val n = noiseResponse ?: return DoubleArray(grid.size) { Double.POSITIVE_INFINITY }
            val s = smooth(m)
            val nz = smooth(n)
            return DoubleArray(grid.size) { s.db[it] - nz.db[it] }
        }
        // Tolerances taken on the average of ALL the legible sweeps (before any is set aside: a disturbed sweep only
        // raises this average slightly, which makes the tolerance slightly stricter, never looser).
        val snrForCorrection = snrOf(average(legible), Smoothing::forCorrection)

        // 6. Deviation between sweeps, PAIR BY PAIR, at the resolution of the correction calculation ([pairDeviation]).
        //    Only the corrected band can refuse the point: 1 dB beyond what the noise explains (see
        //    [mismatchToleranceDb]); above it, the third-octave deviation is only recorded for the logs.
        //    From 3 sweeps, ONE sweep disturbed by a transient noise (door, voice, movement) is set aside when all the
        //    others agree with each other ([keptSweeps], D47); otherwise the point is refused as before.
        val smoothed = responses.map { Smoothing.forCorrection(it) }
        // Above the corrected band: third octave (tonal balance, not narrow interferences).
        val third = responses.map { Smoothing.fractionalOctave(it, 3.0) }
        val pairs = HashMap<Pair<Int, Int>, PairDeviation>()
        for (a in legible) for (b in legible) if (b > a) {
            pairs[a to b] = pairDeviation(smoothed[a], smoothed[b], third[a], third[b], snrForCorrection)
        }
        // An illegible sweep already counts as the one set aside: the legible ones must all agree.
        val kept = if (illegible > 0) legible else keptSweeps(count, pairs)
        val dev = PairDeviation.worst(pairs.filterKeys { it.first in kept && it.second in kept }.values)
        val coreMargin = dev.coreMargin
        val outsideMargin = dev.outsideMargin

        // Energy average of the kept sweeps. Averaging N sweeps divides the noise power of the estimate by N: its
        // SNR is that of one sweep + 10·log10(N). The 20 dB threshold was set for the average of 2 sweeps: the
        // SNR checked is the one-sweep SNR + 10·log10(N/2), i.e. the same accuracy as 2 sweeps at 20 dB (D47).
        val mean = average(kept)
        val level = mean.normalized()
        // Level that the normalization subtracts: volume check between points only.
        val rawLevel = mean.meanDb(LevelConsistency.LEVEL_LO_HZ, LevelConsistency.LEVEL_HI_HZ)
        val averagingGain = averagingGainDb(kept.size)
        val snr = snrOf(mean, Smoothing::forDisplay).let { one -> DoubleArray(grid.size) { one[it] + averagingGain } }
        // Reliable band, crossing the narrow dips of the sound (D54): the noise, smoothed 1/3 octave (coarser than a
        // dip), must not rise there. A crossed dip is a cancellation at this seat, which redoing the point cannot
        // remove: it does not count against LOW_SNR, and it is not corrected.
        val noiseThird = noiseResponse?.let { Smoothing.fractionalOctave(it, 3.0).db }
        val band = ReliableBand.pointBand(grid, snr, noiseThird, config.minSnrDb)
        fun inGap(f: Double) = band.gaps.any { f >= it.first && f <= it.second }
        var snrMin = Double.POSITIVE_INFINITY
        var snrAt = Double.NaN
        for (i in grid.indices) {
            if (grid[i] < config.snrCoreLoHz || grid[i] > config.snrCoreHiHz || inGap(grid[i])) continue
            if (snr[i] < snrMin) { snrMin = snr[i]; snrAt = grid[i] }
        }
        val reliableLo = band.lowHz
        val reliableHi = band.highHz

        val coreFails = coreMargin > 0.0
        val outsideFails = outsideMargin > 0.0

        // 7. Levels: peak, wideband levels (logs), noise before/after in the gain band.
        val peakDbfs = MeasurementChecks.peakDbfs(recording, arrivals[0] - sec(0.2), lastEnd + sec(0.5))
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

        val shownMismatch = if (coreFails) dev.coreWorstDb to dev.coreWorstAtHz else dev.outsideDb to dev.outsideAtHz
        val latencyMs = (arrivals[first] - (playStartIndex + plan.sweepStart(first))) * 1000.0 / fs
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
            reliableGapsHz = band.gaps,
            peakDbfs = peakDbfs,
            sweepMismatchDb = dev.coreDb,
            mismatchAtHz = dev.coreAtHz,
            mismatchOutsideDb = dev.outsideDb,
            mismatchOutsideAtHz = dev.outsideAtHz,
            mismatchAboveDb = dev.aboveDb,
            mismatchAboveAtHz = dev.aboveAtHz,
            mismatchAboveWarning = dev.aboveWarning,
            sweepMismatchMarginDb = max(coreMargin, outsideMargin),
            latencyMs = latencyMs,
            clockDriftPpm = driftPpm,
            driftCompensated = compensated,
            warpMs = warp,
            keptSweeps = kept.toIntArray(),
            averagingGainDb = averagingGain,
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
     * 1/window duration, 2 Hz for 500 ms; all of them since D64, see [FrequencyResponse.fromImpulse]): the deviation due to noise on the average power has a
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

    /**
     * Deviation between sweeps [a] and [b] ([smoothed]: resolution of the correction calculation; [third]: third
     * octave, above the corrected band), with the tolerances of [mismatchToleranceDb] on the one-sweep SNR
     * [snrForCorrection].
     */
    private fun pairDeviation(
        smoothedA: FrequencyResponse, smoothedB: FrequencyResponse, thirdA: FrequencyResponse, thirdB: FrequencyResponse,
        snrForCorrection: DoubleArray,
    ): PairDeviation {
        var r = PairDeviation()
        for (i in grid.indices) {
            val f = grid[i]
            if (f < config.correctionLowHz) continue
            if (f > config.correctionHighHz) {
                if (f > config.mismatchHiHz) break
                val d = abs(thirdA.db[i] - thirdB.db[i])
                if (d > r.aboveDb) r = r.copy(aboveDb = d, aboveAtHz = f)
                if (d > mismatchToleranceDb(f, snrForCorrection[i], 3.0)) r = r.copy(aboveWarning = true)
                continue
            }
            val d = abs(smoothedA.db[i] - smoothedB.db[i])
            val m = d - mismatchToleranceDb(f, snrForCorrection[i], Smoothing.correctionFraction(f))
            val core = f >= config.snrCoreLoHz && f <= config.snrCoreHiHz && snrForCorrection[i] >= config.minSnrDb
            if (core) {
                if (d > r.coreDb) r = r.copy(coreDb = d, coreAtHz = f)
                if (m > r.coreMargin) r = r.copy(coreMargin = m, coreWorstDb = d, coreWorstAtHz = f)
            } else if (m > r.outsideMargin) {
                // Point closest to its tolerance (or furthest beyond).
                r = r.copy(outsideMargin = m, outsideDb = d, outsideAtHz = f)
            }
        }
        return r
    }

    /**
     * Part of a raw response that the analysis reads, instead of the whole FFT buffer (4 MB per sweep): from 0 to the
     * end of the window of the latest possible peak, then the last samples of the buffer, so that the
     * window of a very early peak, which wraps around ([Deconvolution.extractAt]), still reads the same values.
     */
    private fun usefulPart(raw: DoubleArray): DoubleArray {
        // Latest peak: end of the search, + 0.1 s (other sweeps), + 0.02 s (rate compensation). After it: 1 s
        // ([prominenceDb]) or the response window.
        val head = sec(0.1) + sec(plan.maxLatencyS) + sec(0.15) + max(sec(1.0), sec(config.irLengthMs / 1000.0))
        val tail = sec(config.irPreMs / 1000.0) + 1
        if (head + tail >= raw.size) return raw.copyOf()
        val out = raw.copyOf(head + tail)
        raw.copyInto(out, head, raw.size - tail, raw.size)
        return out
    }

    /** Deconvolution of the excerpts [starts] by [inverse], two at a time, in the same work arrays ([usefulPart] kept). */
    private fun deconvolveAll(inverse: SweepInverse, recording: DoubleArray, starts: IntArray, length: Int): List<DoubleArray> {
        val out = arrayOfNulls<DoubleArray>(starts.size)
        val re = DoubleArray(inverse.fftSize)
        val im = DoubleArray(inverse.fftSize)
        var k = 0
        while (k < starts.size) {
            if (k + 1 < starts.size) {
                inverse.deconvolvePair(recording, starts[k], starts[k + 1], length, re, im)
                out[k] = usefulPart(re)
                out[k + 1] = usefulPart(im)
                k += 2
            } else {
                inverse.deconvolve(recording, starts[k], length, re, im)
                out[k] = usefulPart(re)
                k++
            }
        }
        return out.map { it!! }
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
        keptSweeps = IntArray(0),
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

    /**
     * Average power of [x][from, to[ filtered in [lo]–[hi]; NaN if less than 0.25 s. The filter
     * only sees the excerpt (and 0.1 s before, discarded, while the filter settles).
     */
    private fun bandPower(x: DoubleArray, from: Int, to: Int, lo: Double, hi: Double): Double {
        val a = max(from, 0)
        val b = min(to, x.size)
        if (b - a < sec(0.25)) return Double.NaN
        val lead = min(sec(0.1), a)
        return BandLimiter(lo, hi, fs).energy(x, a - lead, a, b) / (b - a)
    }

    private fun dbfs(p: Double) = if (p.isNaN()) Double.NaN else 10 * log10(max(p, 1e-30))

    companion object {
        /**
         * Sweeps to average (D47). All of them if every pair agrees. Otherwise, from 3 sweeps, the sweep whose removal
         * leaves all the other pairs within their tolerance is set aside (the best margin if several do): a
         * transient noise disturbs one sweep, and the others, which agree, tell which one. At most ONE sweep is set
         * aside, so the kept ones are always a majority; if no single removal is enough, all are kept and the point is
         * refused (SWEEPS_MISMATCH), as with 2 sweeps, where nothing tells which one is right.
         */
        internal fun keptSweeps(count: Int, pairs: Map<Pair<Int, Int>, PairDeviation>): List<Int> {
            val all = (0 until count).toList()
            if (count < 3 || pairs.values.none { it.margin > 0.0 }) return all
            val best = all.map { r -> r to pairs.filterKeys { r != it.first && r != it.second }.values.maxOf { it.margin } }
                .minByOrNull { it.second } ?: return all
            return if (best.second <= 0.0) all - best.first else all
        }

        /** 10·log10(N/2): SNR gained by averaging N sweeps, relative to the 2 sweeps of the 20 dB threshold (D47). */
        fun averagingGainDb(sweeps: Int): Double = 10 * log10(sweeps / 2.0)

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
                    "La mesure ne dépasse le bruit de fond que de ${fr(snrDb, 0)} dB" +
                        (if (snrAtHz.isNaN()) "" else " vers ${hz(snrAtHz)}") +
                        " (${fr(minSnrDb, 0)} dB nécessaires de 100 Hz à 5 kHz). " +
                        "Faites le silence autour (ventilation, TV, conversation) et refaites le point, sans toucher au " +
                        "volume. Si le point reste refusé, le volume est trop bas pour toute la mesure : montez-le, puis " +
                        "recommencez toute la mesure (contrôle de niveau compris)."
                PointProblem.SWEEPS_MISMATCH ->
                    "Les sweeps diffèrent de ${fr(mismatchDb)} dB (vers ${hz(mismatchAtHz)}) : un bruit ou un " +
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
