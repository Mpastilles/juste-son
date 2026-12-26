// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.correction

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.AudioTrack
import android.util.Log
import io.github.mpastilles.justeson.dsp.AndroidEqMapper
import io.github.mpastilles.justeson.dsp.EqProfile
import io.github.mpastilles.justeson.eq.EffectLimits
import io.github.mpastilles.justeson.eq.EqEngine
import io.github.mpastilles.justeson.eq.EqService

/**
 * Assembly point of the correction: storage, engine, translation and verification.
 * The three "INTEGRATION POINTS" below are the only places to connect to the acoustic engine.
 */
object CorrectionHub {
    // === INTEGRATION POINTS (acoustic engine) ===

    /**
     * Profile → DynamicsProcessing bands translation (acoustic engine), at the actual rate of the
     * output mixer: 44.1 kHz over Bluetooth A2DP on the test phone, 48 kHz on the
     * speaker. A rate error would shift all band edges (9 % between the two).
     */
    val mapper: AndroidEqMapper get() = mapperFor(outputSampleRate())

    private val mappers = HashMap<Int, AndroidEqMapper>()

    @Synchronized fun mapperFor(rate: Int): AndroidEqMapper = mappers.getOrPut(rate) {
        // The FFT size follows the rate (16384 points at 88.2/96 kHz); the kind of translation, what the phone accepts (D82).
        EffectLimits.mapperFor(EffectLimits.current, rate)
    }

    /**
     * What this phone really adds to the measurement with [profile] (dB, without the global gain), for the "expected result"
     * curve. The filters themselves on a phone that keeps the long block; less than them on the others (D82).
     */
    fun expectedDb(profile: EqProfile, freqsHz: DoubleArray): DoubleArray =
        if (EffectLimits.current.mode == EffectLimits.Mode.FULL) profile.filtersResponseDb(freqsHz) else EffectLimits.realizedDb(mapper, profile, freqsHz)

    /** Rate of the mixer of the current music output (48 kHz if unknown). */
    fun outputSampleRate(): Int =
        runCatching { AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC) }.getOrNull()
            ?.takeIf { it in 8_000..192_000 } ?: 48_000

    /** Analysis of the verification measurement (acoustic engine). */
    val verifier: VerificationAnalyzer get() = DefaultVerificationAnalyzer(mapper)

    /** Application to the sound (main thread). */
    val player: CorrectionPlayer get() = EqEngine

    // === End of the integration points ===

    fun store(context: Context): CorrectionStore = FileCorrectionStore.of(context.applicationContext)

    /** Sends the correction (active) to the engine; null or inactive = no correction. */
    fun applyNow(c: Correction?) {
        val rate = outputSampleRate()
        Log.i(EqEngine.TAG, "correction : mélangeur à $rate Hz")
        player.apply(if (c != null && c.active) mapperFor(rate).map(c.profile, c.intensity) else null)
    }

    // Live settings (slider, editing): the translation takes ≈ 140 ms on the test phone,
    // so it is done off the main thread; only the latest request counts.
    private val worker by lazy { android.os.HandlerThread("JusteSon/map").apply { start() } }
    private val workerHandler by lazy { android.os.Handler(worker.looper) }
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    @Volatile private var pending: Correction? = null
    @Volatile private var pendingSeq = 0

    /** Like [applyNow], but computed in the background; close requests are merged. */
    fun applyLive(c: Correction) {
        pending = c
        ++pendingSeq
        workerHandler.post {
            // Always handles the most recent request; nothing to do if it is already handled.
            val target = pendingSeq
            if (target <= computedSeq) return@post
            computedSeq = target
            val todo = pending ?: return@post
            val settings = if (todo.active) mapperFor(outputSampleRate()).map(todo.profile, todo.intensity) else null
            // Dropped if a newer request or a [cancelLive] came in the meantime.
            mainHandler.post { if (target == pendingSeq) player.apply(settings) }
        }
    }
    @Volatile private var computedSeq = 0

    /**
     * Drops a live application still being computed or posted (main thread). Called before the service
     * reapplies the saved profile, so that a late preview cannot land after it.
     */
    fun cancelLive() {
        pending = null
        ++pendingSeq
    }

    /** Starts (or refreshes) the service that applies the saved correction. */
    fun startService(context: Context) {
        if (EqService.isPaused(context)) return  // main switch paused
        context.startForegroundService(Intent(context, EqService::class.java).setAction(EqService.ACTION_CORRECTION))
    }

    fun stopService(context: Context) {
        context.startService(Intent(context, EqService::class.java).setAction(EqService.ACTION_STOP))
    }

    /** Restarts the service if an active correction is saved but the engine is no longer running. */
    fun ensureRunning(context: Context, c: Correction?) {
        if (c != null && c.active && !EqEngine.enabled) runCatching { startService(context) }
    }

    // Bypass during measurements: the calibration measurement sees the speaker without correction,
    // the verification measurement sees it corrected.
    private var bypassBeforeMeasure: Boolean? = null

    /** To call before playing a measurement sound. */
    fun beginMeasure(verifying: Boolean) {
        if (bypassBeforeMeasure == null) bypassBeforeMeasure = player.bypassed
        player.setBypass(!verifying)
    }

    /** To call when the measurement sound is finished or interrupted (no effect if nothing started). */
    fun endMeasure() {
        bypassBeforeMeasure?.let { player.setBypass(it) }
        bypassBeforeMeasure = null
    }
}
