// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.eq

import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import io.github.mpastilles.justeson.correction.CorrectionPlayer
import io.github.mpastilles.justeson.devices.CrossfadePlayer
import io.github.mpastilles.justeson.dsp.DpBand
import io.github.mpastilles.justeson.dsp.DpEqSettings
import io.github.mpastilles.justeson.dsp.DynamicsProcessingMapper
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Application of the correction to all sound: a DynamicsProcessing on session 0 (output
 * mix), driven by the foreground service.
 *
 * - [enable] creates the effect with the correction requested by [apply]; none if there is no correction (D48).
 * - [apply] and [setBypass] update the effect IN PLACE (band gains and input gain) as long as
 *   the number of bands does not change: no interruption. The mapper always produces the same number of
 *   bands, so the effect is only recreated when going from the test EQ to the correction.
 * - The bypass sets all bands and the input gain to 0 dB without stopping the effect: the
 *   latency stays the same and there is neither gap nor click (disabling the effect would empty its buffers).
 * - [crossfadeTo] (sprint 4): gradual transition from one setting to another (≈ 200 ms) in steps of
 *   gains in dB ([CrossfadePlan]), one per half FFT block (D63). The bypass keeps priority: during a calibration
 *   measurement, the new correction is only retained, the effect stays neutral.
 * - [switchOutput] (sprint 4): audio output change. The existing effect is KEPT and a
 *   fade is done in place (if the new device has no correction, the effect is released instead: D48). Reason (AOSP,
 *   AudioPolicyManager): the effects of session 0 (AUDIO_SESSION_OUTPUT_MIX) are registered
 *   as "music effects"; at each change of the music's output, the policy calls
 *   `selectOutputForMusicEffects()`, which moves them (`moveEffects`) to the new output.
 *   Reconfiguring it to the new rate is AudioFlinger's job. Recreating the effect while
 *   the sound goes through (for example 350 ms on the speaker between two Bluetooth devices) inserted a
 *   fresh latency block: that was the click heard in the first trial. Recreation now only happens
 *   if the effect is dead or has lost control, or on explicit request AND silent output.
 *   Check on the phone: the logged identifier ("effet id=…") must appear, after
 *   the switch, under the output thread of the Bluetooth device in `dumpsys media.audio_flinger`.
 *   The requested block duration
 *   (153.6 ms) gives an 8192-point FFT at 44.1/48 kHz and 16384 at 88.2/96 kHz: the translation
 *   must come from `DynamicsProcessingMapper.forOutput(rate)` (via `CorrectionHub.mapperFor`).
 * - D48 (tester feedback, two Pixels on GrapheneOS: the sound stopped then resumed when headphones without
 *   any profile connected): the effect only exists while the current output has a correction to apply
 *   (or in test mode), see [GlobalEffectPolicy]. An output without a correction gets NO effect at all,
 *   not a neutral one: the app leaves its sound untouched. Towards such an output the effect is released
 *   at once; on the same output (correction removed), after a fade to neutral. Coming back to a corrected
 *   output, it is created neutral then faded in. The click of sprint 4 can therefore come back, but only
 *   when going between a corrected output and another one.
 * - D82: on phones that refuse the long block, the settings also carry levels for the classic Equalizer
 *   ([DpEqSettings.classicDb]), a second effect on session 0. It lives and dies with the first one, follows the same
 *   fades and bypass, and its failure never stops the other: it is only reported ([partlyApplied]).
 * - [enableTest]: test EQ of sprint 1 (EqTestActivity screen), the only mode where the sessions announced
 *   by players also get their own effect (otherwise the correction would apply twice).
 *
 * All methods are to be called on the main thread (they are also synchronized).
 */
object EqEngine : CorrectionPlayer, CrossfadePlayer {
    const val TAG = "JusteSon/EQ"

    /** Profile → bands translation at 48 kHz; used here for the pace of the fades and the neutral split. */
    val mapper = DynamicsProcessingMapper()

