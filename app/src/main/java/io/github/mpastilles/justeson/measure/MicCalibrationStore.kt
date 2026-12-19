// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.measure

import android.content.Context
import io.github.mpastilles.justeson.dsp.FrequencyResponse
import io.github.mpastilles.justeson.dsp.ImportResult
import java.io.File
import java.util.Locale

/**
 * Calibration du micro importée (US-16), gardée dans un fichier privé de l'app.
 *
 * Une fois enregistrée, chaque point mesuré en est corrigé ([SweepPointMeasurer]) et la bande corrigée
 * s'élargit à 20 Hz–20 kHz ([DefaultRoomAnalyzer]). Une mesure faite avant l'import (ou après
 * l'effacement) garde son état : chaque point dit s'il a été calibré ([PointResult.micCalibrated]).
 *
 * Format du fichier (texte UTF-8) : `name=…`, `sens=…` (facultatif), puis une ligne « fréquence dB »
 * par point de la grille 1/48 d'octave. Lecture tolérante : fichier abîmé = pas de calibration.
 */
object MicCalibrationStore {

    private const val FILE_NAME = "mic_calibration.dat"

    private class Entry(val name: String, val sensitivityDb: Double?, val response: FrequencyResponse)

    /** Cache mémoire ; [loaded] faux tant que le fichier n'a pas été lu. */
    @Volatile private var cache: Entry? = null
    @Volatile private var loaded = false

    private fun file(ctx: Context) = File(ctx.applicationContext.filesDir, FILE_NAME)

    /** Calibration enregistrée (dB à retrancher de la mesure, sur la grille), ou null. */
    fun load(ctx: Context): FrequencyResponse? = entry(ctx)?.response

    /** Nom affiché de la calibration (nom du fichier importé), ou null s'il n'y en a pas. */
    fun name(ctx: Context): String? = entry(ctx)?.name

    /** Sensibilité indiquée par le fichier (« Sens Factor »), pour information. */
    fun sensitivityDb(ctx: Context): Double? = entry(ctx)?.sensitivityDb

    @Synchronized
    fun save(ctx: Context, cal: ImportResult.Calibration, name: String) {
        val clean = name.replace('\n', ' ').replace('\r', ' ').trim().ifEmpty { "Calibration" }.take(120)
        val text = buildString {
            append("name=").append(clean).append('\n')
            cal.sensitivityDb?.let { append("sens=").append(String.format(Locale.ROOT, "%.4f", it)).append('\n') }
            for (i in cal.response.freqs.indices) {
                append(String.format(Locale.ROOT, "%.4f %.4f", cal.response.freqs[i], cal.response.db[i])).append('\n')
            }
        }
        val f = file(ctx)
        val tmp = File(f.parentFile, "$FILE_NAME.tmp")
        tmp.writeText(text, Charsets.UTF_8)
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        cache = Entry(clean, cal.sensitivityDb, cal.response)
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
        f.forEachLine(Charsets.UTF_8) { line ->
            when {
                line.startsWith("name=") -> name = line.substring(5)
                line.startsWith("sens=") -> sens = line.substring(5).toDoubleOrNull()
                line.isNotBlank() -> {
                    val p = line.trim().split(' ')
                    val fr = p.getOrNull(0)?.toDoubleOrNull()
                    val v = p.getOrNull(1)?.toDoubleOrNull()
                    if (fr != null && v != null) { freqs += fr; db += v }
                }
            }
        }
        if (name == null || freqs.size < 2) return null
        return Entry(name!!, sens, FrequencyResponse(freqs.toDoubleArray(), db.toDoubleArray()))
    }
}

/**
 * Réponse d'un point corrigée par la calibration du micro : la calibration (écart du micro) est
 * retranchée à chaque fréquence, puis la courbe est remise à 0 dB sur 500 Hz–2 kHz comme avant.
 */
fun applyMicCalibration(freqsHz: DoubleArray, levelDb: DoubleArray, calibration: FrequencyResponse): DoubleArray {
    val r = FrequencyResponse(freqsHz, levelDb).minusCalibration(calibration)
    return r.normalized().db
}
