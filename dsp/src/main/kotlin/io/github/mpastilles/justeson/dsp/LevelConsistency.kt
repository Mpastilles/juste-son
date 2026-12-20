// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.abs

/**
 * Contrôle du niveau capté d'un point à l'autre (avertissement NON bloquant : n'entre jamais dans le calcul
 * de la correction).
 *
 * Chaque point est ramené à 0 dB sur 500 Hz–2 kHz avant la moyenne ([RoomAnalysis]) : un changement de volume
 * entre deux points ne fausse donc pas le niveau de la moyenne. Il peut en revanche changer la FORME de la
 * réponse (traitements de l'enceinte qui dépendent du volume : loudness, limiteur, compression ; RSB), et rien
 * d'autre ne le détecte. On compare donc le niveau brut de chaque point ([PointAnalysis.rawLevelDb], niveau
 * moyen 500 Hz–2 kHz de la réponse déconvoluée, AVANT normalisation) à celui des autres points de la session.
 *
 * Règle : écart signé = niveau du point − niveau de référence ; avertissement si |écart| > [MAX_DEVIATION_DB].
 * Référence : avec au moins 3 points valides (le point compris), la MÉDIANE DE TOUS, qu'un point fautif ne peut
 * pas déplacer (validé sur téléphone : 2 points au même volume, 1 point +6,9 dB → seul ce point avertit ; avec
 * la médiane des seuls autres, les 2 points normaux avertissaient aussi). Avec 2 points, l'autre point (la
 * médiane des deux tomberait au milieu et diviserait l'écart par deux). Un seul point : pas de contrôle (NaN).
 *
 * Seuil [MAX_DEVIATION_DB] 3 dB : au-delà de la variation due au seul déplacement du téléphone entre les
 * emplacements (≈ 1 à 2 dB ; mesuré sur le téléphone de test : ±1 dB d'un point à l'autre au même volume,
 * saut de 12 dB quand le volume a changé). La réponse déconvoluée ne dépend pas du niveau du sweep joué (le
 * filtre inverse est calculé sur le sweep réellement joué) : seul le volume en aval (enceinte, téléphone, EQ)
 * déplace ce niveau.
 */
object LevelConsistency {
    /** Écart toléré entre le niveau d'un point et celui des autres (dB). */
    const val MAX_DEVIATION_DB = 3.0

    /** Bande du niveau brut : celle de la normalisation (étape 7 de la chaîne de calcul). */
    const val LEVEL_LO_HZ = 500.0
    const val LEVEL_HI_HZ = 2_000.0

    /** Médiane des valeurs finies de [values] ; NaN s'il n'y en a aucune. */
    fun median(values: List<Double>): Double {
        val v = values.filter { it.isFinite() }.sorted()
        if (v.isEmpty()) return Double.NaN
        val m = v.size / 2
        return if (v.size % 2 == 1) v[m] else (v[m - 1] + v[m]) / 2
    }

    /** Écart signé (dB) de [level] à la référence (voir la règle) ; [others] = niveaux des autres points (non finis ignorés). */
    fun deviationDb(level: Double, others: List<Double>): Double {
        if (!level.isFinite()) return Double.NaN
        val known = others.filter { it.isFinite() }
        val ref = if (known.size >= 2) median(known + level) else median(known)
        return if (ref.isNaN()) Double.NaN else level - ref
    }

    /** Vrai si l'écart [deviationDb] (NaN = pas de contrôle) dépasse le seuil. */
    fun warns(deviationDb: Double, limitDb: Double = MAX_DEVIATION_DB): Boolean =
        deviationDb.isFinite() && abs(deviationDb) > limitDb

    /** Écart de chaque niveau de [levels] à sa référence (même ordre ; NaN si pas de contrôle). */
    fun deviations(levels: List<Double>): List<Double> =
        levels.indices.map { i -> deviationDb(levels[i], levels.filterIndexed { j, _ -> j != i }) }

    /** Plus grand écart en valeur absolue (avec son signe) parmi [deviations] ; NaN si aucun n'est fini. */
    fun maxDeviation(deviations: List<Double>): Double =
        deviations.filter { it.isFinite() }.maxByOrNull { abs(it) } ?: Double.NaN
}
