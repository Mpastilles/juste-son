// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Réglages du calcul de correction, valeurs par défaut de la spec. */
data class EqDesignConfig(
    val sampleRate: Int = 48_000,
    val maxPeakingFilters: Int = 10,
    val useShelves: Boolean = true,
    /** Coupure maximale (dB, négatif). */
    val maxCutDb: Double = -12.0,
    /** Boost maximal (dB), réglable par l'utilisateur. */
    val maxBoostDb: Double = 6.0,
    val minQ: Double = 0.5,
    val maxQ: Double = 10.0,
    /** Au-dessus de cette fréquence, seulement des corrections larges (mode pièce). null pour désactiver. */
    val broadOnlyAboveHz: Double? = 500.0,
    val maxQBroad: Double = 2.0,
    /** Bande corrigée. Micro interne sans calibration : 40 Hz à 5 kHz. */
    val correctionLowHz: Double = 20.0,
    val correctionHighHz: Double = 20_000.0,
    /** Au-delà de cet écart-type entre points, la correction est désactivée. */
    val stdDevLimitDb: Double = 6.0,
    /** Chute (dB sous la référence 500 Hz–2 kHz) qui définit la coupure basse de l'enceinte. */
    val lowCutoffDropDb: Double = 10.0,
    /** On arrête d'ajouter des filtres quand l'écart restant est sous ce seuil (dB). */
    val toleranceDb: Double = 1.0,
    /** Q maximal d'une cloche qui amplifie : on ne remplit un creux que largement. */
    val maxBoostQ: Double = 1.5,
    /**
     * Au-dessus de la coupure basse, le boost permis croît de 0 à [maxBoostDb] sur cette largeur
     * (octaves) : on ne pousse pas un haut-parleur dans sa zone de chute.
     */
    val boostRampOctaves: Double = 1.0,
    /**
     * Régularisation : coût d'un filtre ≈ pénalité × |gain| (dB² d'écart sur la grille 1/48 d'octave
     * par dB de gain), plus fort pour les boosts. Empêche le surajustement et les filtres qui se
     * combattent ; linéaire, il n'incite pas à répartir une correction sur des filtres identiques.
     */
    val cutPenalty: Double = 3.0,
    val boostPenalty: Double = 10.0,
    /** Coût par dB d'un filtre qui en contrarie un autre de signe opposé et proche en fréquence. */
    val fightPenalty: Double = 30.0,
    /** Détection de la coupure basse d'une enceinte (sans objet pour des écouteurs ou un casque). */
    val detectLowCutoff: Boolean = true,
    /** Un boost ne dépasse pas la tendance de l'écart lissée sur une octave (pièce : aucun creux étroit rempli). */
    val boostFollowsBroadTrend: Boolean = true,
    /** Fréquences de départ des plateaux grave et aigu. */
    val lowShelfHz: Double = 105.0,
    val highShelfHz: Double = 8_000.0,
    /** Plateaux à fréquence et Q fixes ([shelfQ]) : seul leur gain est optimisé (comme AutoEq). */
    val fixedShelves: Boolean = false,
    val shelfQ: Double = 0.7,
    /** Fréquence maximale du centre des cloches, ou null (haut de la bande corrigée). */
    val peakingMaxHz: Double? = null,
    /** Au-dessus de cette fréquence, l'écart compte avec le poids [trebleWeight] et aucune cloche n'y est visée. */
    val trebleWeightAboveHz: Double? = null,
    val trebleWeight: Double = 0.3,
) {
    init {
        require(maxCutDb < 0 && maxBoostDb >= 0)
        require(minQ > 0 && maxQ >= minQ && maxQBroad >= minQ && maxBoostQ >= minQ)
        require(boostRampOctaves >= 0 && cutPenalty >= 0 && boostPenalty >= 0 && fightPenalty >= 0)
        require(correctionLowHz > 0 && correctionHighHz > correctionLowHz)
        require(correctionHighHz < sampleRate / 2.0)
        require(lowShelfHz > 0 && highShelfHz > lowShelfHz && shelfQ > 0 && trebleWeight in 0.0..1.0)
    }

    fun maxQAt(f: Double): Double = if (broadOnlyAboveHz != null && f > broadOnlyAboveHz) min(maxQ, maxQBroad) else maxQ

    companion object {
        /** Micro interne sans calibration : correction limitée de 40 Hz à 5 kHz. */
        fun uncalibratedInternalMic() = EqDesignConfig(correctionLowHz = 40.0, correctionHighHz = 5_000.0)
    }
}