    private const val CHANNELS = 2
    private const val MAX_CREATE_RETRIES = 3
    private const val CREATE_RETRY_MS = 700L
    private const val CHECK_MS = 500L

    /** State of a method: null = not tried. */
    data class MethodState(val ok: Boolean, val message: String)

    private val main = Handler(Looper.getMainLooper())
    private val sessions = LinkedHashMap<Int, DynamicsProcessing>()
    private val sessionApps = LinkedHashMap<Int, String>()
    private var global: DynamicsProcessing? = null
    /** Classic equalizer of the bass (D82), only with settings that carry levels for it; null if it failed. */
    private var classic: Equalizer? = null
    /** Block duration asked for: the longest the phone keeps (D82). */
    private val blockMs: Float get() = EffectLimits.current.blockMs
    /** Number of bands of the current global effect (to decide between in-place update and recreation). */
    private var globalBands = -1
    /** Last settings actually written to the global effect (starting point of a fade). */
    private var lastWritten: DpEqSettings? = null
    /** Generation of the current fade: any step of an older generation is ignored. */
    private var fadeGen = 0
    /** Every write of the current fade sends all the bands (effect kept across an output change, D63). */
    private var fadeFull = false
    /** The effect was kept across an output change and not yet written in full since: [lastWritten] is not sure. */
    private var stale = false
    /** Parameters sent by the last write (one per band and per channel…), for the log only. */
    private var writeCount = 0
    /** Timing of the current fade, and of the last write (ns), for the log only. */
    private var fadeTimer: FadeTimer? = null
    private var writeStartNs = 0L
    private var writeEndNs = 0L
    private var createRetries = 0

    private val testSettings = DpEqSettings(0f, TestEq.bands().map { DpBand(it.cutoffHz, it.gainDb) })

    /** Requested correction (null = none). */
    @Volatile var requested: DpEqSettings? = null
        private set
    @Volatile var testMode = false
        private set
    @Volatile private var bypass = false

    @Volatile var enabled = false
        private set
    @Volatile var globalState: MethodState? = null
        private set
    @Volatile var lastSessionError: String? = null
        private set

    /** The phone did not keep the settings of the current effect (D79): the correction is only partly applied. */
    @Volatile var partlyApplied = false
        private set

    /** The effects of the phone are being tried ([EffectProbe]): the correction is taken off and not put back. */
    private var suspended = false

    /** Called back (main thread) on each state change. */
    @Volatile var onChange: (() -> Unit)? = null

    override val bypassed: Boolean get() = bypass

    /** Does the session 0 effect exist right now? (D48: false while the output has no correction.) */
    val hasGlobalEffect: Boolean get() = global != null

    private fun needed() = GlobalEffectPolicy.needed(testMode, requested)

    /** Sessions currently corrected (test mode): (session, application). */
    @Synchronized fun correctedSessions(): List<Pair<Int, String>> = sessions.keys.map { it to (sessionApps[it] ?: "?") }

    private fun notifyChange() { main.post { onChange?.invoke() } }

    // ------------------------------------------------------------------ correction API

    @Synchronized override fun apply(settings: DpEqSettings?) {
        cancelFade()
        requested = settings
        leaveTestMode()
        Log.i(TAG, "correction : ${describe(settings)}")
        if (enabled) push()
    }

    @Synchronized override fun setBypass(bypass: Boolean) {
        if (this.bypass == bypass) return
        cancelFade()
        this.bypass = bypass
        Log.i(TAG, "contournement : $bypass")
        if (enabled) push()
    }

    /** Fade towards [settings] (null = neutral). During a bypass, the target is only retained. */
    @Synchronized override fun crossfadeTo(settings: DpEqSettings?, durationMs: Int) {
        switchInternal(settings, durationMs, recreate = false, outputChanged = false)
    }

