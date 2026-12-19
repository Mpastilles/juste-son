// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.correction

import io.github.mpastilles.justeson.dsp.EqFilter
import io.github.mpastilles.justeson.dsp.EqProfile
import io.github.mpastilles.justeson.dsp.FilterType
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/** Règles de l'édition manuelle des filtres (testées sur JVM). */
object FilterEditing {
    const val FREQ_MIN = 20.0
    const val FREQ_MAX = 20_000.0
    const val GAIN_MIN = -12.0
    const val GAIN_MAX = 6.0
    const val Q_MIN = 0.3
    const val Q_MAX = 10.0
    const val MAX_PEAKS = 10
    const val MAX_SHELVES = 2

    /** Ramène un filtre dans les bornes autorisées. */
    fun clamp(f: EqFilter): EqFilter = f.copy(
        freqHz = f.freqHz.coerceIn(FREQ_MIN, FREQ_MAX),
        gainDb = f.gainDb.coerceIn(GAIN_MIN, GAIN_MAX),
        q = f.q.coerceIn(Q_MIN, Q_MAX),
    )

    fun canAdd(filters: List<EqFilter>, type: FilterType): Boolean =
        if (type == FilterType.PEAKING) filters.count { it.type == FilterType.PEAKING } < MAX_PEAKS
        else filters.count { it.type != FilterType.PEAKING } < MAX_SHELVES

    /** Nouveau filtre neutre (gain 0) à régler ensuite. */
    fun newFilter(type: FilterType): EqFilter = when (type) {
        FilterType.PEAKING -> EqFilter(type, 1000.0, 0.0, 1.0)
        FilterType.LOW_SHELF -> EqFilter(type, 100.0, 0.0, 0.7)
        FilterType.HIGH_SHELF -> EqFilter(type, 8000.0, 0.0, 0.7)
    }

    /** Grille logarithmique 20 Hz–20 kHz sur laquelle on cherche le gain maximal. */
    private val grid = DoubleArray(481) { FREQ_MIN * (FREQ_MAX / FREQ_MIN).pow(it / 480.0) }

    /** Préampli : le plus petit recul (au dixième de dB) pour qu'aucune fréquence ne dépasse 0 dB. */
    fun preampFor(filters: List<EqFilter>, sampleRate: Int = 48_000): Double {
        if (filters.isEmpty()) return 0.0
        val p = EqProfile(0.0, filters, sampleRate)
        val maxGain = p.filtersResponseDb(grid).max()
        val v = -ceil(max(maxGain, 0.0) * 10.0 - 1e-9) / 10.0
        return if (v == 0.0) 0.0 else v
    }

    /** Profil complet (préampli recalculé) pour une liste de filtres. */
    fun profileOf(filters: List<EqFilter>, sampleRate: Int = 48_000) =
        EqProfile(preampFor(filters, sampleRate), filters, sampleRate)

    // Curseurs : fréquence et Q sont logarithmiques, le gain est linéaire par pas de 0,1 dB.
    const val SLIDER_STEPS = 1000
    const val GAIN_STEPS = 180

    fun freqToProgress(f: Double): Int = progressLog(f, FREQ_MIN, FREQ_MAX)
    fun progressToFreq(p: Int): Double = fromProgressLog(p, FREQ_MIN, FREQ_MAX)
    fun qToProgress(q: Double): Int = progressLog(q, Q_MIN, Q_MAX)
    fun progressToQ(p: Int): Double = fromProgressLog(p, Q_MIN, Q_MAX)
    fun gainToProgress(g: Double): Int = ((g.coerceIn(GAIN_MIN, GAIN_MAX) - GAIN_MIN) * 10.0).roundToInt()
    fun progressToGain(p: Int): Double = (GAIN_MIN + p.coerceIn(0, GAIN_STEPS) / 10.0)

    private fun progressLog(v: Double, lo: Double, hi: Double): Int =
        (((ln(v.coerceIn(lo, hi)) - ln(lo)) / (ln(hi) - ln(lo))) * SLIDER_STEPS).roundToInt()

    private fun fromProgressLog(p: Int, lo: Double, hi: Double): Double =
        exp(ln(lo) + p.coerceIn(0, SLIDER_STEPS) / SLIDER_STEPS.toDouble() * (ln(hi) - ln(lo)))
}
