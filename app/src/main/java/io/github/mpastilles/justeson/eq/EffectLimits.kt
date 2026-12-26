// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.eq

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.util.Log
import io.github.mpastilles.justeson.dsp.AndroidEqMapper
import io.github.mpastilles.justeson.dsp.ClassicEq
import io.github.mpastilles.justeson.dsp.DynamicsProcessingMapper
import io.github.mpastilles.justeson.dsp.EqProfile
import io.github.mpastilles.justeson.dsp.SplitEqMapper
import kotlin.math.abs

/**
 * What the equalizer of this phone accepts, hence which translation to use (D82). No list of models: the phone itself
 * is asked, once per start of the app, with an effect that is never turned on, on a session of our own (on session 0,
 * the effect of another app could answer). Phones that keep the long block are not concerned by anything here.
 */
object EffectLimits {
    enum class Mode {
        /** The long block is kept: full correction by DynamicsProcessing alone. */
        FULL,
        /** Short block: the bass goes through the classic equalizer ([SplitEqMapper]). */
        CLASSIC_BASS,
        /** Short block and no usable classic equalizer: the bass is not shaped. */
        NO_BASS,
    }

    /** [blockMs]: block duration to ask for. */
    data class Limits(val mode: Mode, val blockMs: Float)

    private val asked = DynamicsProcessingMapper.frameDurationMsFor(DynamicsProcessingMapper.DEFAULT_FFT_SIZE)

    /** First access: some tens of ms (calls to the audio server). */
    val current: Limits by lazy {
        val held = runCatching { heldBlockMs() }.recoverCatching { heldBlockMs() }
            .onFailure { Log.w(EqEngine.TAG, "limites de l'effet inconnues : ${it.javaClass.simpleName}: ${it.message}") }.getOrNull()
        val classic = isShort(held) && runCatching { classicUsable() }.getOrDefault(false)
        decide(held, classic).also {
            Log.i(EqEngine.TAG, "limites de l'effet : bloc gardé $held ms → $it")
            ConnectionLog.shared.add("equalizer mode ${it.mode}, longest block held $held ms")
        }
    }

    private fun isShort(heldMs: Float?) = heldMs != null && heldMs > 0f &&
        DynamicsProcessingMapper.fftSizeAt(48_000, heldMs) < DynamicsProcessingMapper.fftSizeAt(48_000, asked)

    /** Pure, testable. [heldMs] null = not known: the usual correction, whose own check still warns (D79). */
    fun decide(heldMs: Float?, classicUsable: Boolean): Limits = when {
        !isShort(heldMs) -> Limits(Mode.FULL, asked)
        classicUsable -> Limits(Mode.CLASSIC_BASS, heldMs!!)
        else -> Limits(Mode.NO_BASS, heldMs!!)
    }

    fun mapperFor(limits: Limits, rate: Int): AndroidEqMapper = when (limits.mode) {
        Mode.FULL -> DynamicsProcessingMapper.forOutput(rate)
        else -> SplitEqMapper(rate, DynamicsProcessingMapper.fftSizeAt(rate, limits.blockMs).coerceAtLeast(64), limits.mode == Mode.CLASSIC_BASS)
    }

    /** What [mapper] really does with [profile], without the global gain. */
    fun realizedDb(mapper: AndroidEqMapper, profile: EqProfile, freqsHz: DoubleArray): DoubleArray =
        mapper.realizedDb(mapper.map(profile).copy(inputGainDb = 0f), freqsHz)

    /** The model only holds for the five bands of AOSP, able to cut as deep as it may ask. */
    fun classicMatches(centresHz: List<Int>, minLevelMb: Int): Boolean =
        centresHz.size == ClassicEq.CENTRES_HZ.size && minLevelMb <= ClassicEq.MIN_DB * 100 &&
            centresHz.zip(ClassicEq.CENTRES_HZ).all { (a, b) -> abs(a - b) <= b / 50 }

    private fun heldBlockMs(): Float = onOwnSession { session ->
        val config = DynamicsProcessing.Config.Builder(DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2, true, 1, false, 0, false, 0, false)
            .setPreferredFrameDuration(asked).build()
        val dp = DynamicsProcessing(0, session, config)
        try { dp.config.preferredFrameDuration } finally { dp.release() }
    }

    private fun classicUsable(): Boolean = onOwnSession { session ->
        val eq = Equalizer(0, session)
        try {
            classicMatches((0 until eq.numberOfBands).map { eq.getCenterFreq(it.toShort()) / 1000 }, eq.bandLevelRange[0].toInt())
        } finally { eq.release() }
    }

    /** The session of a silent track that never plays. */
    private fun <T> onOwnSession(block: (Int) -> T): T {
        val track = silentTrack()
        try { return block(track.audioSessionId) } finally { track.release() }
    }

    fun silentTrack(): AudioTrack {
        val rate = 48_000
        val size = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        return AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(size)
            .build()
    }
}
