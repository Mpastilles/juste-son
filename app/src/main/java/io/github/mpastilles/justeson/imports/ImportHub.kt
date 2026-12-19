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
 * Seul point d'instanciation des classes du moteur pour l'import (sprint 5) : lecteur de fichiers,
 * calcul de l'EQ casque, calibration du micro.
 */
object ImportHub {
    /** Lecteur de fichiers du moteur (CSV, REW, FRD, ParametricEQ, calibration). */
    val importer: FileImporter by lazy { TextFileImporter() }

    /** Calcul de l'EQ casque (quelques centaines de ms : hors du thread principal). */
    val design: HeadphoneEqDesign by lazy { DefaultHeadphoneEqDesign() }

    /** Calibration du micro, partagée avec la chaîne de mesure ([MicCalibrationStore]). */
    fun micCalibration(context: Context): MicCalibrationAccess = StoreMicCalibration(context.applicationContext)
}

/** Calibration du micro enregistrée : nom du fichier d'origine. */
interface MicCalibrationAccess {
    /** Nom du fichier chargé, ou null s'il n'y en a pas. */
    fun fileName(): String?
    fun save(fileName: String, text: String)
    fun clear()
}

/** Adaptateur vers [MicCalibrationStore] : le texte est relu par le lecteur du moteur. */
private class StoreMicCalibration(private val ctx: Context) : MicCalibrationAccess {
    override fun fileName(): String? = MicCalibrationStore.name(ctx)

    override fun save(fileName: String, text: String) {
        when (val r = ImportHub.importer.import(fileName, text, ImportFormat.MIC_CALIBRATION)) {
            is ImportResult.Calibration -> MicCalibrationStore.save(ctx, r, fileName)
            is ImportResult.Failure -> throw IllegalArgumentException(r.message)
            else -> throw IllegalArgumentException("Ce fichier n'est pas une calibration de micro.")
        }
    }

    override fun clear() = MicCalibrationStore.clear(ctx)
}
