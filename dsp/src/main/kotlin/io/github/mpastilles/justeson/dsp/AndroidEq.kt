// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

/*
 * Sprint 3 contract (calculation side): translation of a parametric profile (biquads + preamp) into
 * settings for Android's DynamicsProcessing equalizer, which only knows bands
 * (upper cutoff frequency + gain). Implementation: acoustic engine.
 */

/** One band of the DynamicsProcessing EQ: applies up to [cutoffHz] (upper edge), gain in dB. */
data class DpBand(val cutoffHz: Float, val gainDb: Float)

/** Full settings to send to DynamicsProcessing (same pre-EQ on every channel). */
data class DpEqSettings(
    /** Input gain (dB, ≤ 0): headroom against clipping, taken from the profile's preamp. */
    val inputGainDb: Float,
    val bands: List<DpBand>,
    /** Levels (whole dB) of the classic Android equalizer used along with it (D82, [SplitEqMapper]); empty = not used. */
    val classicDb: List<Int> = emptyList(),
)

/** Profile → DynamicsProcessing translation and model of the response actually obtained. */
interface AndroidEqMapper {
    /** Settings for [profile] at the given [intensity] (0..1). Bands sorted by increasing cutoff. */
    fun map(profile: EqProfile, intensity: Double = 1.0): DpEqSettings

    /** Response (dB, input gain included) that DynamicsProcessing produces with [settings], on [freqsHz]. */
    fun realizedDb(settings: DpEqSettings, freqsHz: DoubleArray): DoubleArray
}