/** Profil d'EQ : préampli négatif et filtres biquad à phase minimale. */
data class EqProfile(val preampDb: Double, val filters: List<EqFilter>, val sampleRate: Int = 48_000) {

    /** Réponse des filtres seuls (sans préampli), en dB. */
    fun filtersResponseDb(f: Double): Double = filters.sumOf { it.magnitudeDb(f, sampleRate) }

    fun filtersResponseDb(freqs: DoubleArray): DoubleArray = DoubleArray(freqs.size) { filtersResponseDb(freqs[it]) }

    /** Profil appliqué à une intensité de 0 à 1 (curseur 0–100 %) : gains et préampli mis à l'échelle. */
    fun withIntensity(intensity: Double): EqProfile {
        require(intensity in 0.0..1.0)
        return copy(preampDb = preampDb * intensity, filters = filters.map { it.copy(gainDb = it.gainDb * intensity) })
    }

    /** Export texte Equalizer APO / AutoEq (ParametricEQ.txt). */
    fun toEqualizerApo(): String = buildString {
        append("Preamp: ").append(fmt(preampDb, 1)).append(" dB\n")
        filters.forEachIndexed { i, f ->
            append("Filter ").append(i + 1).append(": ON ").append(f.type.apoCode)
                .append(" Fc ").append(fmt(f.freqHz, 0)).append(" Hz")
                .append(" Gain ").append(fmt(f.gainDb, 1)).append(" dB")
                .append(" Q ").append(fmt(f.q, 2)).append('\n')
        }
    }

    private fun fmt(v: Double, decimals: Int): String {
        val s = String.format(java.util.Locale.ROOT, "%.${decimals}f", v)
        // Évite « -0.0 ».
        return if (s.trimStart('-').all { it == '0' || it == '.' }) s.trimStart('-') else s
    }
}

class EqDesignResult(
    val profile: EqProfile,
    /** Correction visée à chaque fréquence, après application des règles (dB). */
    val desiredDb: DoubleArray,
    val weights: DoubleArray,
    /** Point −10 dB de l'enceinte, s'il a été détecté. */
    val lowCutoffHz: Double?,
    /**
     * Écart quadratique moyen à la cible sur la bande utile [evalLowHz]–[evalHighHz], avant et après
     * (dB), après retrait de l'écart moyen : un simple décalage de niveau n'est pas une erreur.
     */
    val rmsErrorBeforeDb: Double,
    val rmsErrorAfterDb: Double,
    /** Bande utile : de max(bas de la bande corrigée, coupure basse de l'enceinte) au haut de la bande corrigée. */
    val evalLowHz: Double,
    val evalHighHz: Double,
)

/**
 * Calcul de l'EQ correctif : placement glouton des filtres sur les plus grands écarts,
 * puis optimisation par moindres carrés régularisés (Levenberg–Marquardt) sur la grille logarithmique.
 *
 * Règles (philosophie de la spec) :
 * - on coupe les bosses plutôt que de remplir les creux : un boost ne dépasse pas la tendance de
 *   l'écart lissée sur une octave, reste large (Q ≤ [EqDesignConfig.maxBoostQ]) et coûte plus cher
 *   qu'une coupure dans la régularisation ;
 * - rien n'est visé sous la coupure basse de l'enceinte, et la correction n'y amplifie jamais
 *   (contrainte unilatérale forte, plateau grave limité aux coupures, vérification finale) ;
 * - au-dessus de la coupure, le boost permis croît progressivement sur [EqDesignConfig.boostRampOctaves]
 *   octave(s), et une cloche qui amplifie est centrée au-delà de cette rampe ;
 * - chaque filtre a un coût proportionnel à son gain et garde le signe choisi à sa pose ; une cloche
 *   qui amplifie ne se pose que là où un boost est voulu : pas de paires de filtres opposés qui
 *   se compensent pour suivre un détail.
 */
class EqDesigner(private val config: EqDesignConfig = EqDesignConfig()) {

