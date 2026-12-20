// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.imports

import android.content.Context
import io.github.mpastilles.justeson.dsp.DefaultHeadphoneEqDesign
import io.github.mpastilles.justeson.dsp.FileImporter
import io.github.mpastilles.justeson.dsp.HeadphoneEqDesign
import io.github.mpastilles.justeson.dsp.ImportFormat
import io.github.mpastilles.justeson.dsp.ImportResult
import io.github.mpastilles.justeson.dsp.TextFileImporter
import io.github.mpastilles.justeson.measure.MicCalibrationStore

/**
 * Single instantiation point of the engine classes for the import (sprint 5): file reader,
 * headphone EQ calculation, microphone calibration.
 */
object ImportHub {
    /** File reader of the engine (CSV, REW, FRD, ParametricEQ, calibration). */
    val importer: FileImporter by lazy { TextFileImporter() }

    /** Headphone EQ calculation (a few hundred ms: off the main thread). */
    val design: HeadphoneEqDesign by lazy { DefaultHeadphoneEqDesign() }

    /** Microphone calibration, shared with the measurement chain ([MicCalibrationStore]). */
    fun micCalibration(context: Context): MicCalibrationAccess = StoreMicCalibration(context.applicationContext)
}

/** Saved microphone calibration: name of the original file. */
interface MicCalibrationAccess {
    /** Name of the loaded file, or null if there is none. */
    fun fileName(): String?
    fun save(fileName: String, text: String)
    fun clear()
}

/** Adapter to [MicCalibrationStore]: the text is read again by the engine's reader. */
private class StoreMicCalibration(private val ctx: Context) : MicCalibrationAccess {
    override fun fileName(): String? = MicCalibrationStore.name(ctx)

    override fun save(fileName: String, text: String) {
        when (val r = ImportHub.importer.import(fileName, text, ImportFormat.MIC_CALIBRATION)) {
            is ImportResult.Calibration -> MicCalibrationStore.save(ctx, r, fileName)
            is ImportResult.Failure -> throw IllegalArgumentException(r.message)
            else -> throw io.github.mpastilles.justeson.AppError(io.github.mpastilles.justeson.AppError.Reason.NOT_A_CALIBRATION)
        }
    }

    override fun clear() = MicCalibrationStore.clear(ctx)
}
