// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.correction

import io.github.mpastilles.justeson.dsp.EqFilter
import io.github.mpastilles.justeson.dsp.EqProfile
import io.github.mpastilles.justeson.dsp.FilterType
import io.github.mpastilles.justeson.measure.FilterInfo
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.RoomResult

/** Conversions between the analysis result (types as text) and the profile of the dsp module. */
object FilterConversion {
    /** Text types of the analysis result: "PK", "LS" / "LSC", "HS" / "HSC" (the demo writes LSC). */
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

    /** Matching filter, or a clear exception if the type is unknown. */
    fun toEqFilter(info: FilterInfo): EqFilter {
        val t = requireNotNull(typeOf(info.type)) { "type de filtre inconnu : ${info.type}" }
        return EqFilter(t, info.freqHz, info.gainDb, info.q)
    }

    fun toInfo(f: EqFilter) = FilterInfo(nameOf(f.type), f.freqHz, f.gainDb, f.q)

    /** Computed profile, rebuilt from the filters and the preamp of the result. */
    fun profileOf(r: RoomResult, sampleRate: Int = 48_000) =
        EqProfile(r.preampDb, r.filters.map { toEqFilter(it) }, sampleRate)

    /** Correction to save from an analysis result (the computed profile also serves as the original profile). */
    fun correctionOf(
        r: RoomResult, mode: MeasureMode, target: io.github.mpastilles.justeson.measure.TargetKind,
        pointCount: Int, outputName: String?, nowMs: Long, pointWeights: Map<String, Double>? = null,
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
            marginDb = r.marginDb?.takeIf { m -> m.size == r.freqsHz.size && m.all { it.isFinite() } },
            pointWeights = pointWeights?.takeIf { it.isNotEmpty() },
            pointMarginsDb = r.pointMarginsDb?.filterValues { m -> m.size == r.freqsHz.size && m.all { it.isFinite() } }?.takeIf { it.isNotEmpty() },
            gapsHz = r.gapsHz.takeIf { it.isNotEmpty() },
            pointGapsHz = r.pointGapsHz.takeIf { it.isNotEmpty() },
        )
    }
}