    /**
     * @param measured réponse moyenne, lissée pour la correction (voir [Smoothing.forCorrection]).
     * @param target courbe cible (voir [TargetCurves]).
     * @param stdDevDb écart-type entre points de mesure, sur la même grille, ou null.
     */
    fun design(measured: FrequencyResponse, target: FrequencyResponse, stdDevDb: DoubleArray? = null): EqDesignResult {
        val freqs = measured.freqs
        if (stdDevDb != null) require(stdDevDb.size == freqs.size)
        // Normalisation sur 500 Hz–2 kHz : la zone sous la coupure n'y entre pas.
        val m = measured.normalized()
        val t = target.resample(freqs).normalized()
        val cutoff = if (config.detectLowCutoff) detectLowCutoff(m) else null
        val evalLow = max(config.correctionLowHz, cutoff ?: 0.0)
        val evalHigh = config.correctionHighHz
        val inBand = BooleanArray(freqs.size) { freqs[it] in evalLow..evalHigh }

        val e = DoubleArray(freqs.size) { t.db[it] - m.db[it] }
        // Tendance large de l'écart, calculée dans la bande utile seulement (la chute sous la
        // coupure, de plusieurs dizaines de dB, la fausserait).
        val eBroad = bandDbAverage(freqs, e, inBand, 1.0)
        val desired = DoubleArray(freqs.size)
        val weights = DoubleArray(freqs.size)
        // Sous la coupure basse de l'enceinte : pas de cible, et interdiction d'amplifier.
        val noBoost = BooleanArray(freqs.size) { cutoff != null && freqs[it] <= cutoff }
        for (i in freqs.indices) {
            val f = freqs[i]
            when {
                !inBand[i] -> { desired[i] = 0.0; weights[i] = 0.05 }
                stdDevDb != null && stdDevDb[i] > config.stdDevLimitDb -> { desired[i] = 0.0; weights[i] = 0.3 }
                config.trebleWeightAboveHz != null && f > config.trebleWeightAboveHz -> {
                    desired[i] = e[i].coerceIn(config.maxCutDb, config.maxBoostDb); weights[i] = config.trebleWeight
                }
                e[i] > 0.0 -> {
                    // Pas de boost sur un creux étroit (tendance large seulement), ni dans la chute de l'enceinte.
                    val broad = if (config.boostFollowsBroadTrend) max(eBroad[i], 0.0) else Double.MAX_VALUE
                    desired[i] = minOf(e[i], broad, boostCapAt(f, cutoff))
                    weights[i] = 1.0
                }
                else -> { desired[i] = max(e[i], config.maxCutDb); weights[i] = 1.0 }
            }
        }

        // Plateau grave : en coupure seulement si l'enceinte a une coupure basse détectée (un
        // plateau qui monte amplifierait aussi tout ce qui est en dessous).
        val lowShelfCutOnly = cutoff != null
        val boostMinHz = cutoff?.let { it * 2.0.pow(config.boostRampOctaves) } ?: evalLow
        val model = Model(freqs, desired, weights, noBoost, evalLow, boostMinHz)
        val filters = mutableListOf<EqFilter>()
        // Signe imposé à chaque filtre (+1 amplifie seulement, −1 coupe seulement, 0 libre) : une
        // cloche placée pour couper une bosse ne se retourne pas en boost pendant l'optimisation.
        val signs = mutableListOf<Int>()
        if (config.useShelves) {
            filters += EqFilter(FilterType.LOW_SHELF, clampFreq(FilterType.LOW_SHELF, cutoff ?: config.lowShelfHz), 0.0, config.shelfQ)
            signs += if (lowShelfCutOnly) -1 else 0
            if (config.correctionHighHz > 2_000.0) {
                filters += EqFilter(FilterType.HIGH_SHELF, clampFreq(FilterType.HIGH_SHELF, config.highShelfHz), 0.0, config.shelfQ)
                signs += 0
            }
            optimize(model, filters, signs)
        }

        // Zones où une cloche a déjà été essayée sans bénéfice : on passe au plus grand écart suivant.
        val excluded = BooleanArray(freqs.size)
        val (pkLo, pkHi) = freqBounds(FilterType.PEAKING, evalLow)
        var peaking = 0
        var attempts = 0
        while (peaking < config.maxPeakingFilters && attempts < 3 * config.maxPeakingFilters) {
            attempts++
            val current = model.response(filters)
            var best = -1
            var bestAbs = 0.0
            for (i in freqs.indices) {
                if (weights[i] < 1.0 || excluded[i]) continue
                val r = desired[i] - current[i]
                // Un boost ne se place que là où un boost est voulu (pas pour remplir le creux creusé par
                // des coupures voisines), et au-dessus de la rampe de la coupure basse.
                if (r > 0 && (desired[i] <= 0.0 || freqs[i] < boostMinHz)) continue
                if (abs(r) > bestAbs) { bestAbs = abs(r); best = i }
            }
            if (best < 0 || bestAbs < config.toleranceDb) break
            val r0 = desired[best] - current[best]
            var lo = best
            while (lo > 0 && sameLobe(desired[lo - 1] - current[lo - 1], r0)) lo--
            var hi = best
            while (hi < freqs.size - 1 && sameLobe(desired[hi + 1] - current[hi + 1], r0)) hi++
            val f0 = freqs[best].coerceIn(pkLo, pkHi)
            val sign = if (r0 > 0) 1 else -1
            // Pas de doublon : une cloche de même signe déjà à moins de 1/24 d'octave.
            if (filters.indices.any { k ->
                    filters[k].type == FilterType.PEAKING && signs[k] == sign && abs(log2(filters[k].freqHz / f0)) < 1.0 / 24
                }) {
                for (i in lo..hi) excluded[i] = true
                continue
            }
            val bw = freqs[hi] - freqs[lo]
            val (qLo, qHi) = qBounds(FilterType.PEAKING, f0, r0)
            // Un boost part de son Q maximal (déjà large) : parti trop large, il déborderait sous la
            // coupure et l'optimisation le ramènerait vers zéro au lieu de le resserrer.
            val q = if (bw <= 0.0 || r0 > 0) qHi else (f0 / bw).coerceIn(qLo, qHi)
            val before = model.cost(filters)
            val trial = filters.toMutableList()
            val trialSigns = signs.toMutableList()
            trial += EqFilter(FilterType.PEAKING, f0, r0.coerceIn(config.maxCutDb, config.maxBoostDb), q)
            trialSigns += sign
            optimize(model, trial, trialSigns)
            // Un filtre qui n'apporte presque rien (régularisation comprise) n'est pas gardé.
            if (model.cost(trial) > before * 0.99) {
                for (i in lo..hi) excluded[i] = true
                continue
            }
            filters.clear(); filters.addAll(trial)
            signs.clear(); signs.addAll(trialSigns)
            peaking++
        }
        prune(model, filters, signs)
        if (enforceNoBoostBelow(model, filters, signs, cutoff)) {
            prune(model, filters, signs)
            enforceNoBoostBelow(model, filters, signs, cutoff)
        }

        val kept = filters.filter { abs(it.gainDb) >= 0.1 }
            .sortedWith(compareBy({ it.type.ordinal != FilterType.LOW_SHELF.ordinal }, { it.type == FilterType.HIGH_SHELF }, { it.freqHz }))
        val finalResponse = model.response(kept)
        val maxGain = finalResponse.maxOrNull() ?: 0.0
        val preamp = -ceil(max(maxGain, 0.0) * 10.0) / 10.0
        val profile = EqProfile(preamp, kept, config.sampleRate)

        val evaluated = BooleanArray(freqs.size) { inBand[it] && weights[it] >= 1.0 }
        return EqDesignResult(
            profile = profile,
            desiredDb = desired,
            weights = weights,
            lowCutoffHz = cutoff,
            rmsErrorBeforeDb = rmsInBand(evaluated) { e[it] },
            rmsErrorAfterDb = rmsInBand(evaluated) { e[it] - finalResponse[it] },
            evalLowHz = evalLow,
            evalHighHz = evalHigh,
        )
    }

