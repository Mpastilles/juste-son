// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.measure

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.media.audiofx.AudioEffect
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import io.github.mpastilles.justeson.BuildConfig
import io.github.mpastilles.justeson.R
import io.github.mpastilles.justeson.dsp.EqDesignConfig
import io.github.mpastilles.justeson.dsp.FrequencyResponse
import io.github.mpastilles.justeson.dsp.PointAnalysis
import io.github.mpastilles.justeson.dsp.PointAnalysisConfig
import io.github.mpastilles.justeson.dsp.PointAnalyzer
import io.github.mpastilles.justeson.dsp.ReliableBand
import io.github.mpastilles.justeson.dsp.SweepPlan
import io.github.mpastilles.justeson.dsp.Wav
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.max

/**
 * Measurement of one point by sweeps (US-04): audio inputs/outputs only. The played signal
 * ([SweepPlan]) and the whole analysis ([PointAnalyzer]) come from the dsp module, tested on the JVM.
 *
 * Sequence: the recording starts; 0.25 s later playback begins with 1 s of silence
 * (waking up the Bluetooth link) and 2 s of silence (background noise), then the sweeps separated by 1.5 s,
 * then 2 s of silence (background noise after). The recording goes on 2 s after playback to
 * cover the Bluetooth latency. The system volume is never changed. Each raw recording
 * is kept in files/points/point-<timestamp>.wav (16 bits, measurement plan as a comment).
 */
class SweepPointMeasurer(private val context: Context) : PointMeasurer {

    private val main = Handler(Looper.getMainLooper())

    /** Current measurement; read and written on the main thread. */
    private var current: Run? = null

    private class Run(val listener: PointMeasurer.Listener) {
        @Volatile var cancelled = false
        val lock = Any()
        /** Protected by [lock]: [stop] can cut it from the main thread. */
        var track: AudioTrack? = null
    }

    override fun start(config: PointConfig, listener: PointMeasurer.Listener) {
        if (current != null) return
        val run = Run(listener)
        current = run
        thread(name = "JusteSon-Measure", isDaemon = true) { execute(run, config) }
    }

    override fun stop() {
        val run = current ?: return
        run.cancelled = true
        current = null
        synchronized(run.lock) { releaseTrack(run) }
    }

    // --- Callbacks, always on the main thread, never after stop() ---

    private fun post(run: Run, terminal: Boolean = false, block: PointMeasurer.Listener.() -> Unit) {
        main.post {
            if (run.cancelled || current !== run) return@post
            if (terminal) current = null
            run.listener.block()
        }
    }

    private fun step(run: Run, s: PointMeasurer.Step, progress: Double) =
        post(run) { onStep(s, progress.coerceIn(0.0, 1.0).toFloat()) }

    private fun fail(run: Run, message: String) = post(run, terminal = true) { onError(message) }

    // --- Sequence, on the background thread ---

