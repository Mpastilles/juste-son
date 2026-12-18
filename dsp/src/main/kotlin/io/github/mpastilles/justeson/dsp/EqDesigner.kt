// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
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
) {
    init {
        require(maxCutDb < 0 && maxBoostDb >= 0)
        require(minQ > 0 && maxQ >= minQ && maxQBroad >= minQ)
        require(correctionLowHz > 0 && correctionHighHz > correctionLowHz)
        require(correctionHighHz < sampleRate / 2.0)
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
    /** Écart quadratique moyen à la cible dans la bande corrigée, avant et après (dB). */
    val rmsErrorBeforeDb: Double,
    val rmsErrorAfterDb: Double,
)

/**
 * Calcul de l'EQ correctif : placement glouton des filtres sur les plus grands écarts,
 * puis optimisation par moindres carrés (Levenberg–Marquardt) sur la grille logarithmique.
 * On coupe les bosses plutôt que de remplir les creux.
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
        val m = measured.normalized()
        val t = target.resample(freqs).normalized()
        val cutoff = detectLowCutoff(m)

        val e = DoubleArray(freqs.size) { t.db[it] - m.db[it] }
        val eBroad = Smoothing.dbAverage(freqs, e, 1.0)
        val desired = DoubleArray(freqs.size)
        val weights = DoubleArray(freqs.size)
        for (i in freqs.indices) {
            val f = freqs[i]
            when {
                f < config.correctionLowHz || f > config.correctionHighHz -> { desired[i] = 0.0; weights[i] = 0.05 }
                stdDevDb != null && stdDevDb[i] > config.stdDevLimitDb -> { desired[i] = 0.0; weights[i] = 0.3 }
                e[i] > 0.0 -> {
                    // Pas de boost sous la coupure basse, ni sur un creux étroit : on suit seulement la tendance large.
                    val boostAllowed = cutoff == null || f >= cutoff
                    desired[i] = if (boostAllowed) minOf(e[i], max(eBroad[i], 0.0), config.maxBoostDb) else 0.0
                    weights[i] = 1.0
                }
                else -> { desired[i] = max(e[i], config.maxCutDb); weights[i] = 1.0 }
            }
        }

        val model = Model(freqs, desired, weights)
        val filters = mutableListOf<EqFilter>()
        if (config.useShelves) {
            filters += EqFilter(FilterType.LOW_SHELF, clampFreq(FilterType.LOW_SHELF, 105.0), 0.0, 0.7)
            if (config.correctionHighHz > 2_000.0) {
                filters += EqFilter(FilterType.HIGH_SHELF, clampFreq(FilterType.HIGH_SHELF, 8_000.0), 0.0, 0.7)
            }
            optimize(model, filters)
        }

        var peaking = 0
        while (peaking < config.maxPeakingFilters) {
            val current = model.response(filters)
            var best = -1
            var bestAbs = 0.0
            for (i in freqs.indices) {
                if (weights[i] < 1.0) continue
                val r = abs(desired[i] - current[i])
                if (r > bestAbs) { bestAbs = r; best = i }
            }
            if (best < 0 || bestAbs < config.toleranceDb) break
            val r0 = desired[best] - current[best]
            var lo = best
            while (lo > 0 && sameLobe(desired[lo - 1] - current[lo - 1], r0)) lo--
            var hi = best
            while (hi < freqs.size - 1 && sameLobe(desired[hi + 1] - current[hi + 1], r0)) hi++
            val f0 = freqs[best]
            val bw = freqs[hi] - freqs[lo]
            val q = if (bw <= 0.0) config.maxQAt(f0) else (f0 / bw).coerceIn(config.minQ, config.maxQAt(f0))
            filters += EqFilter(
                FilterType.PEAKING,
                clampFreq(FilterType.PEAKING, f0),
                r0.coerceIn(config.maxCutDb, config.maxBoostDb),
                q,
            )
            peaking++
            optimize(model, filters)
        }

        val kept = filters.filter { abs(it.gainDb) >= 0.1 }
            .sortedWith(compareBy({ it.type.ordinal != FilterType.LOW_SHELF.ordinal }, { it.type == FilterType.HIGH_SHELF }, { it.freqHz }))
        val finalResponse = model.response(kept)
        val maxGain = finalResponse.maxOrNull() ?: 0.0
        val preamp = -ceil(max(maxGain, 0.0) * 10.0) / 10.0
        val profile = EqProfile(preamp, kept, config.sampleRate)

        return EqDesignResult(
            profile = profile,
            desiredDb = desired,
            weights = weights,
            lowCutoffHz = cutoff,
            rmsErrorBeforeDb = rmsInBand(freqs, weights) { e[it] },
            rmsErrorAfterDb = rmsInBand(freqs, weights) { e[it] - finalResponse[it] },
        )
    }

    /** Point −[EqDesignConfig.lowCutoffDropDb] dB : en descendant depuis 200 Hz, première fréquence sous le seuil. */
    fun detectLowCutoff(normalized: FrequencyResponse): Double? {
        val f = normalized.freqs
        var i = f.indexOfLast { it <= 200.0 }
        while (i >= 0) {
            if (normalized.db[i] < -config.lowCutoffDropDb) return f[i]
            i--
        }
        return null
    }

    private fun sameLobe(r: Double, r0: Double) = r * r0 > 0 && abs(r) > abs(r0) / 2

    private fun rmsInBand(freqs: DoubleArray, weights: DoubleArray, err: (Int) -> Double): Double {
        var s = 0.0
        var c = 0
        for (i in freqs.indices) if (weights[i] >= 1.0) { val v = err(i); s += v * v; c++ }
        return if (c == 0) 0.0 else sqrt(s / c)
    }

    private fun freqBounds(type: FilterType): Pair<Double, Double> {
        val nyquistSafe = 0.45 * config.sampleRate
        val lo = config.correctionLowHz
        val hi = min(config.correctionHighHz, nyquistSafe)
        return when (type) {
            FilterType.PEAKING -> lo to hi
            FilterType.LOW_SHELF -> max(lo, 20.0) to max(lo, 300.0).coerceAtMost(hi)
            FilterType.HIGH_SHELF -> min(2_000.0, hi) to min(16_000.0, hi)
        }
    }

    private fun clampFreq(type: FilterType, f: Double): Double {
        val (lo, hi) = freqBounds(type)
        return f.coerceIn(lo, hi)
    }

    private fun qBounds(type: FilterType, f: Double): Pair<Double, Double> = when (type) {
        FilterType.PEAKING -> config.minQ to config.maxQAt(f)
        else -> 0.5 to 1.0
    }

    private fun clamp(type: FilterType, logF: Double, gain: Double, logQ: Double): EqFilter {
        val (fLo, fHi) = freqBounds(type)
        val f = exp(logF).coerceIn(fLo, fHi)
        val (qLo, qHi) = qBounds(type, f)
        return EqFilter(type, f, gain.coerceIn(config.maxCutDb, config.maxBoostDb), exp(logQ).coerceIn(qLo, qHi))
    }

    /** Levenberg–Marquardt avec jacobien numérique ; paramètres (ln f, gain, ln Q), bornés après chaque pas. */
    private fun optimize(model: Model, filters: MutableList<EqFilter>, maxIterations: Int = 80) {
        val nP = filters.size * 3
        val nR = model.freqs.size
        fun toParams(fs: List<EqFilter>) = DoubleArray(nP) { j ->
            val f = fs[j / 3]
            when (j % 3) { 0 -> ln(f.freqHz); 1 -> f.gainDb; else -> ln(f.q) }
        }
        fun toFilters(p: DoubleArray) = List(filters.size) { k ->
            clamp(filters[k].type, p[3 * k], p[3 * k + 1], p[3 * k + 2])
        }

        var current = filters.toList()
        var params = toParams(current)
        var residual = model.residual(current)
        var cost = residual.sumOf { it * it }
        var lambda = 1e-2

        repeat(maxIterations) {
            val jac = Array(nP) { DoubleArray(nR) }
            for (j in 0 until nP) {
                val h = if (j % 3 == 1) 1e-3 else 1e-4
                val p2 = params.copyOf()
                p2[j] += h
                val r2 = model.residual(toFilters(p2))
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
                val trialResidual = model.residual(trialFilters)
                val trialCost = trialResidual.sumOf { it * it }
                if (trialCost < cost) {
                    val improvement = (cost - trialCost) / max(cost, 1e-12)
                    current = trialFilters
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

    private inner class Model(val freqs: DoubleArray, val desired: DoubleArray, val weights: DoubleArray) {
        private val sqrtW = DoubleArray(weights.size) { sqrt(weights[it]) }

        fun response(filters: List<EqFilter>): DoubleArray {
            val out = DoubleArray(freqs.size)
            for (f in filters) {
                val c = f.coefficients(config.sampleRate)
                for (i in freqs.indices) out[i] += c.magnitudeDb(freqs[i], config.sampleRate)
            }
            return out
        }

        fun residual(filters: List<EqFilter>): DoubleArray {
            val r = response(filters)
            for (i in r.indices) r[i] = sqrtW[i] * (desired[i] - r[i])
            return r
        }
    }
}