    /**
     * Élagage : un filtre posé tôt peut devenir inutile une fois les suivants en place (par exemple
     * une coupure qui compensait un boost depuis réduit). On retire, un par un, les cloches dont
     * l'absence coûte moins de 1 % (régularisation comprise), en réoptimisant les autres.
     */
    private fun prune(model: Model, filters: MutableList<EqFilter>, signs: MutableList<Int>) {
        var changed = true
        while (changed) {
            changed = false
            val cost = model.cost(filters)
            val order = filters.indices.filter { filters[it].type == FilterType.PEAKING }.sortedBy { abs(filters[it].gainDb) }
            for (k in order) {
                val trial = filters.toMutableList().also { it.removeAt(k) }
                val trialSigns = signs.toMutableList().also { it.removeAt(k) }
                optimize(model, trial, trialSigns)
                if (model.cost(trial) <= cost * 1.01) {
                    filters.clear(); filters.addAll(trial)
                    signs.clear(); signs.addAll(trialSigns)
                    changed = true
                    break
                }
            }
        }
    }

    /** Boost permis à [f]
 : nul à la coupure basse, plein [EqDesignConfig.boostRampOctaves] octaves au-dessus. */
    private fun boostCapAt(f: Double, cutoff: Double?): Double {
        if (cutoff == null || config.boostRampOctaves == 0.0) return config.maxBoostDb
        val x = (log2(f / cutoff) / config.boostRampOctaves).coerceIn(0.0, 1.0)
        return config.maxBoostDb * x
    }

