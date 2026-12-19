// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Traduction d'un profil paramétrique en bandes de pré-EQ DynamicsProcessing, avec un modèle de la
 * réponse réellement obtenue.
 *
 * ## Comment AOSP applique les bandes (frameworks/av, libeffects/dynamicsproc, lu le 19/12/2026)
 * - `DPFrequency` (seule implémentation, quelle que soit la variante) travaille par FFT avec
 *   recouvrement : bloc de N échantillons, saut N/2, fenêtre d'analyse ET de synthèse = racine d'une
 *   Hann symétrique (`fill_window(RDSP_WINDOW_HANNING_FLAT_TOP, N, N/2)` puis `sqrt`, soit
 *   sin(πn/(N−1))).
 * - N = puissance de 2 immédiatement supérieure à `preferredFrameDuration × fs / 1000`
 *   (`DP_configureVariant`, et `DynamicsProcessingContext` côté AIDL), borné à 8..16384.
 *   La durée par défaut de l'API Java est 10 ms, soit N = 512 à 48 kHz : 94 Hz par case, inutilisable
 *   dans le grave. On impose donc [frameDurationMs] (N = 8192 par défaut : 5,86 Hz par case à 48 kHz).
 * - Chaque bande b couvre les cases [fin de la bande précédente + 1 .. ⌊0,5 + fc·N/fs⌋] et y applique
 *   un facteur CONSTANT 10^(gain/20) × gain d'entrée (`ChannelBuffer::computeBinStartStop`,
 *   `updateParameters`). Aucune interpolation entre bandes. Les cases au-delà de la dernière bande
 *   gardent leur valeur initiale 1,0 (sans le gain d'entrée !) : la dernière bande doit monter
 *   jusqu'à fs/2. La case de Nyquist n'est jamais multipliée.
 * - Le spectre est multiplié par ces facteurs réels (phase nulle), puis FFT inverse réelle, fenêtre
 *   de synthèse et addition-recouvrement. Latence ≈ N échantillons (≈ 170 ms pour N = 8192 à 48 kHz).
 *
 * ## Modèle de réponse
 * Pour une sinusoïde stationnaire de pulsation ω, la composante de sortie à ω (moyenne sur les blocs)
 * vaut exactement H(ω) = Σ_k G_k |W(ω − 2πk/N)|² / (R·N), où W est la transformée de la fenêtre et
 * G_k le facteur de la case k (images négatives comprises). Le noyau |W|² (fenêtre sinus) est positif,
 * de largeur ≈ ±1,5 case : la réponse réalisée est l'escalier des gains, adouci sur environ une case.
 * Le noyau est tronqué à ±[KERNEL_HALF_WIDTH] cases et normalisé (gain unité exact si tous les G = 1).
 * Les composantes parasites (repliement temporel, modulation au rythme des blocs) sont ignorées :
 * elles restent faibles tant que les gains varient doucement d'une case à l'autre.
 *
 * ## Incertitudes (à vérifier sur le téléphone)
 * - Fréquence d'échantillonnage réelle du mélangeur de sortie (48 kHz supposée ; en A2DP 44,1 kHz
 *   est possible : les cases font alors 5,38 Hz et les bords de bandes se décalent d'environ 9 %).
 * - Le constructeur du téléphone peut avoir remplacé l'effet AOSP par sa propre implémentation.
 * - Le modèle décrit la réponse en régime établi ; une mesure par sweep la retrouve à la résolution près.
 *
 * ## Placement des bandes
 * Un nombre FIXE de bandes ([bandCount]) pour que l'effet soit mis à jour en place sans être recréé.
 * Partition initiale fine : une case par segment jusqu'à 500 Hz, puis 1/48 d'octave. On fusionne
 * ensuite les segments voisins qui coûtent le moins à réunir (critère de Ward, pondéré par la largeur
 * logarithmique), jusqu'à [bandCount] : les bandes se concentrent là où la correction varie. Les gains
 * sont enfin optimisés (Gauss–Newton amorti, en dB) pour que la réponse modélisée colle au profil sur
 * une grille 1/48 d'octave, avec un poids fort de 35 Hz à 6 kHz.
 */
class DynamicsProcessingMapper(
    val sampleRate: Int = 48_000,
    val fftSize: Int = DEFAULT_FFT_SIZE,
    val bandCount: Int = DEFAULT_BAND_COUNT,
) : AndroidEqMapper {

    init {
        require(fftSize in 64..16_384 && fftSize and (fftSize - 1) == 0) { "taille de FFT invalide : $fftSize" }
        require(bandCount in 4..128) { "nombre de bandes invalide : $bandCount" }
        require(sampleRate >= 8_000)
    }

    private val half = fftSize / 2
    private val binHz = sampleRate.toDouble() / fftSize

    /** Durée de bloc à donner à `DynamicsProcessing.Config.Builder.setPreferredFrameDuration`. */
    val frameDurationMs: Float get() = frameDurationMsFor(fftSize)

    /** Latence ajoutée par l'effet (ms), environ un bloc. */
    val latencyMs: Double get() = 1000.0 * fftSize / sampleRate

    // ---------------------------------------------------------------- noyau de la FFT à recouvrement

    /** |W(δ)|² à une constante près, δ en cases, pour la fenêtre sin(πn/(N−1)). */
    private fun kernelRaw(dBins: Double): Double {
        val n = fftSize.toDouble()
        val a = PI / (n - 1)
        val delta = 2.0 * PI * dBins / n
        val s = dirichlet(a - delta) + dirichlet(a + delta)
        return s * s
    }

    private fun dirichlet(phi: Double): Double {
        val den = sin(phi / 2)
        return if (abs(den) < 1e-12) fftSize.toDouble() else sin(fftSize * phi / 2) / den
    }

    /** Noyau à une fréquence : cases (repliées dans 0..N/2) et poids normalisés. */
    private class Kernel(val bins: IntArray, val weights: DoubleArray)

    private fun foldBin(k: Int): Int {
        var p = Math.floorMod(k, fftSize)
        if (p > half) p = fftSize - p
        return p
    }

    private fun kernelAt(f: Double): Kernel {
        val c = f / binHz
        val k0 = c.roundToInt()
        val m = KERNEL_HALF_WIDTH
        val bins = IntArray(2 * m + 1)
        val w = DoubleArray(2 * m + 1)
        var sum = 0.0
        for (j in 0..2 * m) {
            val k = k0 - m + j
            bins[j] = foldBin(k)
            w[j] = kernelRaw(c - k)
            sum += w[j]
        }
        for (j in w.indices) w[j] /= sum
        return Kernel(bins, w)
    }

    // ---------------------------------------------------------------- règle AOSP bandes → cases

    /** Facteurs linéaires par case (0..N/2), comme `DPFrequency::updateParameters`. */
    private fun binFactors(settings: DpEqSettings): DoubleArray {
        val inputGain = dbToLin(settings.inputGainDb.toDouble())
        val factors = DoubleArray(half + 1) { 1.0 }
        var next = 0
        for (b in settings.bands) {
            val stop = floor(0.5 + b.cutoffHz.toDouble() * fftSize / sampleRate).toInt()
            val g = dbToLin(b.gainDb.toDouble()) * inputGain
            var k = next
            while (k <= stop && k < half) { factors[k] = g; k++ }
            next = stop + 1
        }
        // Case de Nyquist jamais multipliée.
        factors[half] = 1.0
        return factors
    }

    override fun realizedDb(settings: DpEqSettings, freqsHz: DoubleArray): DoubleArray {
        val factors = binFactors(settings)
        return DoubleArray(freqsHz.size) { i ->
            val f = freqsHz[i].coerceIn(0.0, sampleRate / 2.0)
            val k = kernelAt(f)
            var h = 0.0
            for (j in k.bins.indices) h += k.weights[j] * factors[k.bins[j]]
            linToDb(h)
        }
    }

    // ---------------------------------------------------------------- grilles mises en cache

    /** Grille d'ajustement : 1/48 d'octave de 10 Hz à min(20 kHz, 0,45·fs). */
    private val grid: DoubleArray = LogGrid.create(10.0, min(20_000.0, 0.45 * sampleRate), 48)
    private val gridWeight = DoubleArray(grid.size) { if (grid[it] in 35.0..6_000.0) 1.0 else 0.2 }
    private val gridKernels: Array<Kernel> = Array(grid.size) { kernelAt(grid[it]) }

    /** Noyaux pour la recherche du maximum : centre de case et milieu entre deux cases. */
    private val kernelOnBin: DoubleArray
    private val kernelMidBin: DoubleArray
    init {
        val m = KERNEL_HALF_WIDTH
        kernelOnBin = DoubleArray(2 * m + 1) { kernelRaw((m - it).toDouble()) }.also { normalizeInPlace(it) }
        kernelMidBin = DoubleArray(2 * m + 1) { kernelRaw(m - it + 0.5) }.also { normalizeInPlace(it) }
    }

    /** Maximum (dB) de la réponse réalisée, sur toutes les cases et demi-cases jusqu'à 20 kHz. */
    private fun maxRealizedDb(factors: DoubleArray): Double {
        val m = KERNEL_HALF_WIDTH
        val top = min(half - 1, floor(20_000.0 / binHz).toInt())
        var best = 0.0
        for (k0 in 1..top) {
            var h0 = 0.0
            var h1 = 0.0
            for (j in 0..2 * m) {
                val k = k0 - m + j
                h0 += kernelOnBin[j] * factors[foldBin(k)]
                // Milieu entre k0 et k0 + 1 : décalage de +0,5 case.
                h1 += kernelMidBin[j] * factors[foldBin(k + 1)]
            }
            best = max(best, max(h0, h1))
        }
        return linToDb(best)
    }

    // ---------------------------------------------------------------- traduction

    /** Réglages neutres (tous les gains à 0 dB), avec le placement de bandes par défaut. */
    fun neutral(): DpEqSettings {
        // Cases bornes réparties en log de 20 Hz à fs/2, une case au minimum par bande.
        val stops = IntArray(bandCount)
        val lo = max(1.0, 20.0 / binHz)
        var prev = -1
        for (b in 0 until bandCount - 1) {
            val s = floor(lo * (half / lo).pow((b + 1.0) / bandCount)).toInt()
            stops[b] = max(s, prev + 1)
            prev = stops[b]
        }
        stops[bandCount - 1] = half
        return DpEqSettings(0f, stops.map { DpBand(cutoffFor(it), 0f) })
    }

    override fun map(profile: EqProfile, intensity: Double): DpEqSettings {
        val p = profile.withIntensity(intensity.coerceIn(0.0, 1.0))
        val target = p.filtersResponseDb(grid)
        if (p.filters.all { abs(it.gainDb) < 1e-9 }) {
            return neutral().copy(inputGainDb = min(0.0, p.preampDb).toFloat())
        }
        val stops = placeBands(p)
        val gains = fitGains(stops, target, p)
        val bands = stops.indices.map { DpBand(cutoffFor(stops[it]), gains[it].toFloat()) }
        val bandsOnly = DpEqSettings(0f, bands)
        val peak = maxRealizedDb(binFactors(bandsOnly))
        // Marge de 0,05 dB : le maximum est cherché aux cases et demi-cases seulement.
        val headroom = if (peak <= 0.0) 0.0 else -ceil((peak + 0.05) * 10.0) / 10.0
        val input = minOf(0.0, p.preampDb, headroom)
        return DpEqSettings(input.toFloat(), bands)
    }

    /** Écart rms (dB) entre la réponse réalisée des bandes (sans gain d'entrée) et celle des filtres du profil. */
    fun fitErrorDb(profile: EqProfile, settings: DpEqSettings, loHz: Double = 40.0, hiHz: Double = 5_000.0): Double {
        val freqs = grid.filter { it in loHz..hiHz }.toDoubleArray()
        val real = realizedDb(settings.copy(inputGainDb = 0f), freqs)
        val want = profile.filtersResponseDb(freqs)
        return sqrt(freqs.indices.sumOf { (real[it] - want[it]).pow(2) } / freqs.size)
    }

    /** Fréquence de coupure qui tombe sur la case [stop] (marge d'un quart de case contre les arrondis). */
    private fun cutoffFor(stop: Int): Float =
        if (stop >= half) (sampleRate / 2.0).toFloat() else ((stop + 0.25) * binHz).toFloat()

    /** Placement : partition fine puis fusions de Ward jusqu'à [bandCount] segments. Renvoie la dernière case de chaque bande. */
    private fun placeBands(p: EqProfile): IntArray {
        val segStop = ArrayList<Int>()
        val segW = ArrayList<Double>()
        val segV = ArrayList<Double>()
        val perBinTop = min(half - 1, floor(500.0 / binHz).toInt())
        for (k in 0..perBinTop) {
            val kk = max(k, 1).toDouble()
            val f = k * binHz
            segStop += k
            segW += ln((kk + 0.5) / (kk - 0.5)) * importance(f)
            segV += p.filtersResponseDb(max(f, 1.0))
        }
        var k = perBinTop + 1
        while (k <= half) {
            val group = floor(48.0 * log2(k * binHz / 500.0)).toInt()
            var e = k
            while (e + 1 <= half && floor(48.0 * log2((e + 1) * binHz / 500.0)).toInt() == group) e++
            val fLo = (k - 0.5) * binHz
            val fHi = (e + 0.5) * binHz
            val fc = sqrt(fLo * fHi).coerceAtMost(0.49 * p.sampleRate)
            segStop += e
            segW += ln(fHi / fLo) * importance(fc)
            segV += p.filtersResponseDb(fc)
            k = e + 1
        }
        // Fusions de Ward : on réunit à chaque pas les deux voisins dont la fusion ajoute le moins d'erreur.
        while (segStop.size > bandCount) {
            var best = 0
            var bestCost = Double.MAX_VALUE
            for (i in 0 until segStop.size - 1) {
                val w1 = segW[i]; val w2 = segW[i + 1]
                val d = segV[i] - segV[i + 1]
                val cost = w1 * w2 / (w1 + w2) * d * d
                if (cost < bestCost) { bestCost = cost; best = i }
            }
            val w = segW[best] + segW[best + 1]
            segV[best] = (segW[best] * segV[best] + segW[best + 1] * segV[best + 1]) / w
            segW[best] = w
            segStop[best] = segStop[best + 1]
            segStop.removeAt(best + 1); segW.removeAt(best + 1); segV.removeAt(best + 1)
        }
        return segStop.toIntArray()
    }

    /** Importance d'une fréquence pour le placement : la bande corrigée compte, le reste beaucoup moins. */
    private fun importance(f: Double) = if (f in 35.0..6_000.0) 1.0 else 0.05

    /** Gauss–Newton amorti (Levenberg–Marquardt) sur les gains des bandes, en dB. */
    private fun fitGains(stops: IntArray, target: DoubleArray, p: EqProfile): DoubleArray {
        val nb = stops.size
        // Case → bande.
        val bandOf = IntArray(half + 1) { -1 }
        var start = 0
        for (b in 0 until nb) {
            for (k in start..min(stops[b], half - 1)) bandOf[k] = b
            start = stops[b] + 1
        }
        // Valeur de départ : réponse du profil au centre de chaque bande.
        val x = DoubleArray(nb)
        start = 0
        val reg = DoubleArray(nb)
        for (b in 0 until nb) {
            val fLo = max(start * binHz, 1.0)
            val fHi = max(stops[b] * binHz, fLo)
            x[b] = p.filtersResponseDb(sqrt(fLo * fHi).coerceAtMost(0.49 * p.sampleRate))
            // Bandes hors de la zone utile (sous 25 Hz, au-dessus de 10 kHz) : peu contraintes par la grille,
            // on les retient près du profil pour éviter des gains aberrants qui coûteraient de la marge.
            val centre = sqrt(fLo * fHi)
            reg[b] = if (centre < 25.0 || centre > 10_000.0) 0.05 else REGULARIZATION
            start = stops[b] + 1
        }
        val x0 = x.copyOf()

        // Noyaux de la grille regroupés par bande (la case de Nyquist, fixe, est à part).
        val nG = grid.size
        val gBands = arrayOfNulls<IntArray>(nG)
        val gW = arrayOfNulls<DoubleArray>(nG)
        val gFixed = DoubleArray(nG)
        for (i in 0 until nG) {
            val kern = gridKernels[i]
            val acc = LinkedHashMap<Int, Double>()
            for (j in kern.bins.indices) {
                val b = bandOf[kern.bins[j]]
                if (b < 0) gFixed[i] += kern.weights[j] else acc[b] = (acc[b] ?: 0.0) + kern.weights[j]
            }
            gBands[i] = acc.keys.toIntArray()
            gW[i] = acc.values.toDoubleArray()
        }
        val sw = DoubleArray(nG) { sqrt(gridWeight[it]) }


        fun evaluate(xs: DoubleArray, h: DoubleArray): Double {
            var cost = 0.0
            for (i in 0 until nG) {
                var s = gFixed[i]
                val bs = gBands[i]!!; val ws = gW[i]!!
                for (j in bs.indices) s += ws[j] * dbToLin(xs[bs[j]])
                h[i] = s
                val r = sw[i] * (linToDb(s) - target[i])
                cost += r * r
            }
            for (b in 0 until nb) { val d = xs[b] - x0[b]; cost += reg[b] * d * d }
            return cost
        }

        val h = DoubleArray(nG)
        var cost = evaluate(x, h)
        var lambda = 1e-3
        val a = Array(nb) { DoubleArray(nb) }
        val g = DoubleArray(nb)
        val trialH = DoubleArray(nG)
        repeat(MAX_ITERATIONS) {
            for (row in a) row.fill(0.0)
            g.fill(0.0)
            for (i in 0 until nG) {
                val bs = gBands[i]!!; val ws = gW[i]!!
                val r = sw[i] * (linToDb(h[i]) - target[i])
                // d(dB)/dx_b = K_ib · g_b / H_i
                val jac = DoubleArray(bs.size) { sw[i] * ws[it] * dbToLin(x[bs[it]]) / h[i] }
                for (u in bs.indices) {
                    g[bs[u]] -= jac[u] * r
                    for (v in bs.indices) a[bs[u]][bs[v]] += jac[u] * jac[v]
                }
            }
            for (b in 0 until nb) { a[b][b] += reg[b]; g[b] -= reg[b] * (x[b] - x0[b]) }
            var accepted = false
            while (!accepted && lambda < 1e6) {
                val damped = Array(nb) { r -> DoubleArray(nb) { c -> a[r][c] + if (r == c) lambda * (a[r][r] + 1e-6) else 0.0 } }
                val step = solve(damped, g.copyOf())
                if (step == null) { lambda *= 10; continue }
                val trial = DoubleArray(nb) { (x[it] + step[it]).coerceIn(MIN_GAIN_DB, MAX_GAIN_DB) }
                val trialCost = evaluate(trial, trialH)
                if (trialCost < cost) {
                    val gain = (cost - trialCost) / max(cost, 1e-12)
                    System.arraycopy(trial, 0, x, 0, nb)
                    System.arraycopy(trialH, 0, h, 0, nG)
                    cost = trialCost
                    lambda = max(lambda / 4, 1e-7)
                    accepted = true
                    if (gain < 1e-5) return x
                } else {
                    lambda *= 8
                }
            }
            if (!accepted) return x
        }
        return x
    }

    companion object {
        const val DEFAULT_FFT_SIZE = 8_192
        const val DEFAULT_BAND_COUNT = 64
        const val KERNEL_HALF_WIDTH = 8
        private const val MAX_ITERATIONS = 25
        private const val REGULARIZATION = 1e-4
        private const val MIN_GAIN_DB = -40.0
        private const val MAX_GAIN_DB = 24.0

        /**
         * Durée de bloc (ms) qui donne une FFT de [fftSize] points à 44,1 et à 48 kHz : AOSP prend la
         * puissance de 2 supérieure à durée × fs / 1000. 0,9 × N / 48 kHz convient aux deux.
         */
        fun frameDurationMsFor(fftSize: Int): Float = (0.9 * fftSize * 1000.0 / 48_000.0).toFloat()

        /**
         * Taille de FFT qu'AOSP retient pour une durée de bloc [frameDurationMs] à [sampleRate] :
         * puissance de 2 supérieure ou égale à durée × fs / 1000, bornée à 8..16384.
         * Avec la durée de l'effet (153,6 ms) : 8192 à 44,1 et 48 kHz, 16384 à 88,2 et 96 kHz
         * (LDAC sans déchargement matériel), 16384 (borne) à 176,4 et 192 kHz.
         */
        fun fftSizeAt(sampleRate: Int, frameDurationMs: Float = frameDurationMsFor(DEFAULT_FFT_SIZE)): Int {
            val target = (frameDurationMs.toDouble() * sampleRate / 1000.0).toInt()
            var n = 8
            while (n < target && n < 16_384) n *= 2
            return n
        }

        /**
         * Traduction pour une sortie dont le mélangeur tourne à [sampleRate], avec la taille de FFT que
         * l'effet (créé avec [frameDurationMsFor] de [DEFAULT_FFT_SIZE]) aura réellement à cette fréquence.
         */
        fun forOutput(sampleRate: Int): DynamicsProcessingMapper =
            DynamicsProcessingMapper(sampleRate = sampleRate, fftSize = fftSizeAt(sampleRate))

        private fun dbToLin(db: Double) = 10.0.pow(db / 20.0)
        private fun linToDb(v: Double) = 20.0 * log10(max(v, 1e-12))
        private fun normalizeInPlace(v: DoubleArray) { val s = v.sum(); for (i in v.indices) v[i] /= s }

        /** Élimination de Gauss avec pivot partiel ; null si singulière. */
        private fun solve(a: Array<DoubleArray>, b: DoubleArray): DoubleArray? {
            val n = b.size
            for (col in 0 until n) {
                var piv = col
                for (r in col + 1 until n) if (abs(a[r][col]) > abs(a[piv][col])) piv = r
                if (abs(a[piv][col]) < 1e-14) return null
                if (piv != col) {
                    val t = a[piv]; a[piv] = a[col]; a[col] = t
                    val tb = b[piv]; b[piv] = b[col]; b[col] = tb
                }
                for (r in col + 1 until n) {
                    val factor = a[r][col] / a[col][col]
                    if (factor == 0.0) continue
                    for (c in col until n) a[r][c] -= factor * a[col][c]
                    b[r] -= factor * b[col]
                }
            }
            val out = DoubleArray(n)
            for (r in n - 1 downTo 0) {
                var s = b[r]
                for (c in r + 1 until n) s -= a[r][c] * out[c]
                out[r] = s / a[r][r]
            }
            return out
        }
    }
}
