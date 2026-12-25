// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.measure

import android.content.Context
import android.media.AudioManager
import android.os.Build
import io.github.mpastilles.justeson.ReportInfo
import io.github.mpastilles.justeson.correction.CorrectionHub
import io.github.mpastilles.justeson.correction.VerificationResult
import io.github.mpastilles.justeson.dsp.EqFilter
import io.github.mpastilles.justeson.dsp.FrequencyResponse
import io.github.mpastilles.justeson.eq.ConnectionLog
import io.github.mpastilles.justeson.eq.EqEngine
import java.util.Locale
import kotlin.math.pow

/**
 * Technical log of the measurements and verifications (D75), for a phone that cannot be read with adb.
 *
 * In memory only: it becomes a file only when the user saves it, where they choose. No sound, no device name, no
 * address. Keys in English, numbers in [Locale.ROOT].
 */
object MeasureJournal {
    private val log = ConnectionLog(capacity = 1_500)

    @Volatile var isEmpty = true
        private set

    fun add(text: String) {
        isEmpty = false
        log.add(text)
    }

    /** Start of a point, once the correction is bypassed or active and before any sound (main thread). */
    fun pointStarts(ctx: Context, verifying: Boolean, position: String, weight: Double, config: PointConfig) {
        add("=== ${if (verifying) "VERIFICATION" else "MEASUREMENT"} point $position, weight $weight, " +
            "${config.sweepsPerPoint} sweeps of ${config.sweepDurationS} s at ${f(config.sweepPeakDbfs)} dBFS")
        add("sound: ${soundState(ctx)}")
        effect("before the sound")
    }

    /** What the audio effect holds now (main thread, never while a sweep plays: many calls to the audio server). */
    fun effect(moment: String) = EqEngine.diagnostics().forEach { add("effect $moment: $it") }

    private fun soundState(ctx: Context): String {
        val am = ctx.getSystemService(AudioManager::class.java) ?: return "?"
        val volume = runCatching {
            "volume ${am.getStreamVolume(AudioManager.STREAM_MUSIC)}/${am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)}"
        }.getOrDefault("volume ?")
        val spatial = if (Build.VERSION.SDK_INT >= 32) runCatching {
            val s = am.spatializer
            "spatial audio ${if (s.isEnabled) "on" else "off"}, ${if (s.isAvailable) "available" else "not available"} on this output"
        }.getOrDefault("spatial audio ?") else "no spatial audio API"
        return "$volume, mixer ${CorrectionHub.outputSampleRate()} Hz, $spatial, other music playing: ${am.isMusicActive}"
    }

    /** Correction computed from the points. */
    fun result(r: RoomResult) {
        add("RESULT band ${f(r.correctionLowHz)}-${f(r.correctionHighHz)} Hz, deviation ${f(r.rmsErrorBeforeDb)} dB before, " +
            "${f(r.rmsErrorAfterDb)} dB expected, reference level ${f(r.referenceLevelDb)} dB, preamp ${f(r.preampDb)} dB")
        filters(r.filters.map { filter(it.type.toString(), it.freqHz, it.gainDb, it.q) })
    }

    /** Verification: wanted and obtained change of the sound, for the same frequencies. */
    fun verification(r: VerificationResult, filters: List<EqFilter>, intensity: Double) {
        add("VERIFICATION RESULT deviation ${f(r.rmsErrorBeforeDb)} dB before, ${f(r.rmsErrorPredictedDb)} dB expected, " +
            "${f(r.rmsErrorAfterDb)} dB measured, volume deviation ${f(r.volumeDeviationDb)} dB, intensity ${f(intensity)}")
        filters(filters.map { filter(it.type.name, it.freqHz, it.gainDb, it.q) })
        add("before (Hz:dB) ${curve(r.freqsHz, r.originalDb)}")
        add("after (Hz:dB) ${curve(r.freqsHz, r.correctedDb)}")
        add("target (Hz:dB) ${curve(r.freqsHz, r.targetDb)}")
    }

    private fun filter(type: String, hz: Double, db: Double, q: Double) = "$type/${f(hz)}Hz/${f(db)}dB/Q${f(q)}"

    private fun filters(list: List<String>) = add("filters " + list.joinToString(" ").ifEmpty { "none" })

    /** Curve read every 1/6 octave from 20 Hz to 20 kHz, within the range of [freqs]. */
    fun curve(freqs: DoubleArray, db: DoubleArray): String {
        if (freqs.isEmpty() || freqs.size != db.size) return "none"
        val c = FrequencyResponse(freqs, db)
        return (0..60).map { 20.0 * 2.0.pow(it / 6.0) }.filter { it >= freqs.first() && it <= freqs.last() }
            .joinToString(" ") { String.format(Locale.ROOT, "%.0f:%.1f", it, c.valueAt(it)) }
    }

    private fun f(v: Double) = String.format(Locale.ROOT, "%.2f", v)

    /** Whole text of the file: general information, connections, then the measurements. */
    fun text(ctx: Context): String = ReportInfo.build(ctx) + "\n\nMeasurements:\n" + log.dump().joinToString("\n") + "\n"
}