    /**
     * Garantie finale : la correction n'amplifie pas sous la coupure basse (au plus
     * [NO_BOOST_TOLERANCE_DB]). Une cloche large qui amplifie au-dessus de la coupure déborde un peu
     * en dessous : on pose alors un plateau grave en coupure sur la coupure (protection du
     * haut-parleur) et on réoptimise ; s'il reste un dépassement, on creuse ce plateau, puis, en
     * dernier recours, on réduit les gains positifs. Vrai si le profil a été modifié.
     */
    private fun enforceNoBoostBelow(model: Model, filters: MutableList<EqFilter>, signs: MutableList<Int>, cutoff: Double?): Boolean {
        if (cutoff == null || model.maxBoostBelow(filters) <= NO_BOOST_TOLERANCE_DB) return false
        val ls = filters.indexOfFirst { it.type == FilterType.LOW_SHELF }
        val protection = EqFilter(FilterType.LOW_SHELF, clampFreq(FilterType.LOW_SHELF, cutoff), -model.maxBoostBelow(filters), 0.7)
        if (ls < 0 && config.useShelves) {
            filters.add(0, protection); signs.add(0, -1)
        } else if (ls >= 0 && abs(filters[ls].gainDb) < 0.1) {
            filters[ls] = protection; signs[ls] = -1
        }
        optimize(model, filters, signs)
        val k = filters.indexOfFirst { it.type == FilterType.LOW_SHELF && it.freqHz <= 2 * cutoff }
        repeat(40) {
            val over = model.maxBoostBelow(filters)
            if (over <= NO_BOOST_TOLERANCE_DB) return true
            if (k >= 0 && filters[k].gainDb > config.maxCutDb) {
                filters[k] = filters[k].copy(gainDb = max(config.maxCutDb, filters[k].gainDb - over))
            } else {
                for (j in filters.indices) {
                    val f = filters[j]
                    if (f.gainDb > 0) filters[j] = f.copy(gainDb = f.gainDb * 0.9)
                }
            }
        }
        return true
    }

    /**
     * Point −[EqDesignConfig.lowCutoffDropDb] dB : en montant depuis le bas de la grille, première
     * fréquence qui repasse au-dessus du seuil (un creux de pièce dans le haut grave ne compte pas
     * comme une coupure). null si la réponse est au-dessus du seuil dès le bas de la grille.
     */
    fun detectLowCutoff(normalized: FrequencyResponse): Double? {
        val f = normalized.freqs
        val limit = f.indexOfLast { it <= 200.0 }
        if (limit < 0 || normalized.db[0] >= -config.lowCutoffDropDb) return null
        for (i in 1..limit) {
            if (normalized.db[i] >= -config.lowCutoffDropDb) return f[i - 1]
        }
        return f[limit]
    }

    private fun sameLobe(r: Double, r0: Double) = r * r0 > 0 && abs(r) > abs(r0) / 2

    /** Écart rms après retrait de l'écart moyen, sur les points [mask]. */
    private fun rmsInBand(mask: BooleanArray, err: (Int) -> Double): Double {
        val idx = mask.indices.filter { mask[it] }
        if (idx.isEmpty()) return 0.0
        val mean = idx.sumOf { err(it) } / idx.size
        return sqrt(idx.sumOf { val v = err(it) - mean; v * v } / idx.size)
    }

