// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.eq

/** One band of the EQ: [cutoffHz] = upper frequency of the band, [gainDb] = applied gain. */
data class BandSpec(val cutoffHz: Float, val gainDb: Float)

/**
 * Test EQ, deliberately unmistakable: everything above 1 kHz is cut by 30 dB
 * (the sound becomes dull, "in a box"). Below: unchanged.
 */
object TestEq {
    const val CORNER_HZ = 1000f
    const val CUT_DB = -30f

    fun bands(): List<BandSpec> = listOf(
        BandSpec(250f, 0f),
        BandSpec(500f, 0f),
        BandSpec(CORNER_HZ, 0f),
        BandSpec(1500f, CUT_DB),
        BandSpec(2500f, CUT_DB),
        BandSpec(5000f, CUT_DB),
        BandSpec(10000f, CUT_DB),
        BandSpec(20000f, CUT_DB),
    )
}