    /**
     * Audio output change: fade IN PLACE towards [settings] (the effect follows the music, see
     * the header). [recreateIfSilent]: recreate the effect on the current output, to request only if
     * the output is silent and a correction is to be applied (never towards "none").
     * The current bypass is kept.
     */
    @Synchronized fun switchOutput(settings: DpEqSettings?, durationMs: Int = 200, recreateIfSilent: Boolean = false) {
        val had = global
        switchInternal(settings, durationMs, recreate = recreateIfSilent && settings != null, outputChanged = true)
        if (had != null && global === had) {
            Log.i(TAG, "effet id=${runCatching { had.id }.getOrNull()} conservé après le changement de sortie")
        }
    }

    private fun switchInternal(settings: DpEqSettings?, durationMs: Int, recreate: Boolean, outputChanged: Boolean) {
        cancelFade()
        requested = settings
        leaveTestMode()
        Log.i(TAG, "fondu $durationMs ms vers : ${describe(settings)}${if (recreate) " (recréation, sortie silencieuse)" else ""}" +
            if (bypass) " [contourné]" else "")
        if (!enabled) return
        if (outputChanged) stale = true
        val dp = global
        val alive = dp != null && healthy(dp)
        if (!needed()) {
            // D48: no correction here, so no effect on the sound. After an output change the previous device
            // is gone: released at once. Same output: fade to neutral, released by the last step.
            if (outputChanged || !alive || bypass) removeGlobal("aucune correction pour cette sortie")
            else startFade(lastWritten ?: CrossfadePlan.neutralOf(effective()), effective(), durationMs, full = false)
            return
        }
        val target = effective()
        if (recreate || !alive) {
            when {
                recreate -> {}
                dp == null -> Log.i(TAG, "effet créé pour cette sortie (correction à appliquer)")
                else -> Log.w(TAG, "effet mort ou sans contrôle : recréation")
            }
            releaseGlobal()
            if (bypass) { create(target); return }
            // New neutral effect (with the target's split), then fade towards the target.
            val start = CrossfadePlan.neutralOf(target)
            if (create(start)) startFade(start, target, durationMs, full = false)
            return
        }
        if (bypass) { push(full = outputChanged); return }
        // Effect kept while the output changes: what it really holds after the move is not known, all is sent again.
        startFade(lastWritten ?: CrossfadePlan.neutralOf(target), target, durationMs, full = outputChanged)
    }

    /** Creates the global effect (session 0) with the requested correction. No effect if it already exists. */
    @Synchronized fun enable() {
        if (enabled && !testMode) return
        val wasTest = testMode
        testMode = false
        enabled = true
        if (wasTest) releaseSessions()
        Log.i(TAG, "correction : activation")
        push()
    }

    /** Test EQ of sprint 1 (30 dB cut above 1 kHz), for the test screen. */
    @Synchronized fun enableTest() {
        if (enabled && testMode) return
        cancelFade()
        testMode = true
        enabled = true
        Log.i(TAG, "EQ de test : activation")
        push()
    }

    @Synchronized fun disable() {
        if (!enabled) return
        cancelFade()
        enabled = false
        Log.i(TAG, "EQ : désactivation")
        releaseGlobal()
        globalState = null
        releaseSessions()
        notifyChange()
    }

    private fun leaveTestMode() {
        if (!testMode) return
        testMode = false
        releaseSessions()
    }

    // ------------------------------------------------------------------ effective settings

    /** What the effect must apply now. */
    private fun effective(): DpEqSettings {
        val base = if (testMode) testSettings else requested
        if (base != null && !bypass) return base
        // Neutral, keeping the current band split: in-place update possible.
        val layout = base ?: lastWritten ?: mapper.neutral()
        return CrossfadePlan.neutralOf(layout)
    }