    /** Moyenne glissante en dB sur 1/[fraction] d'octave, limitée aux points [mask] (0 si aucun). */
    private fun bandDbAverage(freqs: DoubleArray, values: DoubleArray, mask: BooleanArray, fraction: Double): DoubleArray {
        val halfWidth = 0.5 / fraction
        return DoubleArray(freqs.size) { i ->
            var s = 0.0
            var c = 0
            for (j in freqs.indices) {
                if (mask[j] && abs(log2(freqs[j] / freqs[i])) <= halfWidth) { s += values[j]; c++ }
            }
            if (c == 0) 0.0 else s / c
        }
    }

    /** Bornes de fréquence ; les cloches restent dans la bande utile (à partir de [peakingLowHz]). */
    private fun freqBounds(type: FilterType, peakingLowHz: Double = config.correctionLowHz): Pair<Double, Double> {
        val nyquistSafe = 0.45 * config.sampleRate
        val lo = config.correctionLowHz
        val hi = min(config.correctionHighHz, nyquistSafe)
        val pkHi = config.peakingMaxHz?.let { min(it, hi) } ?: hi
        return when (type) {
            FilterType.PEAKING -> max(lo, peakingLowHz).coerceAtMost(pkHi) to pkHi
            FilterType.LOW_SHELF -> max(lo, 20.0) to max(lo, 300.0).coerceAtMost(hi)
            FilterType.HIGH_SHELF -> min(2_000.0, hi) to min(16_000.0, hi)
        }
    }

    private fun clampFreq(type: FilterType, f: Double): Double {
        val (lo, hi) = freqBounds(type)
        return f.coerceIn(lo, hi)
    }

    /** Bornes de Q ; une cloche qui amplifie reste large. */
    private fun qBounds(type: FilterType, f: Double, gain: Double): Pair<Double, Double> = when (type) {
        FilterType.PEAKING -> config.minQ to (if (gain > 0) min(config.maxQAt(f), config.maxBoostQ) else config.maxQAt(f))
        else -> 0.5 to 1.0
    }

    private fun clamp(model: Model, type: FilterType, sign: Int, logF: Double, gain: Double, logQ: Double): EqFilter {
        val (fLo, fHi) = freqBounds(type, model.evalLowHz)
        val g = gain.coerceIn(if (sign > 0) 0.0 else config.maxCutDb, if (sign < 0) 0.0 else config.maxBoostDb)
        if (config.fixedShelves && type != FilterType.PEAKING) {
            val f0 = clampFreq(type, if (type == FilterType.LOW_SHELF) config.lowShelfHz else config.highShelfHz)
            return EqFilter(type, f0, g, config.shelfQ)
        }
        // Une cloche qui amplifie est centrée au-dessus de la rampe de la coupure basse.
        val fMin = if (type == FilterType.PEAKING && g > 0) max(fLo, model.boostMinHz).coerceAtMost(fHi) else fLo
        val f = exp(logF).coerceIn(fMin, fHi)
        val (qLo, qHi) = qBounds(type, f, g)
        return EqFilter(type, f, g, exp(logQ).coerceIn(qLo, qHi))
    }

