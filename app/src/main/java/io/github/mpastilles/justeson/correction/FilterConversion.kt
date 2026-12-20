// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.correction

import io.github.mpastilles.justeson.dsp.EqFilter
import io.github.mpastilles.justeson.dsp.EqProfile
import io.github.mpastilles.justeson.dsp.FilterType
import io.github.mpastilles.justeson.measure.FilterInfo
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.RoomResult

/** Conversions entre le résultat d'analyse (types en texte) et le profil du module dsp. */
object FilterConversion {
    /** Types texte du résultat d'analyse : « PK », « LS » / « LSC », « HS » / « HSC » (la démo écrit LSC). */
    fun typeOf(name: String): FilterType? = when (name.trim().uppercase()) {
        "PK", "PEAKING" -> FilterType.PEAKING
        "LS", "LSC", "LOW_SHELF" -> FilterType.LOW_SHELF
        "HS", "HSC", "HIGH_SHELF" -> FilterType.HIGH_SHELF
        else -> null
    }

    fun nameOf(t: FilterType): String = when (t) {
        FilterType.PEAKING -> "PK"
        FilterType.LOW_SHELF -> "LS"
        FilterType.HIGH_SHELF -> "HS"
    }

    /** Filtre correspondant, ou une exception claire si le type est inconnu. */
    fun toEqFilter(info: FilterInfo): EqFilter {
        val t = requireNotNull(typeOf(info.type)) { "type de filtre inconnu : ${info.type}" }
        return EqFilter(t, info.freqHz, info.gainDb, info.q)
    }

    fun toInfo(f: EqFilter) = FilterInfo(nameOf(f.type), f.freqHz, f.gainDb, f.q)

    /** Profil calculé, reconstruit depuis les filtres et le préampli du résultat. */
    fun profileOf(r: RoomResult, sampleRate: Int = 48_000) =
        EqProfile(r.preampDb, r.filters.map { toEqFilter(it) }, sampleRate)

    /** Correction à enregistrer à partir d'un résultat d'analyse (le profil calculé sert aussi de profil d'origine). */
    fun correctionOf(
        r: RoomResult, mode: MeasureMode, target: io.github.mpastilles.justeson.measure.TargetKind,
        pointCount: Int, outputName: String?, nowMs: Long,
    ): Correction {
        val p = profileOf(r)
        return Correction(
            profile = p, intensity = 1.0, active = true, target = target, mode = mode,
            freqsHz = r.freqsHz, measuredDb = r.averageDb, targetDb = r.targetDb,
            correctionLowHz = r.correctionLowHz, correctionHighHz = r.correctionHighHz,
            rmsErrorBeforeDb = r.rmsErrorBeforeDb, edited = false, outputName = outputName, createdAtMs = nowMs,
            originalProfile = p, pointCount = pointCount,
            designInputDb = r.averageForCorrectionDb, stdDevDb = r.stdDevDb,
            reliableLowHz = r.reliableLowHz.takeIf { it.isFinite() && r.reliableHighHz.isFinite() },
            reliableHighHz = r.reliableHighHz.takeIf { it.isFinite() && r.reliableLowHz.isFinite() },
            micCalibrated = r.micCalibrated,
            referenceLevelDb = r.referenceLevelDb.takeIf { it.isFinite() },
        )
    }
}
