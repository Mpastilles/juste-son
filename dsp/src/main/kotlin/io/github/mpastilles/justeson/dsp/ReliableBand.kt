// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.max
import kotlin.math.min

/**
 * Bande de correction réellement permise par la mesure : la bande de base de l'EQ (micro calibré :
 * 20 Hz–20 kHz ; micro interne : 40 Hz–5 kHz) restreinte aux fréquences où CHAQUE point utilisé a un RSB
 * suffisant ([PointAnalysis.reliableLowHz]–[PointAnalysis.reliableHighHz], RSB lissé 1/6 d'octave ≥ 20 dB).
 *
 * Pourquoi tous les points : la moyenne en énergie d'un point noyé dans le bruit y est surestimée (le
 * bruit s'ajoute à la réponse) ; l'EQ couperait alors une bosse qui n'existe pas. Le plus étroit l'emporte.
 *
 * Règle :
 * - bas = max(bas de base, bas fiable de chaque point), haut = min(haut de base, haut fiable de chaque point) ;
 * - un point à bande inconnue (NaN : RSB < 20 dB à 1 kHz même) compte pour le cœur [coreLowHz]–[coreHighHz],
 *   seule bande que le contrôle LOW_SNR garantit ;
 * - si le résultat est vide ou trop étroit (haut ≤ 2 × bas, moins d'une octave), repli sur le cœur borné à la
 *   bande de base, signalé par [Result.fallback].
 * La coupure basse de l'enceinte ([EqDesigner]) s'applique ensuite par-dessus.
 */
object ReliableBand {
    /** Cœur de la bande de correction, où le contrôle LOW_SNR exige déjà 20 dB (voir [PointAnalysisConfig]). */
    const val CORE_LOW_HZ = 100.0
    const val CORE_HIGH_HZ = 5_000.0

    /** Largeur minimale (rapport haut / bas) d'une bande retenue. */
    const val MIN_RATIO = 2.0

    data class Result(
        val lowHz: Double,
        val highHz: Double,
        /** Intersection vide ou dégénérée : repli sur le cœur. */
        val fallback: Boolean,
        /** Vrai si la bande retenue est plus étroite que la bande de base. */
        val restricted: Boolean,
    )

    /**
     * @param bands bande fiable (bas, haut) de chaque point utilisé ; NaN = inconnue (compte pour le cœur).
     */
    fun intersect(
        baseLowHz: Double,
        baseHighHz: Double,
        bands: List<Pair<Double, Double>>,
        coreLowHz: Double = CORE_LOW_HZ,
        coreHighHz: Double = CORE_HIGH_HZ,
    ): Result {
        require(baseLowHz > 0 && baseHighHz > baseLowHz)
        var lo = baseLowHz
        var hi = baseHighHz
        for ((l, h) in bands) {
            val known = l.isFinite() && h.isFinite() && l > 0 && h > l
            lo = max(lo, if (known) l else coreLowHz)
            hi = min(hi, if (known) h else coreHighHz)
        }
        if (hi <= lo * MIN_RATIO) {
            val fl = max(baseLowHz, coreLowHz)
            val fh = min(baseHighHz, coreHighHz)
            return Result(fl, fh, fallback = true, restricted = fl > baseLowHz || fh < baseHighHz)
        }
        return Result(lo, hi, fallback = false, restricted = lo > baseLowHz || hi < baseHighHz)
    }

    /** Règles de l'EQ [base] limitées à la bande retenue [r]. */
    fun apply(base: EqDesignConfig, r: Result): EqDesignConfig =
        if (!r.restricted) base else base.copy(correctionLowHz = r.lowHz, correctionHighHz = r.highHz)
}