    private fun execute(run: Run, config: PointConfig) {
        var record: AudioRecord? = null
        val effects = mutableListOf<AudioEffect>()
        // This thread reads the microphone and feeds the output: late, it would leave a hole in the sweep.
        setPriority(Process.THREAD_PRIORITY_AUDIO)
        try {
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                fail(run, context.getString(R.string.rec_err_perm_measure))
                return
            }
            step(run, PointMeasurer.Step.PREPARING, 0.0)
            val plan = SweepPlan(
                sampleRate = SAMPLE_RATE,
                sweepDurationS = config.sweepDurationS,
                sweepPeakDbfs = config.sweepPeakDbfs,
                sweepsPerPoint = config.sweepsPerPoint,
            )
            // Inverse filter and FFT tables computed during the recording, at low priority.
            thread(name = "JusteSon-Prepare", isDaemon = true) {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                runCatching { PointAnalyzer(plan).prepare() }
            }
            val am = context.getSystemService(AudioManager::class.java)
            val unprocessedSupported = am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
            var signal: FloatArray? = plan.playbackFloat() // released before the analysis
            val playedSize = plan.playbackLength

            val capture = MeasureAudio.openCapture(SAMPLE_RATE, unprocessedSupported)
            if (capture == null) {
                fail(run, context.getString(R.string.rec_err_open))
                return
            }
            record = capture.record
            val disabled = MeasureAudio.disableEffects(record.audioSessionId, effects)

            val track = MeasureAudio.openTrack(SAMPLE_RATE)
            synchronized(run.lock) {
                if (run.cancelled) { track.release(); return }
                run.track = track
            }

            val startDelay = (0.25 * SAMPLE_RATE).toInt()
            val tailAfter = plan.recordAfterPlayback
            val chunk = SAMPLE_RATE / 50
            // Single copy of the recording, in the format of the analysis: short until playback starts, then
            // extended once to its exact final size.
            var rec = DoubleArray(startDelay + chunk)
            val floatBuf = if (capture.isFloat) FloatArray(chunk) else null
            val shortBuf = if (capture.isFloat) null else ShortArray(chunk)
            var recorded = 0
            var playStart = -1
            var written = 0
            var deviceName: String? = null
            var routedType: Int? = null
            val sweepFrom = plan.sweepStart(0)
            var chunks = 0
            val clocks = ClockProbe(SAMPLE_RATE, playedSize)
            val underruns = UnderrunWatch(plan)

            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                fail(run, context.getString(R.string.rec_err_start))
                return
            }
            step(run, PointMeasurer.Step.NOISE_FLOOR, 0.0)

            while (!run.cancelled) {
                if (recorded >= rec.size) break
                val n = minOf(chunk, rec.size - recorded)
                val got = if (floatBuf != null) {
                    val g = record.read(floatBuf, 0, n, AudioRecord.READ_BLOCKING)
                    for (i in 0 until max(g, 0)) rec[recorded + i] = floatBuf[i].toDouble()
                    g
                } else {
                    val g = record.read(shortBuf!!, 0, n, AudioRecord.READ_BLOCKING)
                    for (i in 0 until max(g, 0)) rec[recorded + i] = (shortBuf[i] / 32768f).toDouble()
                    g
                }
                if (got < 0) throw IllegalStateException("lecture du micro : erreur $got")
                recorded += got

                if (playStart < 0 && recorded >= startDelay) {
                    // Lower bound of the playback time in the recording: the latency is searched beyond it.
                    playStart = recorded
                    rec = rec.copyOf(playStart + playedSize + tailAfter)
                    synchronized(run.lock) { run.track?.play() }
                }
                if (playStart >= 0) {
                    synchronized(run.lock) {
                        val t = run.track ?: return@synchronized
                        val played = signal
                        if (played != null && written < playedSize) {
                            val w = t.write(played, written, playedSize - written, AudioTrack.WRITE_NON_BLOCKING)
                            if (w < 0) throw IllegalStateException("lecture du son : erreur $w")
                            written += w
                        }
                        underruns.sample(t.playbackHeadPosition, t.underrunCount)
                        if (deviceName == null && t.playbackHeadPosition > 0) {
                            deviceName = describe(t.routedDevice)
                            routedType = t.routedDevice?.type
                        }
                        if (chunks % 25 == 0) {
                            clocks.sample(t, capture.record)
                            // Count stopped before the end of the data (the end of the sound counts as an underrun).
                            if (t.playbackHeadPosition < playedSize) clocks.underruns = t.underrunCount
                        }
                    }
                    if (++chunks % 5 == 0) {
                        val elapsed = recorded - playStart
                        if (elapsed < sweepFrom) step(run, PointMeasurer.Step.NOISE_FLOOR, elapsed.toDouble() / sweepFrom)
                        else step(
                            run, PointMeasurer.Step.SWEEP,
                            (elapsed - sweepFrom).toDouble() / (playedSize + tailAfter - sweepFrom),
                        )
                    }
                }
            }
            synchronized(run.lock) {
                if (deviceName == null) deviceName = run.track?.routedDevice?.let(::describe)
                run.track?.let { clocks.sample(it, capture.record) }
                releaseTrack(run)
            }
            record.stop()
            if (run.cancelled) return
            // The analysis computes for about a second: not ahead of the display.
            setPriority(Process.THREAD_PRIORITY_DEFAULT)

