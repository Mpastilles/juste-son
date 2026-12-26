// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.eq

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import java.util.Locale

/**
 * What the audio effects of this phone accept (D81): some phones keep other settings than those asked, without any
 * error. Each case creates an effect, reads back what it holds and releases it. No sound is played, and only neutral
 * effects are ever turned on. The correction must be off meanwhile ([EqEngine.suspendForProbe]): on session 0, Android
 * shares one effect between all those who ask for the same type.
 */
object EffectProbe {
    /** A DynamicsProcessing to try. [turnOn]: also read once enabled, in case the settings are only taken then. */
    data class Case(
        val blockMs: Float, val bands: Int = 32, val favorTime: Boolean = false, val stage: Stage = Stage.PRE_EQ,
        val limiter: Boolean = false, val turnOn: Boolean = false,
    )

    enum class Stage { PRE_EQ, POST_EQ }

    /** Settings held by the effect. */
    data class Held(val blockMs: Float, val bands: Int, val favorTime: Boolean, val bandsKept: Int)

    val cases: List<Case> = buildList {
        for (ms in floatArrayOf(0f, 5f, 10f, 11f, 20f, 21.4f, 40f, 42.7f, 80f, 85.4f, 153.6f, 170.7f, 500f)) add(Case(ms))
        add(Case(153.6f, turnOn = true))
        add(Case(153.6f, bands = 1))
        add(Case(153.6f, bands = 10))
        add(Case(153.6f, bands = 64))
        add(Case(153.6f, stage = Stage.POST_EQ))
        add(Case(153.6f, limiter = true))
        add(Case(10f, favorTime = true))
        add(Case(153.6f, favorTime = true))
    }

    /** Shorter list for an effect attached to one session, as a player would have. */
    val sessionCases: List<Case> = listOf(Case(10f), Case(42.7f), Case(153.6f), Case(153.6f, turnOn = true), Case(153.6f, favorTime = true))

    fun line(where: String, c: Case, h: Held): String {
        val same = kotlin.math.abs(h.blockMs - c.blockMs) < 0.05f && h.bands == c.bands && h.bandsKept == c.bands && h.favorTime == c.favorTime
        return "$where ${describe(c)}: ${if (same) "KEPT" else "CHANGED"}, " + String.format(
            Locale.ROOT, "holds block %.1f ms, %d bands (%d as written), favors %s", h.blockMs, h.bands, h.bandsKept, favors(h.favorTime),
        )
    }

    fun describe(c: Case): String = String.format(Locale.ROOT, "block %.1f ms, %d bands, %s, favors %s", c.blockMs, c.bands, c.stage.name, favors(c.favorTime)) +
        (if (c.limiter) ", limiter" else "") + if (c.turnOn) ", turned on" else ""

    private fun favors(time: Boolean) = if (time) "time" else "frequency"

    /** Upper edges of [n] neutral-width bands, up to 20 kHz. */
    fun edges(n: Int): List<Float> = (1..n).map { (40.0 * Math.pow(500.0, it / n.toDouble())).toFloat() }

    /** Runs everything (a few seconds, off the main thread) and gives the lines of the report to [out]. */
    fun run(ctx: Context, out: (String) -> Unit) {
        out("=== EFFECT PROBE, no sound")
        effects().forEach(out)
        for (c in cases) out(tryCase("session 0", 0, c))
        equalizer("session 0", 0).forEach(out)
        // A player's own session: a silent track, never started.
        val track = runCatching { silentTrack(ctx) }.getOrElse { out("own session: no track (${error(it)})"); null } ?: return
        try {
            for (c in sessionCases) out(tryCase("own session", track.audioSessionId, c))
            equalizer("own session", track.audioSessionId).forEach(out)
        } finally {
            track.release()
        }
        out("=== EFFECT PROBE done")
    }

    /** Effects of the phone: name, maker and identifiers (nothing about the user). */
    private fun effects(): List<String> = runCatching {
        AudioEffect.queryEffects().map { "effect \"${it.name}\" by \"${it.implementor}\", ${it.connectMode}, type ${it.type}, uuid ${it.uuid}" }
    }.getOrElse { listOf("effects not listed (${error(it)})") }

