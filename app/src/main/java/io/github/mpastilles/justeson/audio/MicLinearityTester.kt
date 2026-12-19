// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.mpastilles.justeson.BuildConfig
import io.github.mpastilles.justeson.dsp.ToneLinearity
import java.io.File
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.max

/**
 * Test de linéarité du micro (US-02) : orchestration des entrées-sorties audio seulement.
 * Le signal joué et toute l'analyse viennent de [ToneLinearity] (module dsp, testé sur JVM).
 *
 * Déroulé : l'enregistrement démarre ; 0,25 s plus tard la lecture commence par 1,5 s de silence
 * (bruit de fond, et réveil du lien Bluetooth), puis 1 kHz à −24 dBFS (2 s), 0,5 s de silence,
 * 1 kHz à −12 dBFS (2 s). L'enregistrement continue 1,5 s après la fin de la lecture pour couvrir
 * la latence Bluetooth. Le volume du système n'est jamais modifié.
 */
class MicLinearityTester(private val context: Context) : MicLinearityRunner {

    private val main = Handler(Looper.getMainLooper())

    /** Test en cours ; lu et écrit sur le thread principal. */
    private var current: Run? = null

    private class Run(val listener: MicLinearityRunner.Listener) {
        @Volatile var cancelled = false
        val lock = Any()
        /** Protégé par [lock] : [stop] peut le couper depuis le thread principal. */
        var track: AudioTrack? = null
    }

    override fun start(listener: MicLinearityRunner.Listener) {
        if (current != null) return
        val run = Run(listener)
        current = run
        thread(name = "JusteSon-MicTest", isDaemon = true) { execute(run) }
    }

    override fun stop() {
        val run = current ?: return
        run.cancelled = true
        current = null
        synchronized(run.lock) { releaseTrack(run) }
    }

    // --- Rappels, toujours sur le thread principal, jamais après stop() ---

    private fun post(run: Run, terminal: Boolean = false, block: MicLinearityRunner.Listener.() -> Unit) {
        main.post {
            if (run.cancelled || current !== run) return@post
            if (terminal) current = null
            run.listener.block()
        }
    }

    private fun step(run: Run, s: MicLinearityRunner.Step) = post(run) { onStep(s) }
    private fun fail(run: Run, message: String) = post(run, terminal = true) { onError(message) }

    // --- Déroulé, sur le thread de fond ---