            step(run, PointMeasurer.Step.ANALYSING, 0.0)
            signal = null
            val samples = rec // filled to the end: the loop above only stops there, or when cancelled
            // D29: the raw recording is only kept in the development build; the analysis works in memory.
            val file = if (BuildConfig.DEBUG) saveWav(samples, plan, playStart) else null
            // Microphone calibration (US-16): checks of the point on the widened band, limited to the range covered by
            // the file (MicCalibrationBand: never narrower than 40 Hz–5 kHz), then microphone deviation subtracted.
            val calibration = runCatching { MicCalibrationStore.load(context) }.getOrNull()
            val calBand = if (calibration != null) runCatching { MicCalibrationStore.correctionBand(context) }.getOrNull() else null
            val analysisConfig = if (calibration != null) {
                val wide = EqDesignConfig()
                PointAnalysisConfig.forCorrection(wide.copy(
                    correctionLowHz = calBand?.first ?: wide.correctionLowHz,
                    correctionHighHz = calBand?.second ?: wide.correctionHighHz,
                ))
            } else PointAnalysisConfig()
            val analysis = PointAnalyzer(plan, analysisConfig).analyse(samples, playStart) { p ->
                step(run, PointMeasurer.Step.ANALYSING, p)
            }
            Log.i(
                MeasureAudio.TAG,
                "point : ${analysis.summary()} source=${capture.sourceName} unprocessedSupported=$unprocessedSupported " +
                    "format=${if (capture.isFloat) "float" else "pcm16"} effetsDésactivés=$disabled " +
                    "sortie=\"${deviceName ?: "inconnue"}\" plan=${plan.sweepsPerPoint}×${plan.sweepDurationS} s à " +
                    "${plan.sweepPeakDbfs} dBFS playStart=$playStart échantillons=$recorded wav=${file?.absolutePath}",
            )
            Log.i(MeasureAudio.TAG, "point : RSB par fréquence (Hz:dB) ${analysis.snrSummary()} ; horloges du téléphone ${clocks.summary()}")
            underruns.warning()?.let { Log.w(MeasureAudio.TAG, "point : $it") }
            // Same data without the name of the output (D75).
            MeasureJournal.add("analysis: ${analysis.summary()} source=${capture.sourceName} format=${if (capture.isFloat) "float" else "pcm16"} " +
                "effectsOff=$disabled outputType=${routedType ?: "?"} calibration=${calibration != null}")
            MeasureJournal.add("margin (Hz:dB) ${analysis.snrSummary()} ; clocks ${clocks.summary()}${underruns.warning()?.let { " ; $it" } ?: ""}")
            if (analysis.ok) logCurve(analysis)
            val result = toResult(analysis, calibration, calBand)
            if (calibration != null) {
                val lo = calBand?.first?.toInt() ?: 20
                val hi = calBand?.second?.toInt() ?: 20_000
                Log.i(MeasureAudio.TAG, "point : calibration du micro appliquée (bande permise $lo Hz–$hi Hz)")
            }
            post(run, terminal = true) { onResult(result) }
        } catch (e: Exception) {
            Log.e(MeasureAudio.TAG, "échec de la mesure", e)
            MeasureJournal.add("point failed: ${e.javaClass.simpleName}")
            fail(run, context.getString(R.string.rec_err_measure_failed, io.github.mpastilles.justeson.UiMessages.error(context, e)))
        } catch (e: OutOfMemoryError) {
            // Not an Exception: uncaught, it would close the app. The big arrays were local to the block above, so
            // they can be reclaimed from here on; the output, the effects and the recorder are released below.
            Log.e(MeasureAudio.TAG, "échec de la mesure : mémoire insuffisante", e)
            fail(run, context.getString(R.string.rec_err_memory))
        } finally {
            synchronized(run.lock) { releaseTrack(run) }
            for (fx in effects) runCatching { fx.release() }
            record?.let { r -> runCatching { r.stop() }; r.release() }
        }
    }

    private fun toResult(a: PointAnalysis, calibration: FrequencyResponse?, calBand: Pair<Double, Double>?) = PointResult(
        ok = a.ok,
        issues = a.problems.map { PointIssue.valueOf(it.name) },
        message = a.message,
        messageArgs = a.messageArgs,
        freqsHz = a.freqs,
        levelDb = if (calibration != null && PointIssue.NO_SIGNAL.name !in a.problems.map { it.name }) applyMicCalibration(a.freqs, a.levelDb, calibration) else a.levelDb,
        snrDb = a.snrDb,
        peakDbfs = a.peakDbfs,
        sweepMismatchDb = a.sweepMismatchDb,
        latencyMs = a.latencyMs,
        clockDriftPpm = a.clockDriftPpm,
        micCalibrated = calibration != null,
        calibrationLowHz = if (calibration != null) calBand?.first ?: Double.NaN else Double.NaN,
        calibrationHighHz = if (calibration != null) calBand?.second ?: Double.NaN else Double.NaN,
        // SNR lacking even at 1 kHz (NaN band): only the core 100 Hz–5 kHz is guaranteed by LOW_SNR, and the
        // point is refused anyway. NaN is reserved for "unknown" (demo, tests).
        // Partial calibration: the reliable band is also bounded to the band allowed by the file ([calBand]);
        // the room analysis, the saving and the change of target therefore respect it without further code.
        reliableLowHz = maxOf(if (a.reliableLowHz.isNaN()) ReliableBand.CORE_LOW_HZ else a.reliableLowHz, calBand?.first ?: 0.0),
        reliableHighHz = minOf(if (a.reliableHighHz.isNaN()) ReliableBand.CORE_HIGH_HZ else a.reliableHighHz, calBand?.second ?: Double.MAX_VALUE),
        // Level of the capture, before normalization and before calibration: volume check between points only.
        rawLevelDb = a.rawLevelDb,
        sweepSnrDb = if (a.problems.contains(io.github.mpastilles.justeson.dsp.PointProblem.NO_SIGNAL)) Double.NaN else a.sweepSnrDb,
        // Margin over the noise per frequency (D51), for the chart only; independent of the calibration (sound and noise
        // would be corrected alike).
        snrByFreqDb = a.snrByFreqDb.takeIf { it.size == a.freqs.size && it.isNotEmpty() },
        // Dips crossed (D54), within the band allowed by a partial calibration.
        reliableGapsHz = a.reliableGapsHz.filter { g -> calBand == null || (g.second >= calBand.first && g.first <= calBand.second) },
    )

    /** Priority of the current thread; the measurement goes on if the system refuses. */
    private fun setPriority(priority: Int) {
        runCatching { Process.setThreadPriority(priority) }
            .onFailure { Log.w(MeasureAudio.TAG, "priorité $priority refusée : ${it.message}") }
    }

    /** Cuts the sound right away; call under run.lock. */
    private fun releaseTrack(run: Run) {
        val t = run.track ?: return
        run.track = null
        runCatching { t.pause() }
        runCatching { t.flush() }
        runCatching { t.release() }
    }

    private fun describe(d: AudioDeviceInfo?): String? = when {
        d == null -> null
        d.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> context.getString(R.string.out_phone_speaker)
        else -> d.productName?.toString()?.takeIf { it.isNotBlank() } ?: context.getString(R.string.out_type, d.type)
    }

    // --- Diagnostics ---

    /** Raw recording as 16-bit WAV (≈ 2 MB), readable by the tests of the dsp module. */
    private fun saveWav(samples: DoubleArray, plan: SweepPlan, playStart: Int): File? {
        val dir = context.getExternalFilesDir(null)?.let { File(it, "points") } ?: return null
        return runCatching {
            dir.mkdirs()
            val name = "point-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date()) + ".wav"
            File(dir, name).also { it.writeBytes(Wav.encodePcm16Mono(samples, SAMPLE_RATE, plan.toComment(playStart))) }
        }.onFailure { Log.w(MeasureAudio.TAG, "WAV non enregistré : ${it.message}") }.getOrNull()
    }

    /** Curve smoothed to 1/6 octave at a few frequencies, to read the result through ADB and in the log. */
    private fun logCurve(a: PointAnalysis) {
        val s = io.github.mpastilles.justeson.dsp.Smoothing.forDisplay(
            io.github.mpastilles.justeson.dsp.FrequencyResponse(a.freqs, a.levelDb),
        )
        val text = listOf(40.0, 63.0, 100.0, 160.0, 250.0, 500.0, 1_000.0, 2_000.0, 4_000.0, 8_000.0, 16_000.0)
            .joinToString(" ") { String.format(Locale.ROOT, "%.0f:%.1f", it, s.valueAt(it)) }
        Log.i(MeasureAudio.TAG, "courbe 1/6 oct (Hz:dB) $text")
        MeasureJournal.add("curve 1/6 oct (Hz:dB) ${MeasureJournal.curve(s.freqs, s.db)}")
    }

    /**
     * Rate diagnostics (sprint 2: ≈ +2,700 ppm between sweeps, varying during the measurement,
     * seen with a Bluetooth speaker). Compares the playback and capture positions reported by
     * Android with the monotonic clock: if these two rates are right (a few ppm) while
     * the analysis sees thousands of ppm, the deviation comes from after the phone (link or Bluetooth
     * speaker); playback underruns would appear in [underruns].
     *
     * Reading: the old probe showed +84,000 to +96,000 ppm. Two errors: the position
     * of [AudioTrack.getTimestamp] may be counted at the output rate (44.1 kHz over A2DP, not
     * 48 kHz: 48,000/44,100 − 1 = +88,000 ppm), and the last reading was taken after the end of the sound,
     * frozen position. So only the readings taken while the data is played are kept (after
     * 1 s of start-up), a position/time line is fitted on all of them (least squares), and the
     * rate found is related to the closest standard rate (see [ClockRate]).
     */
    private class ClockProbe(private val fs: Int, private val playedFrames: Int) {
        private val ts = AudioTimestamp()
        private val play = ClockRate.Series()
        private val rec = ClockRate.Series()
        var underruns = -1

        fun sample(track: AudioTrack, record: AudioRecord) {
            val head = runCatching { track.playbackHeadPosition }.getOrDefault(0)
            // Playback: only between 1 s after the start and 0.5 s before the end of the data.
            if (head in fs until playedFrames - fs / 2 &&
                runCatching { track.getTimestamp(ts) }.getOrDefault(false) && ts.framePosition > 0
            ) play.add(ts.framePosition, ts.nanoTime)
            val ok = runCatching { record.getTimestamp(ts, AudioTimestamp.TIMEBASE_MONOTONIC) }.getOrDefault(AudioRecord.ERROR)
            if (ok == AudioRecord.SUCCESS && ts.framePosition > 0) rec.add(ts.framePosition, ts.nanoTime)
        }

        fun summary() = "lecture=${ClockRate.describe(play, fs, playback = true)} " +
            "capture=${ClockRate.describe(rec, fs, playback = false)} sousAlimentations=$underruns"
    }

    private companion object {
        const val SAMPLE_RATE = 48_000
    }
}
