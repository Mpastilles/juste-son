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
 * Mesure d'un point par sweeps (US-04) : entrées-sorties audio seulement. Le signal joué
 * ([SweepPlan]) et toute l'analyse ([PointAnalyzer]) viennent du module dsp, testé sur JVM.
 *
 * Déroulé : l'enregistrement démarre ; 0,25 s plus tard la lecture commence par 1 s de silence
 * (réveil du lien Bluetooth) et 2 s de silence (bruit de fond), puis les sweeps séparés de 1,5 s,
 * puis 2 s de silence (bruit de fond après). L'enregistrement continue 2 s après la lecture pour
 * couvrir la latence Bluetooth. Le volume du système n'est jamais modifié. Chaque enregistrement
 * brut est gardé dans files/points/point-<horodatage>.wav (16 bits, plan de mesure en commentaire).
 */
class SweepPointMeasurer(private val context: Context) : PointMeasurer {

    private val main = Handler(Looper.getMainLooper())

    /** Mesure en cours ; lue et écrite sur le thread principal. */
    private var current: Run? = null

    private class Run(val listener: PointMeasurer.Listener) {
        @Volatile var cancelled = false
        val lock = Any()
        /** Protégé par [lock] : [stop] peut le couper depuis le thread principal. */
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

    // --- Rappels, toujours sur le thread principal, jamais après stop() ---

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

    // --- Déroulé, sur le thread de fond ---

    private fun execute(run: Run, config: PointConfig) {
        var record: AudioRecord? = null
        val effects = mutableListOf<AudioEffect>()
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
            // Filtre inverse et tables de FFT calculés pendant l'enregistrement, en priorité basse.
            thread(name = "JusteSon-Prepare", isDaemon = true) {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                runCatching { PointAnalyzer(plan).prepare() }
            }
            val am = context.getSystemService(AudioManager::class.java)
            val unprocessedSupported = am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
            val played = plan.playback().let { d -> FloatArray(d.size) { d[it].toFloat() } }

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
            val maxTotal = startDelay + played.size + tailAfter + SAMPLE_RATE
            val rec = FloatArray(maxTotal)
            val chunk = SAMPLE_RATE / 50
            val shortBuf = if (capture.isFloat) null else ShortArray(chunk)
            var recorded = 0
            var playStart = -1
            var written = 0
            var deviceName: String? = null
            val sweepFrom = plan.sweepStart(0)
            var chunks = 0
            val clocks = ClockProbe(SAMPLE_RATE, played.size)

            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                fail(run, context.getString(R.string.rec_err_start))
                return
            }
            step(run, PointMeasurer.Step.NOISE_FLOOR, 0.0)