    private fun buildConfig(s: DpEqSettings): DynamicsProcessing.Config {
        val config = DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
            CHANNELS,
            /* preEqInUse = */ true, s.bands.size,
            /* mbcInUse = */ false, 0,
            /* postEqInUse = */ false, 0,
            /* limiterInUse = */ false,
        )
            // Essential: the default duration (10 ms) gives a 512-point FFT, 94 Hz per bin.
            .setPreferredFrameDuration(blockMs)
            .build()
        config.setPreEqAllChannelsTo(toEq(s))
        config.setInputGainAllChannelsTo(s.inputGainDb)
        return config
    }

    private fun toEq(s: DpEqSettings): DynamicsProcessing.Eq {
        val eq = DynamicsProcessing.Eq(true, true, s.bands.size)
        s.bands.forEachIndexed { i, b -> eq.setBand(i, DynamicsProcessing.EqBand(true, b.cutoffHz, b.gainDb)) }
        return eq
    }

    /**
     * Sends [effective] to the global effect: in place if possible, otherwise (re)creation. [full]: send all
     * the bands, when the effect may no longer hold [lastWritten].
     */
    private fun push(full: Boolean = false) {
        // D48: nothing to apply (no correction, not the test EQ): no effect at all, not a neutral one.
        if (!needed()) { removeGlobal("aucune correction pour cette sortie"); return }
        val s = effective()
        if (writeInPlace(s, full)) {
            Log.i(TAG, "réglage écrit en ${FadeTimer.ms(writeEndNs - writeStartNs)} ms ($writeCount envois)")
            notifyChange()
            return
        }
        releaseGlobal()
        create(s)
    }

    /**
     * In-place update; false if impossible (no effect, different number of bands, dead effect). Each band sent
     * is a blocking call to the audio server, so only what differs from [lastWritten] is sent (D63), unless [full].
     */
    private fun writeInPlace(s: DpEqSettings, full: Boolean): Boolean {
        val dp = global ?: return false
        if (globalBands != s.bands.size) return false
        if (lastWritten?.classicDb?.size != s.classicDb.size) return false  // test EQ ↔ correction
        return try {
            writeStartNs = SystemClock.elapsedRealtimeNanos()
            val prev = if (full || stale) null else lastWritten
            val changed = prev?.let { CrossfadePlan.changedBands(it, s) }
            writeCount = 0
            if (changed == null) {
                dp.setPreEqAllChannelsTo(toEq(s))
                writeCount += CHANNELS * (1 + s.bands.size)
            } else {
                for (i in changed) {
                    val b = s.bands[i]
                    dp.setPreEqBandAllChannelsTo(i, DynamicsProcessing.EqBand(true, b.cutoffHz, b.gainDb))
                }
                writeCount += CHANNELS * changed.size
            }
            if (prev == null || prev.inputGainDb != s.inputGainDb) {
                dp.setInputGainAllChannelsTo(s.inputGainDb)
                writeCount += CHANNELS
            }
            writeClassic(s, prev)
            stale = false
            writeEndNs = SystemClock.elapsedRealtimeNanos()
            lastWritten = s
            true
        } catch (t: Throwable) {
            Log.w(TAG, "mise à jour en place impossible, recréation : ${t.javaClass.simpleName}: ${t.message}")
            false
        }
    }

    /** D82: levels of the classic equalizer that differ from [prev] (all if null). Never throws: see [checkApplied]. */
    private fun writeClassic(s: DpEqSettings, prev: DpEqSettings?) {
        val eq = classic ?: return
        try {
            for (i in s.classicDb.indices) if (prev == null || prev.classicDb[i] != s.classicDb[i]) {
                eq.setBandLevel(i.toShort(), (s.classicDb[i] * 100).toShort())
                writeCount++
            }
        } catch (t: Throwable) {
            Log.w(TAG, "égaliseur classique : écriture impossible, ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    /** Creates the classic equalizer for [s] if it carries levels; without it, the correction goes on, reported as partial. */
    private fun createClassic(s: DpEqSettings) {
        if (s.classicDb.isEmpty()) return
        var made: Equalizer? = null
        try {
            made = Equalizer(0, 0)
            s.classicDb.forEachIndexed { i, db -> made.setBandLevel(i.toShort(), (db * 100).toShort()) }
            made.enabled = true
            made.setControlStatusListener { _, granted ->
                ConnectionLog.shared.add("classic equalizer control ${if (granted) "back" else "lost"}")
                if (granted) main.post { synchronized(this) { if (enabled && classic === made) push(full = true) } }
            }
            classic = made
            Log.i(TAG, "égaliseur classique créé, effet id=${made.id}, enabled=${made.enabled}, hasControl=${made.hasControl()}")
        } catch (t: Throwable) {
            runCatching { made?.release() }
            Log.w(TAG, "égaliseur classique : échec ${t.javaClass.simpleName}: ${t.message}")
            ConnectionLog.shared.add("classic equalizer FAILED (${t.javaClass.simpleName})")
        }
    }

    /** What the classic equalizer holds: null if it is not there, off, or not ours. */
    private fun readClassic(): List<Int>? = classic?.let { eq ->
        runCatching { if (eq.enabled && eq.hasControl()) (0 until eq.numberOfBands).map { eq.getBandLevel(it.toShort()).toInt() } else null }.getOrNull()
    }

    /** Is the effect still alive and in control of the setting? (a dead effect throws an exception) */
    private fun healthy(dp: DynamicsProcessing): Boolean =
        runCatching { dp.hasControl() && dp.enabled }.getOrDefault(false)

    /** D48: releases the global effect because there is nothing to apply; logged, observers told. */
    private fun removeGlobal(why: String) {
        val dp = global ?: return
        Log.i(TAG, "effet id=${runCatching { dp.id }.getOrNull()} retiré : $why")
        releaseGlobal()
        globalState = null
        notifyChange()
    }

    private fun releaseGlobal() {
        if (global != null) ConnectionLog.shared.add("audio effect removed")
        runCatching { global?.release() }
        runCatching { classic?.release() }
        global = null
        classic = null
        globalBands = -1
        lastWritten = null
        partlyApplied = false
    }

    /**
     * D79: reads back a new effect once its first fade is over, since a phone may silently keep other settings than
     * those asked. About one call to the audio server per band. Put off while a measurement bypasses the correction, or
     * while the content of the effect is not certain.
     */
    private fun scheduleCheck(created: DynamicsProcessing) {
        main.postDelayed({ checkApplied(created) }, CHECK_MS)
    }

    @Synchronized private fun checkApplied(dp: DynamicsProcessing) {
        if (global !== dp) return  // released or replaced meanwhile: the new one has its own check
        val w = lastWritten ?: return
        if (bypass || stale || fadeTimer != null) { scheduleCheck(dp); return }
        val result = runCatching {
            val read = w.bands.indices.map { i -> readBand(dp, 0, i) }
            listOfNotNull(
                EffectReadback.problem(w, blockMs, dp.config.preferredFrameDuration, read),
                EffectReadback.classicProblem(w, readClassic()),
            ).joinToString(", ").ifEmpty { null }
        }
        // Not readable: nothing is known, so no warning.
        val problem = result.getOrNull()
        partlyApplied = problem != null
        val msg = when {
            result.isFailure -> "not readable (${result.exceptionOrNull()?.javaClass?.simpleName})"
            problem != null -> "NOT as asked: $problem"
            else -> "as asked"
        }
        ConnectionLog.shared.add("audio effect check: $msg")
        if (problem != null) Log.w(TAG, "relecture de l'effet : $msg") else Log.i(TAG, "relecture de l'effet : $msg")
        notifyChange()
    }

    private fun readBand(dp: DynamicsProcessing, channel: Int, band: Int): EffectReadback.Band =
        dp.getPreEqBandByChannelIndex(channel, band).let { EffectReadback.Band(it.isEnabled, it.cutoffFrequency, it.gain) }

    /** Creates the global effect with [s]; on failure (audio server busy during a switch), retries a little later. */
    private fun create(s: DpEqSettings): Boolean {
        if (suspended) return false  // put back by [resumeAfterProbe]
        val t0 = SystemClock.elapsedRealtime()
        try {
            val created = DynamicsProcessing(0, 0, buildConfig(s))
            createClassic(s)
            created.enabled = true
            created.setControlStatusListener { _, granted ->
                Log.i(TAG, "session 0 : contrôle ${if (granted) "rendu" else "perdu (autre appli d'effets ?)"}")
                ConnectionLog.shared.add("audio effect control ${if (granted) "back" else "lost"}")
                // Control regained: our settings are written again (the other app may have changed them).
                if (granted) main.post { synchronized(this) { if (enabled && global === created) push(full = true) } }
            }
            global = created
            globalBands = s.bands.size
            lastWritten = s
            stale = false
            createRetries = 0
            val msg = "session 0 créée, effet id=${created.id} (${s.bands.size} bandes, bloc $blockMs ms, " +
                "${SystemClock.elapsedRealtime() - t0} ms), enabled=${created.enabled}, hasControl=${created.hasControl()}"
            globalState = MethodState(created.enabled, msg)
            ConnectionLog.shared.add("audio effect created (${SystemClock.elapsedRealtime() - t0} ms)")
            Log.i(TAG, msg)
            scheduleCheck(created)
            notifyChange()
            return true
        } catch (t: Throwable) {
            globalState = MethodState(false, "${t.javaClass.simpleName}: ${t.message}")
            Log.w(TAG, "session 0 : échec ${t.javaClass.simpleName}: ${t.message}")
            ConnectionLog.shared.add("audio effect FAILED (${t.javaClass.simpleName})")
            if (createRetries < MAX_CREATE_RETRIES) {
                createRetries++
                main.postDelayed({
                    synchronized(this) {
                        if (enabled && global == null) { Log.i(TAG, "session 0 : nouvel essai $createRetries"); push() }
                    }
                }, CREATE_RETRY_MS)
            }
            notifyChange()
            return false
        }
    }

    /** D81: takes the correction off while [EffectProbe] tries effects on the same session; false if already so. */
    @Synchronized fun suspendForProbe(): Boolean {
        if (suspended) return false
        cancelFade()
        suspended = true
        releaseGlobal()
        notifyChange()
        return true
    }

    /** Puts the correction back, if there is one. */
    @Synchronized fun resumeAfterProbe() {
        if (!suspended) return
        suspended = false
        if (enabled) push()
    }

    // ------------------------------------------------------------------ fade

    private fun cancelFade() {
        fadeGen++
        logFade("interrompu")
    }

    /** One line per fade, at its end or when it is interrupted after at least one step. */
    private fun logFade(how: String) {
        fadeTimer?.let { if (it.started) Log.i(TAG, "fondu $how : ${it.summary()}") }
        fadeTimer = null
    }

    private fun startFade(from: DpEqSettings, to: DpEqSettings, durationMs: Int, full: Boolean) {
        val gen = ++fadeGen
        fadeFull = full
        val stepMs = CrossfadePlan.stepMs(to, mapper.frameDurationMs)
        val plan = CrossfadePlan.steps(from, to, CrossfadePlan.stepCount(durationMs, stepMs))
        fadeTimer = FadeTimer(plan.size, stepMs)
        plan.forEachIndexed { i, s ->
            val last = i == plan.lastIndex
            val run = Runnable { fadeStep(gen, s, last) }
            if (i == 0) main.post(run) else main.postDelayed(run, i.toLong() * stepMs)
        }
    }

    @Synchronized private fun fadeStep(gen: Int, s: DpEqSettings, last: Boolean) {
        if (gen != fadeGen || !enabled) return
        if (!writeInPlace(s, fadeFull)) {
            // Effect lost or incompatible split during the fade: go straight to the target.
            cancelFade()
            push()
            return
        }
        fadeTimer?.step(writeStartNs, writeEndNs, writeCount)
        if (!last) return
        logFade("terminé")
        // D48: a fade towards "no correction" ends with the release of the effect.
        if (!needed()) removeGlobal("aucune correction pour cette sortie (après le fondu)") else notifyChange()
    }

    /**
     * State of the global effect for the measurement log (D75): what was last written, and what the effect gives back.
     * Two calls to the audio server per band: not while a sweep plays.
     */
    @Synchronized fun diagnostics(): List<String> {
        val dp = global ?: return listOf("none (service ${if (enabled) "on" else "off"}, correction ${if (requested != null) "requested" else "none"}, bypass $bypass)")
        val out = ArrayList<String>()
        out += runCatching {
            "id ${dp.id}, on ${dp.enabled}, control ${dp.hasControl()}, bypass $bypass, test EQ $testMode, fade running ${fadeTimer != null}, " +
                "made by ${dp.descriptor.implementor}, asked block $blockMs ms, held block ${dp.config.preferredFrameDuration} ms"
        }.getOrElse { "state not readable: ${it.javaClass.simpleName}" }
        val w = lastWritten ?: return out + "nothing written"
        out += "written: input ${w.inputGainDb} dB, bands ${EffectReadback.bands(w)}"
        if (w.classicDb.isNotEmpty()) out += "classic equalizer: written ${w.classicDb} dB, read ${readClassic() ?: "NOTHING"} mB"
        val t0 = SystemClock.elapsedRealtime()
        for (ch in 0 until CHANNELS) out += runCatching {
            val eq = dp.getPreEqByChannelIndex(ch)
            val read = w.bands.indices.map { i -> readBand(dp, ch, i) }
            EffectReadback.compare(ch, w, read) + ", input ${dp.getInputGainByChannelIndex(ch)} dB, EQ stage ${if (eq.isEnabled) "on" else "OFF"}"
        }.getOrElse { "channel $ch not readable: ${it.javaClass.simpleName}" }
        return out + "read in ${SystemClock.elapsedRealtime() - t0} ms"
    }

    private fun describe(s: DpEqSettings?) = s?.let { "${it.bands.size} bandes, entrée ${it.inputGainDb} dB" + if (it.classicDb.isEmpty()) "" else ", classique ${it.classicDb}" } ?: "aucune"

    // ------------------------------------------------------------------ sessions (test mode only)

    private fun releaseSessions() {
        sessions.values.forEach { runCatching { it.release() } }
        sessions.clear()
        sessionApps.clear()
    }

    @Synchronized fun onSessionOpened(session: Int, pkg: String?) {
        if (!enabled || !testMode || session <= 0) return
        if (pkg == io.github.mpastilles.justeson.BuildConfig.APPLICATION_ID) return
        if (sessions.containsKey(session)) return
        try {
            val dp = DynamicsProcessing(0, session, buildConfig(testSettings))
            dp.enabled = true
            sessions[session] = dp
            sessionApps[session] = pkg ?: "?"
            lastSessionError = null
            Log.i(TAG, "session ouverte $session ($pkg) : DynamicsProcessing créé")
        } catch (t: Throwable) {
            lastSessionError = "session $session ($pkg) : ${t.javaClass.simpleName}: ${t.message}"
            Log.w(TAG, "session ouverte $session ($pkg) : échec ${t.javaClass.simpleName}: ${t.message}")
        }
        notifyChange()
    }

    @Synchronized fun onSessionClosed(session: Int, pkg: String?) {
        val dp = sessions.remove(session)
        sessionApps.remove(session)
        runCatching { dp?.release() }
        Log.i(TAG, "session fermée $session ($pkg)${if (dp == null) " (inconnue)" else ""}")
        notifyChange()
    }
}

/**
 * D48 (pure, testable): when the session 0 effect must exist. Only in test mode or when the current
 * output has a correction to apply, bypassed or not (a bypass during a measurement or an A/B comparison
 * keeps the effect neutral, so as not to create and release it at each toggle). Without a correction, no
 * effect at all: an output the user has not set up must never be disturbed by the app.
 */
object GlobalEffectPolicy {
    fun needed(testMode: Boolean, requested: DpEqSettings?): Boolean = testMode || requested != null
}

/**
 * Steps of a fade between two settings (pure, testable). Linear interpolation IN dB of the band
 * gains and of the input gain: each step stays between the two settings (bounds included), hence
 * below 0 dB of response if both ends are (no clipping during the fade).
 *
 * If the band splits differ (another profile, another mixer rate), first go down
 * towards neutral with the old split, then up towards the target with the new one:
 * at neutral (all gains at 0 dB), changing the cutoffs cannot be heard.
 *
 * Note: DynamicsProcessing only takes the new gains at each half FFT block (≈ 90 ms) and
 * the overlap-add already smooths each change; the steps mostly avoid a jump of
 * several dB from one block to the next. Hence one step per half block (D63): more would never be heard.
 */
object CrossfadePlan {
    /** Cutoff difference (Hz) below which two bands are considered identical. */
    private const val CUTOFF_TOLERANCE_HZ = 0.01f

    fun neutralOf(s: DpEqSettings): DpEqSettings = DpEqSettings(0f, s.bands.map { it.copy(gainDb = 0f) }, s.classicDb.map { 0 })

    fun sameLayout(a: DpEqSettings, b: DpEqSettings): Boolean =
        a.bands.size == b.bands.size &&
            a.bands.indices.all { abs(a.bands[it].cutoffHz - b.bands[it].cutoffHz) <= CUTOFF_TOLERANCE_HZ }

    /**
     * Interval between two steps (ms): half an FFT block of the effect at the mixer rate of [s] (its last band
     * goes up to half that rate), for an effect created with [frameDurationMs].
     */
    fun stepMs(s: DpEqSettings, frameDurationMs: Float): Int {
        val rate = s.bands.last().cutoffHz * 2.0
        val fft = DynamicsProcessingMapper.fftSizeAt(rate.roundToInt(), frameDurationMs)
        return ceil(1000.0 * fft / 2 / rate).toInt()
    }

    /** Number of steps of a fade of [durationMs]: the first one at once, then one every [stepMs]. */
    fun stepCount(durationMs: Int, stepMs: Int): Int = 1 + max(0, durationMs) / stepMs

    /** Bands of [to] whose gain differs from [from]; null if all must be written (any cutoff differs). */
    fun changedBands(from: DpEqSettings, to: DpEqSettings): List<Int>? {
        if (from.bands.size != to.bands.size) return null
        if (to.bands.indices.any { from.bands[it].cutoffHz != to.bands[it].cutoffHz }) return null
        return to.bands.indices.filter { from.bands[it].gainDb != to.bands[it].gainDb }
    }

    /**
     * [count] steps (at least 1) leading from [from] (excluded) to [to] (included, exactly). If the
     * numbers of bands differ, a single step: [to] (the effect will have to be recreated).
     */
    fun steps(from: DpEqSettings, to: DpEqSettings, count: Int): List<DpEqSettings> {
        val n = max(1, count)
        if (from.bands.size != to.bands.size) return listOf(to)
        if (sameLayout(from, to)) return (1..n).map { if (it == n) to else lerp(from, to, it.toFloat() / n) }
        // Different splits: down towards neutral (old split), then up (new one).
        val down = max(1, n / 2)
        val up = max(1, n - down)
        val fromNeutral = neutralOf(from)
        val toNeutral = neutralOf(to)
        val first = (1..down).map { if (it == down) fromNeutral else lerp(from, fromNeutral, it.toFloat() / down) }
        val second = (1..up).map { if (it == up) to else lerp(toNeutral, to, it.toFloat() / up) }
        return first + second
    }

    /** Interpolation of the gains (dB) with the split of [b]. */
    private fun lerp(a: DpEqSettings, b: DpEqSettings, t: Float): DpEqSettings = DpEqSettings(
        a.inputGainDb + (b.inputGainDb - a.inputGainDb) * t,
        b.bands.indices.map { i -> DpBand(b.bands[i].cutoffHz, a.bands[i].gainDb + (b.bands[i].gainDb - a.bands[i].gainDb) * t) },
        b.classicDb.indices.map { i -> val from = a.classicDb.getOrElse(i) { 0 }; from + ((b.classicDb[i] - from) * t).roundToInt() },
    )
}