    /** Levenberg–Marquardt avec jacobien numérique ; paramètres (ln f, gain, ln Q), bornés après chaque pas. */
    private fun optimize(model: Model, filters: MutableList<EqFilter>, signs: List<Int>, maxIterations: Int = 80) {
        val nP = filters.size * 3
        val nR = model.residualSize(filters.size)
        fun toParams(fs: List<EqFilter>) = DoubleArray(nP) { j ->
            val f = fs[j / 3]
            when (j % 3) { 0 -> ln(f.freqHz); 1 -> f.gainDb; else -> ln(f.q) }
        }
        fun toFilters(p: DoubleArray) = List(filters.size) { k ->
            clamp(model, filters[k].type, signs[k], p[3 * k], p[3 * k + 1], p[3 * k + 2])
        }

        var current = filters.toList()
        var params = toParams(current)
        var perFilter = current.map { model.filterDb(it) }
        var total = sum(perFilter, model.freqs.size)
        var residual = model.residual(current, total)
        var cost = residual.sumOf { it * it }
        var lambda = 1e-2

        repeat(maxIterations) {
            val jac = Array(nP) { DoubleArray(nR) }
            for (j in 0 until nP) {
                val h = if (j % 3 == 1) 1e-3 else 1e-4
                val p2 = params.copyOf()
                p2[j] += h
                val k = j / 3
                val fk = clamp(model, filters[k].type, signs[k], p2[3 * k], p2[3 * k + 1], p2[3 * k + 2])
                val rk = model.filterDb(fk)
                val old = perFilter[k]
                val resp2 = DoubleArray(total.size) { total[it] - old[it] + rk[it] }
                val r2 = model.residual(current.toMutableList().also { it[k] = fk }, resp2)
                for (i in 0 until nR) jac[j][i] = (r2[i] - residual[i]) / h
            }
            val a = Array(nP) { DoubleArray(nP) }
            val g = DoubleArray(nP)
            for (j in 0 until nP) {
                for (k in j until nP) {
                    var s = 0.0
                    for (i in 0 until nR) s += jac[j][i] * jac[k][i]
                    a[j][k] = s; a[k][j] = s
                }
                var s = 0.0
                for (i in 0 until nR) s += jac[j][i] * residual[i]
                g[j] = -s
            }
            var accepted = false
            while (!accepted && lambda < 1e8) {
                val damped = Array(nP) { j -> DoubleArray(nP) { k -> a[j][k] + if (j == k) lambda * a[j][j] + 1e-9 else 0.0 } }
                val step = solve(damped, g.copyOf())
                if (step == null) { lambda *= 10; continue }
                val trial = DoubleArray(nP) { params[it] + step[it] }
                val trialFilters = toFilters(trial)
                val trialPer = trialFilters.map { model.filterDb(it) }
                val trialTotal = sum(trialPer, model.freqs.size)
                val trialResidual = model.residual(trialFilters, trialTotal)
                val trialCost = trialResidual.sumOf { it * it }
                if (trialCost < cost) {
                    val improvement = (cost - trialCost) / max(cost, 1e-12)
                    current = trialFilters
                    perFilter = trialPer
                    total = trialTotal
                    params = toParams(trialFilters)
                    residual = trialResidual
                    cost = trialCost
                    lambda = max(lambda / 3, 1e-7)
                    accepted = true
                    if (improvement < 1e-6) { lambda = 1e9 }
                } else {
                    lambda *= 4
                }
            }
            if (!accepted || lambda >= 1e8) {
                filters.clear(); filters.addAll(current)
                return
            }
        }
        filters.clear(); filters.addAll(current)
    }

    private fun sum(parts: List<DoubleArray>, n: Int): DoubleArray {
        val out = DoubleArray(n)
        for (r in parts) for (i in 0 until n) out[i] += r[i]
        return out
    }

    /** Élimination de Gauss avec pivot partiel ; null si la matrice est singulière. */
    private fun solve(a: Array<DoubleArray>, b: DoubleArray): DoubleArray? {
        val n = b.size
        for (col in 0 until n) {
            var piv = col
            for (r in col + 1 until n) if (abs(a[r][col]) > abs(a[piv][col])) piv = r
            if (abs(a[piv][col]) < 1e-14) return null
            if (piv != col) {
                val tr = a[piv]; a[piv] = a[col]; a[col] = tr
                val tb = b[piv]; b[piv] = b[col]; b[col] = tb
            }
            for (r in col + 1 until n) {
                val factor = a[r][col] / a[col][col]
                if (factor == 0.0) continue
                for (c in col until n) a[r][c] -= factor * a[col][c]
                b[r] -= factor * b[col]
            }
        }
        val x = DoubleArray(n)
        for (r in n - 1 downTo 0) {
            var s = b[r]
            for (c in r + 1 until n) s -= a[r][c] * x[c]
            x[r] = s / a[r][r]
        }
        return x
    }

