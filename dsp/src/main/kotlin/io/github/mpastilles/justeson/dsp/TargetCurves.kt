// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.log2
import kotlin.math.pow

/** Courbes cibles de la spec, en dB, sur une grille donnée (référence 1 kHz). */
object TargetCurves {

    fun flat(grid: DoubleArray) = FrequencyResponse(grid.copyOf(), DoubleArray(grid.size))

    /** Pièce : pente douce, grave un peu au-dessus de l'aigu (−0,8 dB par octave autour de 1 kHz). */
    fun room(grid: DoubleArray, slopeDbPerOctave: Double = -0.8) =
        FrequencyResponse(grid.copyOf(), DoubleArray(grid.size) { slopeDbPerOctave * log2(grid[it] / 1_000.0) })

    /** Voiture : grave renforcé sous 100 Hz (+6 dB), aigu adouci (−1 dB par octave au-dessus de 2 kHz). */
    fun car(grid: DoubleArray, bassBoostDb: Double = 6.0) =
        FrequencyResponse(grid.copyOf(), DoubleArray(grid.size) { i ->
            val f = grid[i]
            val bass = bassBoostDb / (1.0 + (f / 100.0).pow(4))
            val treble = if (f > 2_000.0) -1.0 * log2(f / 2_000.0) else 0.0
            bass + treble
        })
}