            while (!run.cancelled) {
                val target = if (playStart < 0) maxTotal else playStart + played.size + tailAfter
                if (recorded >= target) break
                val n = minOf(chunk, target - recorded)
                val got = if (shortBuf == null) {
                    record.read(rec, recorded, n, AudioRecord.READ_BLOCKING)
                } else {
                    val g = record.read(shortBuf, 0, n, AudioRecord.READ_BLOCKING)
                    for (i in 0 until max(g, 0)) rec[recorded + i] = shortBuf[i] / 32768f
                    g
                }
                if (got < 0) throw IllegalStateException("lecture du micro : erreur $got")
                recorded += got

                if (playStart < 0 && recorded >= startDelay) {
                    // Borne basse de l'instant de lecture dans l'enregistrement : la latence est cherchée au-delà.
                    playStart = recorded
                    synchronized(run.lock) { run.track?.play() }
                }
                if (playStart >= 0) {
                    synchronized(run.lock) {
                        val t = run.track ?: return@synchronized
                        if (written < played.size) {
                            val w = t.write(played, written, played.size - written, AudioTrack.WRITE_NON_BLOCKING)
                            if (w < 0) throw IllegalStateException("lecture du son : erreur $w")
                            written += w
                        }
                        if (deviceName == null && t.playbackHeadPosition > 0) deviceName = describe(t.routedDevice)
                        if (chunks % 25 == 0) {
                            clocks.sample(t, capture.record)
                            // Compte arrêté avant la fin des données (la fin du son compte comme une sous-alimentation).
                            if (t.playbackHeadPosition < played.size) clocks.underruns = t.underrunCount
                        }
                    }
                    if (++chunks % 5 == 0) {
                        val elapsed = recorded - playStart
                        if (elapsed < sweepFrom) step(run, PointMeasurer.Step.NOISE_FLOOR, elapsed.toDouble() / sweepFrom)
                        else step(
                            run, PointMeasurer.Step.SWEEP,
                            (elapsed - sweepFrom).toDouble() / (played.size + tailAfter - sweepFrom),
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

            step(run, PointMeasurer.Step.ANALYSING, 0.0)
            val samples = DoubleArray(recorded) { rec[it].toDouble() }
            // D29 : l'enregistrement brut n'est gardé qu'en version de développement ; l'analyse travaille en mémoire.
            val file = if (BuildConfig.DEBUG) saveWav(samples, plan, playStart) else null
            // Calibration du micro (US-16) : contrôles du point sur la bande élargie, limitée à la plage que couvre
            // le fichier (MicCalibrationBand : jamais plus étroite que 40 Hz–5 kHz), puis écart du micro retranché.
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
            fail(run, context.getString(R.string.rec_err_measure_failed, e.message ?: e.javaClass.simpleName))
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
        // RSB insuffisant à 1 kHz même (bande NaN) : seul le cœur 100 Hz–5 kHz est garanti par LOW_SNR, et le
        // point est de toute façon refusé. NaN est réservé à « inconnue » (démo, tests).
        // Calibration partielle : la bande fiable est aussi bornée à la bande que permet le fichier ([calBand]) ;
        // l'analyse de la pièce, l'enregistrement et le changement de cible la respectent donc sans autre code.
        reliableLowHz = maxOf(if (a.reliableLowHz.isNaN()) ReliableBand.CORE_LOW_HZ else a.reliableLowHz, calBand?.first ?: 0.0),
        reliableHighHz = minOf(if (a.reliableHighHz.isNaN()) ReliableBand.CORE_HIGH_HZ else a.reliableHighHz, calBand?.second ?: Double.MAX_VALUE),
        // Niveau de la capture, avant normalisation et avant calibration : contrôle de volume entre points seulement.
        rawLevelDb = a.rawLevelDb,
    )

    /** Coupe le son tout de suite ; appeler sous run.lock. */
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

    // --- Diagnostic ---

    /** Enregistrement brut en WAV 16 bits (≈ 2 Mo), relisible par les tests du module dsp. */
    private fun saveWav(samples: DoubleArray, plan: SweepPlan, playStart: Int): File? {
        val dir = context.getExternalFilesDir(null)?.let { File(it, "points") } ?: return null
        return runCatching {
            dir.mkdirs()
            val name = "point-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date()) + ".wav"
            File(dir, name).also { it.writeBytes(Wav.encodePcm16Mono(samples, SAMPLE_RATE, plan.toComment(playStart))) }
        }.onFailure { Log.w(MeasureAudio.TAG, "WAV non enregistré : ${it.message}") }.getOrNull()
    }

    /** Courbe lissée au 1/6 d'octave à quelques fréquences, pour lire le résultat par ADB. */
    private fun logCurve(a: PointAnalysis) {
        val s = io.github.mpastilles.justeson.dsp.Smoothing.forDisplay(
            io.github.mpastilles.justeson.dsp.FrequencyResponse(a.freqs, a.levelDb),
        )
        val text = listOf(40.0, 63.0, 100.0, 160.0, 250.0, 500.0, 1_000.0, 2_000.0, 4_000.0, 8_000.0, 16_000.0)
            .joinToString(" ") { String.format(Locale.ROOT, "%.0f:%.1f", it, s.valueAt(it)) }
        Log.i(MeasureAudio.TAG, "courbe 1/6 oct (Hz:dB) $text")
    }

    /**
     * Diagnostic de cadence (sprint 2 : ≈ +2 700 ppm entre sweeps, variable au cours de la mesure,
     * vu avec une enceinte Bluetooth). Compare la position de lecture et de capture déclarée par
     * Android à l'horloge monotone : si ces deux cadences sont justes (quelques ppm) alors que
     * l'analyse voit des milliers de ppm, l'écart vient d'après le téléphone (lien ou enceinte
     * Bluetooth) ; des sous-alimentations de la lecture apparaîtraient dans [underruns].
     *
     * Lecture : l'ancienne sonde affichait +84 000 à +96 000 ppm. Deux erreurs : la position
     * d'[AudioTrack.getTimestamp] peut être comptée au débit de la sortie (44,1 kHz en A2DP, et non
     * 48 kHz : 48 000/44 100 − 1 = +88 000 ppm), et le dernier relevé était pris après la fin du son,
     * position figée. On ne garde donc que les relevés pris pendant la lecture des données (après
     * 1 s de mise en route), on ajuste une droite position/temps sur tous (moindres carrés), et le
     * débit trouvé est rapporté au débit standard le plus proche (voir [ClockRate]).
     */
    private class ClockProbe(private val fs: Int, private val playedFrames: Int) {
        private val ts = AudioTimestamp()
        private val play = ClockRate.Series()
        private val rec = ClockRate.Series()
        var underruns = -1

        fun sample(track: AudioTrack, record: AudioRecord) {
            val head = runCatching { track.playbackHeadPosition }.getOrDefault(0)
            // Lecture : seulement entre 1 s après le début et 0,5 s avant la fin des données.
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