    private inner class Model(
        val freqs: DoubleArray,
        val desired: DoubleArray,
        val weights: DoubleArray,
        /** Points où la correction ne doit pas amplifier (sous la coupure basse). */
        val noBoost: BooleanArray,
        val evalLowHz: Double,
        /** Fréquence minimale du centre des cloches qui amplifient. */
        val boostMinHz: Double,
    ) {
        private val sqrtW = DoubleArray(weights.size) { sqrt(weights[it]) }

        // cos/sin de ω et 2ω sur la grille, calculés une fois (même calcul que BiquadCoefficients.magnitudeDb).
        private val cos1 = DoubleArray(freqs.size) { cos(2.0 * PI * freqs[it] / config.sampleRate) }
        private val sin1 = DoubleArray(freqs.size) { sin(2.0 * PI * freqs[it] / config.sampleRate) }
        private val cos2 = DoubleArray(freqs.size) { cos(4.0 * PI * freqs[it] / config.sampleRate) }
        private val sin2 = DoubleArray(freqs.size) { sin(4.0 * PI * freqs[it] / config.sampleRate) }

        /** Réponse d'un filtre sur la grille (dB). */
        fun filterDb(filter: EqFilter): DoubleArray {
            val c = filter.coefficients(config.sampleRate)
            return DoubleArray(freqs.size) { i ->
                val nr = c.b0 + c.b1 * cos1[i] + c.b2 * cos2[i]
                val ni = -(c.b1 * sin1[i] + c.b2 * sin2[i])
                val dr = 1 + c.a1 * cos1[i] + c.a2 * cos2[i]
                val di = -(c.a1 * sin1[i] + c.a2 * sin2[i])
                10.0 * log10((nr * nr + ni * ni) / (dr * dr + di * di))
            }
        }

        fun response(filters: List<EqFilter>): DoubleArray {
            val out = DoubleArray(freqs.size)
            for (f in filters) {
                val r = filterDb(f)
                for (i in out.indices) out[i] += r[i]
            }
            return out
        }

        fun residualSize(filterCount: Int) = freqs.size + filterCount + filterCount * (filterCount - 1) / 2

        /**
         * Écarts pondérés à la correction visée, puis un terme de régularisation par filtre.
         * Sous la coupure basse, toute amplification est pénalisée fortement ([NO_BOOST_WEIGHT]), comme
         * partout un cumul de boosts au-delà de [EqDesignConfig.maxBoostDb].
         */
        fun residual(filters: List<EqFilter>): DoubleArray = residual(filters, response(filters))

        /** Comme [residual], la réponse totale [resp] des filtres étant déjà connue. */
        fun residual(filters: List<EqFilter>, resp: DoubleArray): DoubleArray {
            val r = DoubleArray(residualSize(filters.size))
            for (i in resp.indices) {
                val d = desired[i] - resp[i]
                val forbidden = (noBoost[i] && resp[i] > 0.0) || resp[i] > config.maxBoostDb
                r[i] = if (forbidden) SQRT_NO_BOOST * d else sqrtW[i] * d
            }
            for ((k, f) in filters.withIndex()) {
                // Coût ≈ pénalité × |gain| (adouci près de 0) : linéaire, il n'avantage pas le partage
                // d'une correction entre plusieurs filtres identiques.
                val pen = if (f.gainDb > 0) config.boostPenalty else config.cutPenalty
                r[freqs.size + k] = sqrt(pen * sqrt(f.gainDb * f.gainDb + PENALTY_SOFTENING_DB2))
            }
            // Filtres de signes opposés proches (moins d'une demi-octave environ) : ils se combattent.
            // Coût ∝ le plus petit des deux gains × recouvrement ; l'optimisation l'écarte ou l'annule.
            var p = freqs.size + filters.size
            for (a in filters.indices) for (b in a + 1 until filters.size) {
                val ga = filters[a].gainDb
                val gb = filters[b].gainDb
                if (ga * gb < 0) {
                    val oct = log2(filters[a].freqHz / filters[b].freqHz) / FIGHT_WIDTH_OCTAVES
                    r[p] = sqrt(config.fightPenalty * min(abs(ga), abs(gb)) * exp(-oct * oct))
                }
                p++
            }
            return r
        }

        fun cost(filters: List<EqFilter>): Double = residual(filters).sumOf { it * it }

        fun maxBoostBelow(filters: List<EqFilter>): Double {
            val resp = response(filters)
            var m = 0.0
            for (i in resp.indices) if (noBoost[i]) m = max(m, resp[i])
            return m
        }
    }

    private companion object {
        const val NO_BOOST_WEIGHT = 30.0
        const val FIGHT_WIDTH_OCTAVES = 0.5
        /** Amplification tolérée sous la coupure basse (dB) : arrondis seulement. */
        const val NO_BOOST_TOLERANCE_DB = 0.05
        const val PENALTY_SOFTENING_DB2 = 0.25
        val SQRT_NO_BOOST = sqrt(NO_BOOST_WEIGHT)
    }
}