    private fun tryCase(where: String, session: Int, c: Case): String = runCatching {
        val dp = DynamicsProcessing(0, session, config(c))
        try {
            if (c.turnOn) dp.enabled = true
            line(where, c, read(dp, c))
        } finally {
            dp.release()
        }
    }.getOrElse { "$where ${describe(c)}: REFUSED (${error(it)})" }

    /** Bands at 0 dB but for the cutoffs, or cut by 6 dB when the effect stays off: a gain is then checked too. */
    private fun gain(c: Case) = if (c.turnOn) 0f else -6f

    private fun config(c: Case): DynamicsProcessing.Config {
        val pre = c.stage == Stage.PRE_EQ
        val variant = if (c.favorTime) DynamicsProcessing.VARIANT_FAVOR_TIME_RESOLUTION else DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION
        val config = DynamicsProcessing.Config.Builder(variant, 2, pre, if (pre) c.bands else 0, false, 0, !pre, if (pre) 0 else c.bands, c.limiter)
            .setPreferredFrameDuration(c.blockMs)
            .build()
        val eq = DynamicsProcessing.Eq(true, true, c.bands)
        edges(c.bands).forEachIndexed { i, hz -> eq.setBand(i, DynamicsProcessing.EqBand(true, hz, gain(c))) }
        if (pre) config.setPreEqAllChannelsTo(eq) else config.setPostEqAllChannelsTo(eq)
        return config
    }

    private fun read(dp: DynamicsProcessing, c: Case): Held {
        val held = dp.config
        val pre = c.stage == Stage.PRE_EQ
        val kept = edges(c.bands).withIndex().count { (i, hz) ->
            runCatching {
                val b = if (pre) dp.getPreEqBandByChannelIndex(0, i) else dp.getPostEqBandByChannelIndex(0, i)
                EffectReadback.matches(hz, gain(c), EffectReadback.Band(b.isEnabled, b.cutoffFrequency, b.gain))
            }.getOrDefault(false)
        }
        return Held(held.preferredFrameDuration, if (pre) held.preEqBandCount else held.postEqBandCount,
            held.variant == DynamicsProcessing.VARIANT_FAVOR_TIME_RESOLUTION, kept)
    }

    /** The classic Equalizer and BassBoost, never turned on: bands, range, and whether a level is kept. */
    private fun equalizer(where: String, session: Int): List<String> {
        val out = ArrayList<String>()
        out += runCatching {
            val eq = Equalizer(0, session)
            try {
                val range = eq.bandLevelRange
                val bands = (0 until eq.numberOfBands).map { it.toShort() }.joinToString(" ; ") { b ->
                    val f = eq.getBandFreqRange(b)
                    val asked = (-650).coerceIn(range[0].toInt(), range[1].toInt()).toShort()
                    eq.setBandLevel(b, asked)
                    "${eq.getCenterFreq(b) / 1000} Hz (${f[0] / 1000}-${f[1] / 1000}), asked $asked mB, holds ${eq.getBandLevel(b)}"
                }
                "$where Equalizer \"${eq.descriptor.name}\" by \"${eq.descriptor.implementor}\", ${range[0]}..${range[1]} mB, ${eq.numberOfBands} bands: $bands"
            } finally {
                eq.release()
            }
        }.getOrElse { "$where Equalizer: REFUSED (${error(it)})" }
        out += runCatching {
            val bb = BassBoost(0, session)
            try { "$where BassBoost \"${bb.descriptor.name}\", strength adjustable: ${bb.strengthSupported}" } finally { bb.release() }
        }.getOrElse { "$where BassBoost: REFUSED (${error(it)})" }
        return out
    }

    private fun silentTrack(ctx: Context): AudioTrack {
        val rate = 48_000
        val size = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        return AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(size)
            .setSessionId(ctx.getSystemService(AudioManager::class.java).generateAudioSessionId())
            .build()
    }

    private fun error(t: Throwable) = "${t.javaClass.simpleName}: ${t.message}"
}