    private fun execute(run: Run) {
        var record: AudioRecord? = null
        val effects = mutableListOf<AudioEffect>()
        try {
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                fail(run, "Le test a besoin d'accéder au micro. Autorisez le micro pour Juste son, puis relancez le test.")
                return
            }
            step(run, MicLinearityRunner.Step.PREPARING)
            val am = context.getSystemService(AudioManager::class.java)
            val unprocessedSupported = am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
            val schedule = ToneLinearity.Schedule(sampleRate = SAMPLE_RATE)
            val played = schedule.playback().let { d -> FloatArray(d.size) { d[it].toFloat() } }

            val capture = openCapture(unprocessedSupported)
            if (capture == null) {
                fail(run, "Impossible d'ouvrir le micro (il est peut-être utilisé par une autre application).")
                return
            }
            record = capture.record
            val disabled = disableEffects(record.audioSessionId, effects)

            val track = openTrack()
            synchronized(run.lock) {
                if (run.cancelled) { track.release(); return }
                run.track = track
            }

            // Enregistrement : avant, pendant et après la lecture.
            val startDelay = (0.25 * SAMPLE_RATE).toInt()
            val tailAfter = (1.5 * SAMPLE_RATE).toInt()
            val maxTotal = startDelay + played.size + tailAfter + SAMPLE_RATE
            val rec = FloatArray(maxTotal)
            val chunk = SAMPLE_RATE / 50
            val shortBuf = if (capture.isFloat) null else ShortArray(chunk)
            var recorded = 0
            var playStart = -1
            var written = 0
            var lowSent = false
            var highSent = false
            var deviceName: String? = null
            val lowFrame = (schedule.lowStartS * SAMPLE_RATE).toInt()
            val highFrame = (schedule.highStartS * SAMPLE_RATE).toInt()

            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                fail(run, "Le micro n'a pas pu démarrer (il est peut-être utilisé par une autre application).")
                return
            }
            step(run, MicLinearityRunner.Step.NOISE_FLOOR)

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
                    // Borne basse de l'instant de lecture dans l'enregistrement (des échantillons peuvent
                    // encore attendre dans le tampon du micro) : l'analyse cherche la latence au-delà.
                    playStart = recorded
                    synchronized(run.lock) { run.track?.play() }
                }
                if (playStart >= 0) {
                    var head = 0
                    synchronized(run.lock) {
                        val t = run.track ?: return@synchronized
                        if (written < played.size) {
                            val w = t.write(played, written, played.size - written, AudioTrack.WRITE_NON_BLOCKING)
                            if (w < 0) throw IllegalStateException("lecture du son : erreur $w")
                            written += w
                        }
                        head = t.playbackHeadPosition
                        if (deviceName == null && head > 0) deviceName = describe(t.routedDevice)
                    }
                    if (!lowSent && head >= lowFrame) { lowSent = true; step(run, MicLinearityRunner.Step.TONE_LOW) }
                    if (!highSent && head >= highFrame) { highSent = true; step(run, MicLinearityRunner.Step.TONE_HIGH) }
                }
            }
            synchronized(run.lock) {
                if (deviceName == null) deviceName = run.track?.routedDevice?.let(::describe)
                releaseTrack(run)
            }
            record.stop()
            if (run.cancelled) return

            step(run, MicLinearityRunner.Step.ANALYSING)
            val samples = DoubleArray(recorded) { rec[it].toDouble() }
            if (BuildConfig.DEBUG) saveWav(samples) // D29 : pas d'enregistrement brut en version publiée
            val a = ToneLinearity.analyse(samples, schedule, playStart)
            val outName = deviceName ?: fallbackOutputName(am)
            val result = MicLinearityResult(
                verdict = MicVerdict.valueOf(a.verdict.name),
                audioSource = capture.sourceName,
                unprocessedSupported = unprocessedSupported,
                effectsDisabled = disabled,
                levelLowDbfs = a.low.levelDbfs,
                levelHighDbfs = a.high.levelDbfs,
                deltaDb = a.deltaDb,
                noiseFloorDbfs = a.noiseFloorDbfs,
                peakDbfs = a.peakDbfs,
                outputDeviceName = outName,
            )
            log(a, capture, unprocessedSupported, disabled, outName, playStart, recorded)
            post(run, terminal = true) { onResult(result) }
        } catch (e: Exception) {
            Log.e(TAG, "échec du test du micro", e)
            fail(run, "Le test du micro a échoué : ${e.message ?: e.javaClass.simpleName}")
        } finally {
            synchronized(run.lock) { releaseTrack(run) }
            for (fx in effects) runCatching { fx.release() }
            record?.let { r -> runCatching { r.stop() }; r.release() }
        }
    }

    // --- Capture ---

    private class Capture(val record: AudioRecord, val sourceName: String, val isFloat: Boolean)

    /** UNPROCESSED si le téléphone le déclare, sinon VOICE_RECOGNITION ; flottant si possible, sinon 16 bits. */
    @SuppressLint("MissingPermission") // permission vérifiée dans execute()
    private fun openCapture(unprocessedSupported: Boolean): Capture? {
        val sources = buildList {
            if (unprocessedSupported) add(MediaRecorder.AudioSource.UNPROCESSED to "UNPROCESSED")
            add(MediaRecorder.AudioSource.VOICE_RECOGNITION to "VOICE_RECOGNITION")
        }
        for ((source, name) in sources) {
            for (encoding in intArrayOf(AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_16BIT)) {
                val bytes = if (encoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
                val min = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, encoding)
                if (min <= 0) continue
                val r = try {
                    AudioRecord.Builder()
                        .setAudioSource(source)
                        .setAudioFormat(
                            AudioFormat.Builder().setEncoding(encoding).setSampleRate(SAMPLE_RATE)
                                .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build(),
                        )
                        .setBufferSizeInBytes(max(min * 4, SAMPLE_RATE / 2 * bytes))
                        .build()
                } catch (e: Exception) {
                    Log.w(TAG, "capture $name/$encoding refusée : ${e.message}")
                    null
                } ?: continue
                if (r.state == AudioRecord.STATE_INITIALIZED) return Capture(r, name, encoding == AudioFormat.ENCODING_PCM_FLOAT)
                r.release()
            }
        }
        return null
    }

    /** Crée et désactive AGC, réduction de bruit et annulation d'écho s'ils existent sur la session. */
    private fun disableEffects(sessionId: Int, keep: MutableList<AudioEffect>): List<String> {
        val names = mutableListOf<String>()
        fun tryDisable(name: String, available: Boolean, create: () -> AudioEffect?) {
            if (!available) return
            val fx = runCatching { create() }.getOrNull() ?: return
            keep += fx
            val status = runCatching { fx.setEnabled(false) }.getOrDefault(AudioEffect.ERROR)
            if (status == AudioEffect.SUCCESS && !fx.enabled) names += name
            else Log.w(TAG, "$name présent mais non désactivé (code $status)")
        }
        tryDisable("AGC", AutomaticGainControl.isAvailable()) { AutomaticGainControl.create(sessionId) }
        tryDisable("NS", NoiseSuppressor.isAvailable()) { NoiseSuppressor.create(sessionId) }
        tryDisable("AEC", AcousticEchoCanceler.isAvailable()) { AcousticEchoCanceler.create(sessionId) }
        return names
    }

    // --- Lecture ---

    private fun openTrack(): AudioTrack {
        val min = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(max(min, SAMPLE_RATE / 4 * 4))
            .build()
            .also { check(it.state == AudioTrack.STATE_INITIALIZED) { "sortie audio indisponible" } }
    }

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
        d.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Haut-parleur du téléphone"
        else -> d.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Sortie de type ${d.type}"
    }

    private fun fallbackOutputName(am: AudioManager): String {
        val outs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val bt = outs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
        return describe(bt) ?: "Sortie inconnue"
    }

    // --- Diagnostic ---

    private fun saveWav(samples: DoubleArray) {
        val dir = context.getExternalFilesDir(null) ?: return
        runCatching { WavFile.writeFloatMono(File(dir, "mic-test-last.wav"), samples, SAMPLE_RATE) }
            .onFailure { Log.w(TAG, "WAV non enregistré : ${it.message}") }
    }

    private fun log(
        a: ToneLinearity.Analysis, c: Capture, unprocessed: Boolean, fx: List<String>,
        out: String, playStart: Int, recorded: Int,
    ) {
        fun f(v: Double) = String.format(Locale.ROOT, "%.2f", v)
        Log.i(
            TAG,
            "verdict=${a.verdict} (${a.reason}) source=${c.sourceName} unprocessedSupported=$unprocessed " +
                "format=${if (c.isFloat) "float" else "pcm16"} effetsDésactivés=$fx sortie=\"$out\" " +
                "basse=${f(a.low.levelDbfs)} dBFS haute=${f(a.high.levelDbfs)} dBFS écart=${f(a.deltaDb)} dB " +
                "bruitLarge=${f(a.noiseFloorDbfs)} dBFS bruitBande=${f(a.noiseInBandDbfs)} dBFS " +
                "rsbBasse=${f(a.low.snrDb)} rsbHaute=${f(a.high.snrDb)} dB pic=${f(a.peakDbfs)} dBFS " +
                "latence=${f(a.latencyS * 1000)} ms dériveBasse=${f(a.low.driftDb)} dériveHaute=${f(a.high.driftDb)} dB " +
                "(limites ${f(a.low.driftLimitDb)}/${f(a.high.driftLimitDb)}) irrégularité=${f(a.low.roughnessDb)}/${f(a.high.roughnessDb)} dB " +
                "silenceEntre=${f(a.gapLevelDbfs)} dBFS playStart=$playStart échantillons=$recorded",
        )
    }

    private companion object {
        const val TAG = "JusteSon/Mic"
        const val SAMPLE_RATE = 48_000
    }
}
