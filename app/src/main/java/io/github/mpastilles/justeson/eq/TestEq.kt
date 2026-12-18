// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.eq

/** Une bande de l'EQ : [cutoffHz] = fréquence haute de la bande, [gainDb] = gain appliqué. */
data class BandSpec(val cutoffHz: Float, val gainDb: Float)

/**
 * EQ de test, volontairement immanquable : tout ce qui est au-dessus de 1 kHz est coupé de 30 dB
 * (le son devient sourd, « dans une boîte »). Dessous : inchangé.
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
