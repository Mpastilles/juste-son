// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

/*
 * Sprint 5 contract (calculation side): file import and EQ for earbuds / headphones.
 * Implementation: acoustic engine. Pure Kotlin, without Android.
 */

/** Format of an imported file. */
enum class ImportFormat {
    /** CSV or TXT frequency / dB (AutoEq, Squiglink, own measurement). */
    FREQUENCY_RESPONSE,
    /** REW text export (frequency, level, phase). */
    REW,
    /** FRD (frequency, level, phase). */
    FRD,
    /** ParametricEQ.txt (Equalizer APO / AutoEq): filters already computed. */
    PARAMETRIC_EQ,
    /** Microphone calibration (.cal / .txt, UMIK type): microphone deviation per frequency. */
    MIC_CALIBRATION,
}

/**
 * Result of an import. [warnings] is the default French text (logs, tests); the application shows
 * [warningIssues] instead, translated into the chosen language.
 */
sealed class ImportResult {
    abstract val warnings: List<String>
    abstract val warningIssues: List<ImportIssue>

    /** Frequency response on the 1/48-octave 20 Hz–20 kHz grid, normalized to 0 dB at 1 kHz. */
    data class Response(
        val format: ImportFormat,
        val response: FrequencyResponse,
        override val warnings: List<String>,
        override val warningIssues: List<ImportIssue> = emptyList(),
        /** Range the file really covers; outside it [response] only extends the edge value. */
        val coveredLowHz: Double = 20.0,
        val coveredHighHz: Double = 20_000.0,
    ) : ImportResult()

    /** Profile already computed (ParametricEQ.txt). */
    data class Profile(val profile: EqProfile, override val warnings: List<String>, override val warningIssues: List<ImportIssue> = emptyList()) : ImportResult()

    /** Microphone calibration on the grid (dB to subtract from the measurement), sensitivity if any. */
    data class Calibration(
        val response: FrequencyResponse,
        val sensitivityDb: Double?,
        override val warnings: List<String>,
        override val warningIssues: List<ImportIssue> = emptyList(),
        /** Range actually covered by the file (Hz); outside this range, the curve extends the edge value. */
        val coverageLowHz: Double = 20.0,
        val coverageHighHz: Double = 20_000.0,
    ) : ImportResult()

    /** Unreadable or inconsistent file: [message] (French) says why; [issue] carries the cause to translate it. */
    data class Failure(
        val message: String,
        override val warnings: List<String> = emptyList(),
        override val warningIssues: List<ImportIssue> = emptyList(),
        val issue: ImportIssue? = null,
    ) : ImportResult()
}

/** Reading of files. [fileName] serves as a hint (extension); [hint] forces the format. */
interface FileImporter {
    fun detect(fileName: String, text: String): ImportFormat?
    fun import(fileName: String, text: String, hint: ImportFormat? = null): ImportResult
}

/** Target for earbuds and headphones (measurements on a coupler with pinna, GRAS 43AG / 45CA type). */
/** Defaults: HARMAN_IN_EAR_2019 (earbuds), HARMAN_OVER_EAR_2018 (headphones) — D30. */
enum class HeadphoneTarget {
    HARMAN_IN_EAR_2019, HARMAN_IN_EAR_2019_NO_BASS,
    HARMAN_OVER_EAR_2018, HARMAN_OVER_EAR_2018_NO_BASS,
    DIFFUSE_FIELD, FLAT,
}

/** Inverse EQ for earbuds / headphones, over 20 Hz–20 kHz. */
class HeadphoneEqResult(
    val profile: EqProfile,
    val freqs: DoubleArray,
    val measuredDb: DoubleArray,
    val targetDb: DoubleArray,
    /** Measurement + filters (without preamp), to compare with the target. */
    val predictedDb: DoubleArray,
    val rmsErrorBeforeDb: Double,
    val rmsErrorAfterDb: Double,
    /** Range the measurement really covers; the filters do not act outside it. */
    val coveredLowHz: Double = 20.0,
    val coveredHighHz: Double = 20_000.0,
)

interface HeadphoneEqDesign {
    /** Target curve on [freqs] (dB, normalized like the measurement). */
    fun target(target: HeadphoneTarget, freqs: DoubleArray): DoubleArray
    /** [coveredLowHz]–[coveredHighHz]: range the measurement really covers (see [ImportResult.Response.coveredLowHz]). */
    fun design(measured: FrequencyResponse, target: HeadphoneTarget, coveredLowHz: Double = 20.0, coveredHighHz: Double = 20_000.0): HeadphoneEqResult
}
