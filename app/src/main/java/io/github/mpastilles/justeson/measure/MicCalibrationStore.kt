// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.measure

import android.content.Context
import io.github.mpastilles.justeson.dsp.FrequencyResponse
import io.github.mpastilles.justeson.dsp.ImportResult
import io.github.mpastilles.justeson.dsp.MicCalibrationBand
import java.io.File
import java.util.Locale

/**
 * Imported microphone calibration (US-16), kept in a private file of the app.
 *
 * Once saved, each measured point is corrected by it ([SweepPointMeasurer]) and the corrected band
 * widens to 20 Hz–20 kHz ([DefaultRoomAnalyzer]). A measurement made before the import (or after
 * the deletion) keeps its state: each point says whether it was calibrated ([PointResult.micCalibrated]).
 *
 * File format (UTF-8 text): `name=…`, `sens=…` (optional), then one "frequency dB" line
 * per point of the 1/48-octave grid. Tolerant reading: damaged file = no calibration.
 */
object MicCalibrationStore {

    private const val FILE_NAME = "mic_calibration.dat"

    private class Entry(
        val name: String,
        val sensitivityDb: Double?,
        val response: FrequencyResponse,
        /** Range covered by the imported file; 20 Hz–20 kHz for an old record without `range=`. */
        val coverageLowHz: Double = 20.0,
        val coverageHighHz: Double = 20_000.0,
    )

    /** Memory cache; [loaded] false as long as the file has not been read. */
    @Volatile private var cache: Entry? = null
    @Volatile private var loaded = false

    private fun file(ctx: Context) = File(ctx.applicationContext.filesDir, FILE_NAME)

    /** Saved calibration (dB to subtract from the measurement, on the grid), or null. */
    fun load(ctx: Context): FrequencyResponse? = entry(ctx)?.response

    /** Displayed name of the calibration (name of the imported file), or null if there is none. */
    fun name(ctx: Context): String? = entry(ctx)?.name

    /** Sensitivity given by the file ("Sens Factor"), for information. */
    fun sensitivityDb(ctx: Context): Double? = entry(ctx)?.sensitivityDb

    /** Correction band allowed by the saved calibration ([MicCalibrationBand]), or null without calibration. */
    fun correctionBand(ctx: Context): Pair<Double, Double>? =
        entry(ctx)?.let { MicCalibrationBand.limits(it.coverageLowHz, it.coverageHighHz) }

    @Synchronized
    fun save(ctx: Context, cal: ImportResult.Calibration, name: String) {
        val clean = name.replace('\n', ' ').replace('\r', ' ').trim().ifEmpty { "Calibration" }.take(120)
        val text = buildString {
            append("name=").append(clean).append('\n')
            cal.sensitivityDb?.let { append("sens=").append(String.format(Locale.ROOT, "%.4f", it)).append('\n') }
            append(String.format(Locale.ROOT, "range=%.4f %.4f", cal.coverageLowHz, cal.coverageHighHz)).append('\n')
            for (i in cal.response.freqs.indices) {
                append(String.format(Locale.ROOT, "%.4f %.4f", cal.response.freqs[i], cal.response.db[i])).append('\n')
            }
        }
        val f = file(ctx)
        val tmp = File(f.parentFile, "$FILE_NAME.tmp")
        tmp.writeText(text, Charsets.UTF_8)
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        cache = Entry(clean, cal.sensitivityDb, cal.response, cal.coverageLowHz, cal.coverageHighHz)
        loaded = true
    }

    @Synchronized
    fun clear(ctx: Context) {
        file(ctx).delete()
        cache = null
        loaded = true
    }

    @Synchronized
    private fun entry(ctx: Context): Entry? {
        if (!loaded) {
            cache = runCatching { parse(file(ctx)) }.getOrNull()
            loaded = true
        }
        return cache
    }

    private fun parse(f: File): Entry? {
        if (!f.isFile) return null
        var name: String? = null
        var sens: Double? = null
        val freqs = ArrayList<Double>()
        val db = ArrayList<Double>()
        var range: Pair<Double, Double>? = null
        f.forEachLine(Charsets.UTF_8) { line ->
            when {
                line.startsWith("name=") -> name = line.substring(5)
                line.startsWith("sens=") -> sens = line.substring(5).toDoubleOrNull()
                line.startsWith("range=") -> {
                    val p = line.substring(6).trim().split(' ')
                    val lo = p.getOrNull(0)?.toDoubleOrNull()
                    val hi = p.getOrNull(1)?.toDoubleOrNull()
                    if (lo != null && hi != null && hi > lo) range = lo to hi
                }
                line.isNotBlank() -> {
                    val p = line.trim().split(' ')
                    val fr = p.getOrNull(0)?.toDoubleOrNull()
                    val v = p.getOrNull(1)?.toDoubleOrNull()
                    if (fr != null && v != null) { freqs += fr; db += v }
                }
            }
        }
        if (name == null || freqs.size < 2) return null
        val r = range
        return if (r == null) Entry(name!!, sens, FrequencyResponse(freqs.toDoubleArray(), db.toDoubleArray()))
        else Entry(name!!, sens, FrequencyResponse(freqs.toDoubleArray(), db.toDoubleArray()), r.first, r.second)
    }
}

/**
 * Response of a point corrected by the microphone calibration: the calibration (microphone deviation) is
 * subtracted at each frequency, then the curve is brought back to 0 dB over 500 Hz–2 kHz as before.
 */
fun applyMicCalibration(freqsHz: DoubleArray, levelDb: DoubleArray, calibration: FrequencyResponse): DoubleArray {
    val r = FrequencyResponse(freqsHz, levelDb).minusCalibration(calibration)
    return r.normalized().db
}
