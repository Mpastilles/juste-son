// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Raisons de refaire un point (mêmes noms que PointIssue côté app). */
enum class PointProblem { CLIPPING, LOW_SNR, SWEEPS_MISMATCH, GAIN_MOVED, NO_SIGNAL }

/**
 * Ce qu'il faut pour écrire le message d'un point : les problèmes et les chiffres cités. [mismatchDb] et
 * [mismatchAtHz] : l'écart entre sweeps montré (cœur de bande s'il échoue, sinon ailleurs) ; [noiseChangeDb] :
 * bruit après − avant ; [snrAtHz] NaN si inconnue.
 */
data class PointMessageArgs(
    val problems: List<PointProblem>,
    val peakDbfs: Double,
    val snrDb: Double,
    val snrAtHz: Double,
    val minSnrDb: Double,
    val mismatchDb: Double,
    val mismatchAtHz: Double,
    val noiseChangeDb: Double,
)

/**
 * Seuils des contrôles d'un point (US-04 CA2). Justification :
 * - [maxPeakDbfs] −3 dBFS : marge de capture de la spec ; au-delà, un écrêtage du micro ou du
 *   convertisseur est probable sur les crêtes.
 * - [minSnrDb] 20 dB, RSB PAR FRÉQUENCE après déconvolution (et non plus 40 dB en large bande sur le
 *   signal brut, critère mal posé : la déconvolution d'un sweep de 6 s rejette l'essentiel du bruit,
 *   et un bruit grave ou aigu hors de la bande utile faisait échouer des mesures justes). Le bruit
 *   de fond mesuré avant et après les sweeps (le plus fort des deux) est passé dans le même filtre
 *   inverse et la même fenêtre que la réponse : on compare donc la réponse au bruit qu'elle contient
 *   réellement, fréquence par fréquence, après lissage 1/6 d'octave. À 20 dB, le bruit vaut 0,1 fois
 *   la réponse en amplitude : erreur ≤ 0,8 dB sur une raie isolée dans le pire cas, 0,6 dB efficaces,
 *   et < 0,4 dB après le lissage 1/6 d'octave (au moins 3 raies indépendantes de 2 Hz dès 40 Hz avec
 *   la fenêtre de 500 ms) et la moyenne de 2 sweeps. Exigé sur [snrCoreLoHz]–[snrCoreHiHz] (100 Hz–5 kHz),
 *   cœur de la bande de correction. Entre 40 et 100 Hz (souvent sous la coupure de l'enceinte) et
 *   au-dessus de 5 kHz (hors correction, micro non calibré), un RSB plus faible ne fait pas échouer
 *   le point : la bande fiable ([PointAnalysis.reliableLowHz]–[PointAnalysis.reliableHighHz]) est
 *   exposée, transmise avec le résultat du point, et le calcul de l'EQ limite sa bande corrigée à
 *   l'intersection des bandes fiables de tous les points utilisés ([ReliableBand]).
 *   Le RSB rapporté ([PointAnalysis.snrDb]) est le MINIMUM sur 100 Hz–5 kHz, pas la médiane : la
 *   médiane serait confortable même si une octave entière était noyée dans le bruit, alors que la
 *   correction a besoin de toutes les fréquences de la bande. Le lissage 1/6 d'octave évite qu'une
 *   raie isolée (creux de pièce étroit) décide seule.
 * - [maxMismatchDb] 1 dB entre les sweeps d'un point, contrôlé À LA RÉSOLUTION ET SUR LA BANDE QUE
 *   LA CORRECTION UTILISE RÉELLEMENT : courbes lissées comme pour le calcul de l'EQ
 *   ([Smoothing.forCorrection] : 1/12 d'octave sous 300 Hz, 1/3 au-dessus ; au-dessus de 500 Hz
 *   l'EQ ne place que des filtres larges, Q ≤ 2, qu'un détail de 1/6 d'octave ne déplace pas).
 *   Deux sweeps joués au même endroit ne doivent différer que par le bruit ; au-delà, un bruit
 *   parasite, un mouvement ou un gain qui dérive a faussé un sweep. Le seuil est donc 1 dB AU-DELÀ
 *   de ce que le bruit mesuré explique à cette résolution (RSB à la même résolution, voir
 *   [PointAnalyzer.mismatchToleranceDb]) : au 1/3 d'octave (au-dessus de 300 Hz), le bruit
 *   n'ajoute que quelques centièmes de dB et le seuil reste 1 dB ; au 1/12 d'octave sous 300 Hz,
 *   une ou trois raies indépendantes seulement, le bruit seul crée 0,6 à 0,9 dB d'écart vers
 *   100–160 Hz sur les mesures réelles (RSB 23–27 dB) et le seuil y monte à 1,8–2,1 dB. Même règle
 *   dans le cœur (100 Hz–[snrCoreHiHz], RSB ≥ [minSnrDb]) et ailleurs dans la bande corrigée
 *   ([correctionLowHz]–100 Hz, ou RSB < 20 dB, où la tolérance s'élargit avec le bruit local) ;
 *   base 1 dB, ou [mismatchHighBaseDb] 3 dB au-dessus de [snrCoreHiHz] si la bande corrigée y monte
 *   (micro calibré).
 *   SEULE la bande corrigée [correctionLowHz]–[correctionHighHz] peut refuser le point : elle suit
 *   [EqDesignConfig] (micro interne non calibré : 40 Hz–5 kHz ; avec un fichier de calibration,
 *   20 Hz–20 kHz, voir [forCorrection]). Au-dessus (jusqu'à [mismatchHiHz]), l'écart, comparé au
 *   tiers d'octave, n'est qu'une information des journaux : bande non corrigée, micro de téléphone
 *   peu fiable, longueurs d'onde de 2 à 7 cm qu'un mouvement millimétrique (main, tête) suffit à
 *   changer. Les mesures réelles du sprint 2 montrent jusqu'à 3,7 dB d'écart au 1/6 d'octave vers
 *   13–16 kHz avec un RSB ≥ 40 dB, alors que le cœur reste sous 0,9 dB.
 * - [gainMoveLimitDb] 1 dB (spec), dans les deux sens : le bruit de fond est comparé avant et après
 *   les sweeps dans la bande [gainLoHz]–[gainHiHz]. Bande large et au-dessus du grondement : le
 *   niveau y est surtout le bruit propre du micro, qui suit son gain, et l'estimation sur 1,5 s est
 *   stable à quelques centièmes de dB. Le sprint 1 a vu le gain remonter (+1,5 dB) à très bas niveau.
 * - [minProminenceDb] 20 dB : pic de la réponse impulsionnelle face au bruit qui le précède. Pour
 *   du bruit seul, le maximum de 10⁵ échantillons gaussiens est à ≈ 14 dB de leur moyenne
 *   quadratique ; un vrai sweep dépasse largement 40 dB grâce au gain de la déconvolution.
 * - [irPreMs] 40 ms gardés avant le pic, dont un fondu de [irFadeInMs] 10 ms seulement au début :
 *   les mesures réelles par Bluetooth (sprint 2) montrent une cadence de lecture qui varie pendant
 *   un sweep (jusqu'à ≈ 3 000 ppm) ; le grave arrive alors jusqu'à 15 ms avant le pic, que l'ancien
 *   fondu de 5 ms coupait. 30 ms à plat tolèrent ±5 000 ppm sur 40 Hz–16 kHz ; les harmoniques de
 *   distorsion arrivent bien plus tôt (≥ 0,6 s avant le pic) et restent dehors.
 */
data class PointAnalysisConfig(
    val maxPeakDbfs: Double = -3.0,
    val minSnrDb: Double = 20.0,
    val snrCoreLoHz: Double = 100.0,
    val snrCoreHiHz: Double = 5_000.0,
    val maxMismatchDb: Double = 1.0,
    /**
     * Bande corrigée par l'EQ (mêmes valeurs que [EqDesignConfig.correctionLowHz] et
     * [EqDesignConfig.correctionHighHz]) : seule bande où l'écart entre sweeps peut refuser le point.
     * Par défaut micro interne non calibré (40 Hz–5 kHz) ; voir [forCorrection].
     */
    val correctionLowHz: Double = 40.0,
    val correctionHighHz: Double = 5_000.0,
    /** Haut de la bande où l'écart entre sweeps est relevé pour les journaux (au-delà de la bande corrigée). */
    val mismatchHiHz: Double = 16_000.0,
    /** Base de la tolérance au-dessus de [snrCoreHiHz], avant le terme de bruit. */
    val mismatchHighBaseDb: Double = 3.0,
    val gainMoveLimitDb: Double = 1.0,
    val minProminenceDb: Double = 20.0,
    /** Bande des niveaux large bande des journaux (sweep, bruit). */
    val levelLoHz: Double = 40.0,
    val levelHiHz: Double = 16_000.0,
    val gainLoHz: Double = 500.0,
    val gainHiHz: Double = 8_000.0,
    /** Fenêtre de la réponse impulsionnelle (spec : 500 ms). */
    val irLengthMs: Double = 500.0,
    val irPreMs: Double = 40.0,
    val irFadeInMs: Double = 10.0,
    /**
     * Déconvolue par un sweep étiré quand l'écart de cadence moyen entre sweeps dépasse
     * [driftCompensationMinPpm]. Juste pour un écart de fréquence d'échantillonnage CONSTANT ; les
     * mesures Bluetooth réelles montrent une cadence qui varie d'un sweep à l'autre, et la fenêtre
     * large ([irPreMs]) suffit alors à garder le module exact. Désactivé par défaut (voir les tests).
     */
    val compensateDrift: Boolean = false,
    val driftCompensationMinPpm: Double = 2.0,
) {
    init {
        require(correctionLowHz > 0 && correctionHighHz > correctionLowHz)
    }

    companion object {
        /** Contrôles alignés sur la bande corrigée de [eq] (micro calibré : 20 Hz–20 kHz, par exemple). */
        fun forCorrection(eq: EqDesignConfig) = PointAnalysisConfig(
            correctionLowHz = eq.correctionLowHz,
            correctionHighHz = eq.correctionHighHz,
            mismatchHiHz = max(16_000.0, eq.correctionHighHz),
        )
    }
}

/** Résultat de l'analyse d'un point. Toutes les courbes sur [freqs] (1/48 d'octave, 20 Hz–20 kHz). */
class PointAnalysis(
    val problems: List<PointProblem>,
    /** Message en français prêt à afficher (vide si aucun problème) : texte par défaut, voir [messageArgs]. */
    val message: String,
    /** Les mêmes informations en données, pour que l'application écrive le message dans la langue choisie. */
    val messageArgs: PointMessageArgs,
    val freqs: DoubleArray,
    /** Moyenne en énergie des sweeps, non lissée, normalisée à 0 dB sur 500 Hz–2 kHz (zéros si NO_SIGNAL). */
    val levelDb: DoubleArray,
    /** Réponse de chaque sweep, non normalisée (dB re pleine échelle). */
    val sweepResponses: List<FrequencyResponse>,
    /**
     * Niveau brut du point : moyenne (dB) de la réponse moyenne des sweeps sur 500 Hz–2 kHz AVANT
     * normalisation, c'est-à-dire ce que la normalisation retranche pour obtenir [levelDb]. Indépendant du
     * niveau du sweep joué (filtre inverse calculé sur le sweep joué) et de toute calibration du micro ; suit
     * le volume de l'enceinte et la distance. Sert au contrôle de volume entre points ([LevelConsistency]),
     * jamais au calcul. NaN si NO_SIGNAL.
     */
    val rawLevelDb: Double,
    /** RSB minimal (dB) sur 100 Hz–5 kHz, par fréquence après déconvolution, lissé 1/6 d'octave. */
    val snrDb: Double,
    /** Fréquence de ce minimum. */
    val snrAtHz: Double,
    /** RSB par fréquence sur [freqs] (dB, lissé 1/6 d'octave ; vide si NO_SIGNAL). */
    val snrByFreqDb: DoubleArray,
    /** Bande continue autour de 1 kHz où le RSB atteint le seuil (NaN si 1 kHz lui-même n'y est pas). */
    val reliableLowHz: Double,
    val reliableHighHz: Double,
    val peakDbfs: Double,
    /**
     * Plus grand écart entre sweeps sur 100 Hz–5 kHz dans la bande corrigée (là où le RSB suffit),
     * courbes lissées comme pour le calcul de la correction (1/12 d'octave sous 300 Hz, 1/3 au-dessus).
     */
    val sweepMismatchDb: Double,
    /** Fréquence où cet écart est le plus grand. */
    val mismatchAtHz: Double,
    /**
     * Ailleurs dans la bande corrigée (sous 100 Hz, ou RSB insuffisant) : écart là où il est le plus
     * près de sa tolérance (ou le plus au-delà), et sa fréquence. 0 et NaN si aucune fréquence.
     */
    val mismatchOutsideDb: Double,
    val mismatchOutsideAtHz: Double,
    /**
     * Au-dessus de la bande corrigée (jusqu'à 16 kHz), tiers d'octave : plus grand écart et sa
     * fréquence. Information seulement, jamais bloquant ; [mismatchAboveWarning] s'il dépasse la
     * tolérance des aigus (3 dB + bruit).
     */
    val mismatchAboveDb: Double,
    val mismatchAboveAtHz: Double,
    val mismatchAboveWarning: Boolean,
    /**
     * Écart moins sa tolérance, au point de la bande corrigée le plus près du seuil (ou le plus au-delà),
     * dB : > 0 si SWEEPS_MISMATCH. Sert aux journaux et aux tests (verdict net ou de justesse).
     */
    val sweepMismatchMarginDb: Double,
    val latencyMs: Double,
    /**
     * Écart de cadence moyen entre sweeps (ppm) : écart mesuré entre les pics / écart prévu − 1 ;
     * > 0 : l'enregistrement est plus long que prévu. 0 si un seul sweep.
     */
    val clockDriftPpm: Double,
    val driftCompensated: Boolean,
    /**
     * Pour chaque sweep après le premier : retard relatif au premier dans l'aigu (4–10 kHz) moins
     * dans le médium (300 Hz–1 kHz), ms. ≈ 0 si la cadence est la même pendant les deux sweeps
     * (même constante) ; ≠ 0 si elle varie au cours de la mesure (lien Bluetooth).
     */
    val warpMs: DoubleArray,
    /** Niveau RMS du sweep capté dans la bande des niveaux, dBFS. */
    val sweepLevelDbfs: Double,
    /** Bruit de fond avant les sweeps dans la bande des niveaux, dBFS. */
    val noiseDbfs: Double,
    /** Bruit avant et après dans la bande du contrôle de gain, dBFS (NaN si non mesurable). */
    val noiseBeforeDbfs: Double,
    val noiseAfterDbfs: Double,
    /** Proéminence la plus faible des pics de réponse impulsionnelle, dB. */
    val prominenceDb: Double,
    /** Positions des pics des sweeps dans l'enregistrement (échantillons). */
    val arrivals: IntArray,
    val analysisMs: Long,
) {
    val ok: Boolean get() = problems.isEmpty()

    /** RSB large bande du signal brut (diagnostic seulement, ancien critère). */
    val broadbandSnrDb: Double get() =
        if (sweepLevelDbfs.isNaN() || noiseDbfs.isNaN()) Double.NaN
        else 10 * log10(max(10.0.pow(sweepLevelDbfs / 10) - 10.0.pow(noiseDbfs / 10), 1e-30)) - noiseDbfs

    /** Résumé pour les journaux. */
    fun summary(): String {
        fun f(v: Double) = String.format(Locale.ROOT, "%.2f", v)
        fun hz(v: Double) = if (v.isNaN()) "?" else v.roundToInt().toString()
        return "problèmes=$problems latence=${f(latencyMs)} ms cadence=${f(clockDriftPpm)} ppm " +
            "(compensée=$driftCompensated) déformation=${warpMs.joinToString(",") { f(it) }} ms " +
            "rsbMin=${f(snrDb)} dB à ${hz(snrAtHz)} Hz bandeFiable=${hz(reliableLowHz)}–${hz(reliableHighHz)} Hz " +
            "rsbLargeBande=${f(broadbandSnrDb)} dB sweep=${f(sweepLevelDbfs)} dBFS bruit=${f(noiseDbfs)} dBFS " +
            "niveauBrut=${f(rawLevelDb)} dB (500 Hz–2 kHz, avant normalisation) " +
            "pic=${f(peakDbfs)} dBFS écartSweeps=${f(sweepMismatchDb)} dB à ${hz(mismatchAtHz)} Hz " +
            "(marge au seuil ${f(sweepMismatchMarginDb)} dB) " +
            "(hors cœur ${f(mismatchOutsideDb)} dB à ${hz(mismatchOutsideAtHz)} Hz ; " +
            "au-dessus de la bande corrigée ${f(mismatchAboveDb)} dB à ${hz(mismatchAboveAtHz)} Hz, non bloquant" +
            "${if (mismatchAboveWarning) ", AVERTISSEMENT" else ""}) " +
            "bruitAvant=${f(noiseBeforeDbfs)} bruitAprès=${f(noiseAfterDbfs)} dBFS " +
            "proéminence=${f(prominenceDb)} dB pics=${arrivals.joinToString(",")} analyse=$analysisMs ms"
    }

    /** RSB lissé à quelques fréquences, pour les journaux. */
    fun snrSummary(): String {
        if (snrByFreqDb.isEmpty()) return ""
        val fr = FrequencyResponse(freqs, snrByFreqDb)
        return listOf(40.0, 63.0, 100.0, 200.0, 500.0, 1_000.0, 2_000.0, 5_000.0, 10_000.0, 16_000.0)
            .joinToString(" ") { String.format(Locale.ROOT, "%.0f:%.0f", it, fr.valueAt(it)) }
    }
}

/**
 * Analyse d'un point : localisation des sweeps sans connaître la latence, cadence, déconvolution,
 * réponse en fréquence, RSB par fréquence, contrôles. Kotlin pur ; aucune hypothèse sur l'appareil.
 *
 * Coût (objectif < 3 s sur un téléphone d'entrée de gamme) : une seule paire de FFT de 2¹⁹ pour
 * déconvoluer deux sweeps à la fois (extraits assez longs pour couvrir toute la latence cherchée,
 * donc pas de passe grossière séparée), filtre inverse gardé d'un point à l'autre, tables de la FFT
 * calculées une fois, filtres de niveau appliqués aux seuls extraits utiles.
 */
class PointAnalyzer(val plan: SweepPlan, val config: PointAnalysisConfig = PointAnalysisConfig()) {

    private val fs = plan.sampleRate
    private val grid = LogGrid.create()

    private fun sec(s: Double) = (s * fs).roundToInt()

    /** Longueur des extraits déconvolués et taille de FFT correspondante. */
    private val extractLength get() = sec(0.1) + sec(plan.maxLatencyS) + plan.sweepLength + sec(0.5)
    private val fftSize get() = Fft.nextPowerOfTwo(extractLength)

    /**
     * Calcule à l'avance ce qui ne dépend que du plan (filtre inverse, tables de FFT) : à appeler
     * pendant l'enregistrement, l'analyse qui suit dure alors moitié moins (85 ms au lieu de 190 ms sur JVM).
     */
    fun prepare() {
        SweepInverse.cached(plan.sweep, fftSize)
        for (m in intArrayOf(65_536, 32_768, 8_192, 2_048)) Fft.transform(DoubleArray(m), DoubleArray(m))
    }

    /**
     * @param recording enregistrement complet, en flottants (−1 à 1).
     * @param playStartIndex index de l'enregistrement où la lecture a été lancée (borne basse :
     *   la latence est cherchée de −50 ms à [SweepPlan.maxLatencyS] au-delà). 0 si inconnu.
     * @param onProgress avancement de 0 à 1.
     */
    fun analyse(recording: DoubleArray, playStartIndex: Int = 0, onProgress: (Double) -> Unit = {}): PointAnalysis {
        val t0 = System.nanoTime()
        val sweep = plan.sweep
        val len = plan.sweepLength
        val count = plan.sweepsPerPoint
        // Extrait de chaque sweep : 0,1 s avant sa position prévue sans latence, toute la latence
        // cherchée, le sweep et 0,5 s de réponse au moins.
        val margin = sec(0.1)
        val extractLength = this.extractLength
        val n = fftSize
        val nominal = SweepInverse.cached(sweep, n)
        onProgress(0.15)

        // 1. Déconvolution de tous les sweeps (par paires) à leurs positions nominales.
        val starts = IntArray(count) { playStartIndex + plan.sweepStart(it) - margin }
        var raws = deconvolveAll(nominal, recording, starts, extractLength)
        onProgress(0.55)

        // 2. Pic du sweep 1 dans toute la plage de latence, puis des suivants autour de la même position.
        val searchFrom = max(margin - sec(0.05), 0)
        val searchTo = margin + sec(plan.maxLatencyS)
        val peaks = IntArray(count)
        peaks[0] = peak(raws[0], searchFrom, searchTo)
        var minProminence = prominenceDb(raws[0], peaks[0], searchFrom)
        if (minProminence < config.minProminenceDb) return noSignal(recording, minProminence, t0)
        for (k in 1 until count) {
            peaks[k] = peak(raws[k], peaks[0] - sec(0.1), peaks[0] + sec(0.1))
            minProminence = min(minProminence, prominenceDb(raws[k], peaks[k], searchFrom))
        }
        if (minProminence < config.minProminenceDb) return noSignal(recording, minProminence, t0)

        // 3. Cadence moyenne : retard fin entre le pic du sweep 1 et ceux des suivants.
        var driftPpm = 0.0
        if (count >= 2) {
            val spacings = DoubleArray(count - 1) { (plan.sweepStart(it + 1) - plan.sweepStart(0)).toDouble() }
            val delays = DoubleArray(count - 1) { j ->
                val k = j + 1
                ClockDrift.delaySamples(raws[0], peaks[0], raws[k], peaks[k], fs) + (starts[k] - starts[0])
            }
            driftPpm = ClockDrift.driftPpm(spacings, delays)
        }
        var compensated = false
        if (config.compensateDrift && abs(driftPpm) >= config.driftCompensationMinPpm) {
            val inverse = SweepInverse(ClockDrift.stretched(sweep, driftPpm), n)
            raws = deconvolveAll(inverse, recording, starts, extractLength)
            for (k in 0 until count) peaks[k] = peak(raws[k], peaks[k] - sec(0.02), peaks[k] + sec(0.02))
            compensated = true
        }
        onProgress(0.75)

        // 4. Réponses en fréquence de chaque sweep, puis moyenne en énergie.
        val irs = (0 until count).map { k ->
            Deconvolution.extractAt(
                raws[k], fs, peaks[k], preMs = config.irPreMs, fadeInMs = config.irFadeInMs, lengthMs = config.irLengthMs,
            )
        }
        val responses = irs.map { FrequencyResponse.fromImpulse(it, grid) }
        val mean = if (responses.size == 1) responses[0] else SpatialAverage.average(responses).mean
        val level = mean.normalized()
        // Niveau que la normalisation retranche : contrôle de volume entre points seulement.
        val rawLevel = mean.meanDb(LevelConsistency.LEVEL_LO_HZ, LevelConsistency.LEVEL_HI_HZ)
        val warp = DoubleArray(count - 1) { warpMs(irs[0], irs[it + 1]) }
        val arrivals = IntArray(count) { starts[it] + peaks[it] }
        onProgress(0.85)

        // 5. RSB par fréquence : bruit de fond passé dans le même filtre inverse et la même fenêtre.
        val noiseFrom = arrivals[0] - sec(plan.noiseS + 0.1)
        val noiseTo = arrivals[0] - sec(0.1)
        val lastEnd = arrivals.last() + len
        val afterFrom = lastEnd + sec(plan.decayS)
        val afterTo = afterFrom + sec(plan.noiseAfterS)
        val noise = NoiseSpectrum.louder(
            NoiseSpectrum.welch(recording, noiseFrom, noiseTo, fs),
            NoiseSpectrum.welch(recording, afterFrom, afterTo, fs),
        )
        // RSB à deux résolutions : 1/6 d'octave (contrôle LOW_SNR, bande fiable) et celle du calcul de
        // la correction (tolérance de l'écart entre sweeps, comparés à cette même résolution).
        var snrForCorrection = DoubleArray(grid.size) { Double.POSITIVE_INFINITY }
        val snr = if (noise == null) DoubleArray(grid.size) { Double.POSITIVE_INFINITY } else {
            val w = Deconvolution.window(fs, config.irPreMs, config.irFadeInMs, config.irLengthMs, 0.2)
            val wEnergy = w.sumOf { it * it }
            val noiseResponse = FrequencyResponse(
                grid, DoubleArray(grid.size) { FrequencyResponse.powerToDb(wEnergy * noise.at(grid[it]) * nominal.gainSquaredAt(grid[it])) },
            )
            val sc = Smoothing.forCorrection(mean)
            val nc = Smoothing.forCorrection(noiseResponse)
            snrForCorrection = DoubleArray(grid.size) { sc.db[it] - nc.db[it] }
            val s = Smoothing.forDisplay(mean)
            val nz = Smoothing.forDisplay(noiseResponse)
            DoubleArray(grid.size) { s.db[it] - nz.db[it] }
        }
        var snrMin = Double.POSITIVE_INFINITY
        var snrAt = Double.NaN
        for (i in grid.indices) {
            if (grid[i] < config.snrCoreLoHz || grid[i] > config.snrCoreHiHz) continue
            if (snr[i] < snrMin) { snrMin = snr[i]; snrAt = grid[i] }
        }
        val (reliableLo, reliableHi) = reliableBand(snr)

        // 6. Écart entre sweeps, à la résolution du calcul de la correction. Seule la bande corrigée
        //    peut refuser le point : 1 dB au-delà de ce que le bruit explique (voir [mismatchToleranceDb]) ;
        //    au-dessus, l'écart au tiers d'octave n'est relevé que pour les journaux.
        var mismatch = 0.0
        var mismatchAt = Double.NaN
        var coreMargin = Double.NEGATIVE_INFINITY
        var coreWorst = 0.0 to Double.NaN
        var outside = 0.0
        var outsideAt = Double.NaN
        var outsideMargin = Double.NEGATIVE_INFINITY
        var above = 0.0
        var aboveAt = Double.NaN
        var aboveWarning = false
        if (responses.size >= 2) {
            val smoothed = responses.map { Smoothing.forCorrection(it) }
            // Au-dessus de la bande corrigée : tiers d'octave (équilibre tonal, pas les interférences étroites).
            val third = responses.map { Smoothing.fractionalOctave(it, 3.0) }
            for (k in 1 until smoothed.size) {
                for (i in grid.indices) {
                    val f = grid[i]
                    if (f < config.correctionLowHz) continue
                    if (f > config.correctionHighHz) {
                        if (f > config.mismatchHiHz) break
                        val d = abs(third[0].db[i] - third[k].db[i])
                        if (d > above) { above = d; aboveAt = f }
                        if (d > mismatchToleranceDb(f, snrForCorrection[i], 3.0)) aboveWarning = true
                        continue
                    }
                    val d = abs(smoothed[0].db[i] - smoothed[k].db[i])
                    val m = d - mismatchToleranceDb(f, snrForCorrection[i], Smoothing.correctionFraction(f))
                    val core = f >= config.snrCoreLoHz && f <= config.snrCoreHiHz && snrForCorrection[i] >= config.minSnrDb
                    if (core) {
                        if (d > mismatch) { mismatch = d; mismatchAt = f }
                        if (m > coreMargin) { coreMargin = m; coreWorst = d to f }
                    } else if (m > outsideMargin) {
                        // Point le plus près de sa tolérance (ou le plus au-delà).
                        outsideMargin = m; outside = d; outsideAt = f
                    }
                }
            }
        }

        val coreFails = coreMargin > 0.0
        val outsideFails = outsideMargin > 0.0

        // 7. Niveaux : pic, niveaux large bande (journaux), bruit avant/après dans la bande du gain.
        val peakDbfs = MeasurementChecks.peakDbfs(slice(recording, arrivals[0] - sec(0.2), lastEnd + sec(0.5)))
        val levelBand = { from: Int, to: Int -> bandPower(recording, from, to, config.levelLoHz, config.levelHiHz) }
        val noiseP = levelBand(noiseFrom, noiseTo)
        var sweepP = 0.0
        for (a in arrivals) sweepP += levelBand(a, a + len)
        sweepP /= arrivals.size
        val before = dbfs(bandPower(recording, noiseFrom, noiseTo, config.gainLoHz, config.gainHiHz))
        val after = dbfs(bandPower(recording, afterFrom, afterTo, config.gainLoHz, config.gainHiHz))

        val problems = mutableListOf<PointProblem>()
        if (peakDbfs > config.maxPeakDbfs) problems += PointProblem.CLIPPING
        if (snrMin < config.minSnrDb) problems += PointProblem.LOW_SNR
        if (coreFails || outsideFails) problems += PointProblem.SWEEPS_MISMATCH
        if (!before.isNaN() && !after.isNaN() &&
            (MeasurementChecks.gainMoved(before, after, config.gainMoveLimitDb) ||
                MeasurementChecks.gainMoved(after, before, config.gainMoveLimitDb))
        ) problems += PointProblem.GAIN_MOVED
        onProgress(1.0)

        val shownMismatch = if (coreFails) coreWorst else outside to outsideAt
        val latencyMs = (arrivals[0] - (playStartIndex + plan.sweepStart(0))) * 1000.0 / fs
        val args = PointMessageArgs(
            problems, peakDbfs, snrMin, snrAt, config.minSnrDb, shownMismatch.first, shownMismatch.second, after - before,
        )
        return PointAnalysis(
            problems = problems,
            message = message(args),
            messageArgs = args,
            freqs = grid,
            levelDb = level.db,
            sweepResponses = responses,
            rawLevelDb = rawLevel,
            snrDb = snrMin,
            snrAtHz = snrAt,
            snrByFreqDb = snr,
            reliableLowHz = reliableLo,
            reliableHighHz = reliableHi,
            peakDbfs = peakDbfs,
            sweepMismatchDb = mismatch,
            mismatchAtHz = mismatchAt,
            mismatchOutsideDb = outside,
            mismatchOutsideAtHz = outsideAt,
            mismatchAboveDb = above,
            mismatchAboveAtHz = aboveAt,
            mismatchAboveWarning = aboveWarning,
            sweepMismatchMarginDb = max(coreMargin, outsideMargin),
            latencyMs = latencyMs,
            clockDriftPpm = driftPpm,
            driftCompensated = compensated,
            warpMs = warp,
            sweepLevelDbfs = dbfs(sweepP),
            noiseDbfs = dbfs(noiseP),
            noiseBeforeDbfs = before,
            noiseAfterDbfs = after,
            prominenceDb = minProminence,
            arrivals = arrivals,
            analysisMs = (System.nanoTime() - t0) / 1_000_000,
        )
    }

    /**
     * Écart toléré entre deux sweeps à [f], courbes lissées au 1/[fraction] d'octave, où le RSB à la
     * même résolution vaut [snrDb] : base ([maxMismatchDb], ou [mismatchHighBaseDb] au-dessus de
     * [snrCoreHiHz]) plus l'écart que le bruit mesuré peut créer entre deux sweeps,
     * 2 × 20·log10(1 + k·10^(−RSB/20)). Le lissage moyenne N raies indépendantes (espacées de
     * 1/durée de la fenêtre, 2 Hz pour 500 ms) : l'écart dû au bruit sur la puissance moyenne a un
     * écart-type relatif de 2·10^(−RSB/20)/√(2N) ; k = 3/√(2N) couvre 99,7 % des cas. Au 1/12 d'octave,
     * N ≈ 1 à 40 Hz (k ≈ 2), 3 à 100 Hz (k ≈ 1,2) ; au 1/3 d'octave, N ≈ 35 à 300 Hz (k ≈ 0,36), et
     * le bruit n'explique plus que quelques centièmes de dB dès 1 kHz. Bloquant dans la bande
     * corrigée, seuil d'avertissement des journaux au-dessus.
     */
    fun mismatchToleranceDb(f: Double, snrDb: Double, fraction: Double): Double {
        val bandwidthHz = f * (2.0.pow(0.5 / fraction) - 2.0.pow(-0.5 / fraction))
        val lines = max(1.0, bandwidthHz * config.irLengthMs / 1000.0)
        val k = 3.0 / kotlin.math.sqrt(2.0 * lines)
        return (if (f > config.snrCoreHiHz) config.mismatchHighBaseDb else config.maxMismatchDb) +
            2 * 20 * log10(1 + k * 10.0.pow(-max(snrDb, -20.0) / 20))
    }

    /** Déconvolution des extraits [starts] par [inverse], deux à deux. */
    private fun deconvolveAll(inverse: SweepInverse, recording: DoubleArray, starts: IntArray, length: Int): List<DoubleArray> {
        val out = arrayOfNulls<DoubleArray>(starts.size)
        var k = 0
        while (k < starts.size) {
            if (k + 1 < starts.size) {
                val (a, b) = inverse.deconvolvePair(recording, starts[k], starts[k + 1], length)
                out[k] = a
                out[k + 1] = b
                k += 2
            } else {
                out[k] = inverse.deconvolve(recording, starts[k], length)
                k++
            }
        }
        return out.map { it!! }
    }

    /** Bande continue autour de 1 kHz où le RSB atteint [PointAnalysisConfig.minSnrDb]. */
    private fun reliableBand(snr: DoubleArray): Pair<Double, Double> {
        val i = grid.indices.minByOrNull { abs(log10(grid[it] / 1_000.0)) } ?: return Double.NaN to Double.NaN
        if (snr[i] < config.minSnrDb) return Double.NaN to Double.NaN
        var lo = i
        while (lo > 0 && snr[lo - 1] >= config.minSnrDb) lo--
        var hi = i
        while (hi < grid.size - 1 && snr[hi + 1] >= config.minSnrDb) hi++
        return grid[lo] to grid[hi]
    }

    /**
     * Retard de [b] relatif à [a] dans l'aigu moins dans le médium (ms), par la pente de phase de leur
     * interspectre dans chaque bande (les deux réponses sont prises à leur propre pic : seule une
     * différence de forme compte). Les réflexions de la pièce, communes aux deux, s'annulent.
     */
    private fun warpMs(a: ImpulseResponse, b: ImpulseResponse): Double {
        val m = Fft.nextPowerOfTwo(max(a.samples.size, b.samples.size))
        val ar = a.samples.copyOf(m); val ai = DoubleArray(m)
        val br = b.samples.copyOf(m); val bi = DoubleArray(m)
        Fft.transform(ar, ai)
        Fft.transform(br, bi)
        fun delay(lo: Double, hi: Double): Double {
            var sr = 0.0
            var si = 0.0
            var prevR = 0.0
            var prevI = 0.0
            for (k in (lo * m / fs).toInt()..(hi * m / fs).toInt()) {
                // C = B · conj(A) ; si b(t) = a(t − τ), C ∝ e^(−iωτ).
                val cr = br[k] * ar[k] + bi[k] * ai[k]
                val ci = bi[k] * ar[k] - br[k] * ai[k]
                // Somme de C(k) · conj(C(k−1)) : sa phase vaut −Δω·τ.
                sr += cr * prevR + ci * prevI
                si += ci * prevR - cr * prevI
                prevR = cr; prevI = ci
            }
            return -atan2(si, sr) / (2 * PI / m)
        }
        return (delay(4_000.0, 10_000.0) - delay(300.0, 1_000.0)) * 1000.0 / fs
    }

    private fun noSignal(recording: DoubleArray, prominence: Double, t0: Long) = PointAnalysis(
        problems = listOf(PointProblem.NO_SIGNAL),
        message = message(NO_SIGNAL_ARGS),
        messageArgs = NO_SIGNAL_ARGS,
        freqs = grid,
        levelDb = DoubleArray(grid.size),
        sweepResponses = emptyList(),
        rawLevelDb = Double.NaN,
        snrDb = 0.0,
        snrAtHz = Double.NaN,
        snrByFreqDb = DoubleArray(0),
        reliableLowHz = Double.NaN,
        reliableHighHz = Double.NaN,
        peakDbfs = MeasurementChecks.peakDbfs(recording),
        sweepMismatchDb = 0.0,
        mismatchAtHz = 0.0,
        mismatchOutsideDb = 0.0,
        mismatchOutsideAtHz = Double.NaN,
        mismatchAboveDb = 0.0,
        mismatchAboveAtHz = Double.NaN,
        mismatchAboveWarning = false,
        sweepMismatchMarginDb = Double.NEGATIVE_INFINITY,
        latencyMs = 0.0,
        clockDriftPpm = 0.0,
        driftCompensated = false,
        warpMs = DoubleArray(0),
        sweepLevelDbfs = Double.NaN,
        noiseDbfs = Double.NaN,
        noiseBeforeDbfs = Double.NaN,
        noiseAfterDbfs = Double.NaN,
        prominenceDb = prominence,
        arrivals = IntArray(0),
        analysisMs = (System.nanoTime() - t0) / 1_000_000,
    )

    private fun peak(x: DoubleArray, from: Int, to: Int): Int {
        var best = max(from, 0)
        var bestAbs = -1.0
        for (i in max(from, 0) until min(to, x.size)) {
            val a = abs(x[i])
            if (a > bestAbs) { bestAbs = a; best = i }
        }
        return best
    }

    /** Pic face au bruit de la réponse avant lui (de [from] à 5 ms avant le pic), en dB. */
    private fun prominenceDb(x: DoubleArray, peakIndex: Int, from: Int): Double {
        val to = peakIndex - sec(0.005)
        val (a, b) = if (to - from >= sec(0.02)) max(from, 0) to to
        else (peakIndex + sec(0.6)) to min(peakIndex + sec(1.0), x.size) // repli : après la réponse
        var s = 0.0
        for (i in a until b) s += x[i] * x[i]
        val p = s / max(b - a, 1)
        val pk = x[peakIndex] * x[peakIndex]
        if (pk == 0.0) return Double.NEGATIVE_INFINITY
        return 10 * log10(pk / max(p, 1e-300))
    }

    private fun slice(x: DoubleArray, from: Int, to: Int): DoubleArray {
        val a = from.coerceIn(0, x.size)
        val b = to.coerceIn(a, x.size)
        return x.copyOfRange(a, b)
    }

    /**
     * Puissance moyenne de [x][from, to[ filtré dans [lo]–[hi] ; NaN si moins de 0,25 s. Le filtre
     * ne voit que l'extrait (et 0,1 s avant, jeté, le temps que le filtre s'établisse).
     */
    private fun bandPower(x: DoubleArray, from: Int, to: Int, lo: Double, hi: Double): Double {
        val a = max(from, 0)
        val b = min(to, x.size)
        if (b - a < sec(0.25)) return Double.NaN
        val lead = min(sec(0.1), a)
        val y = BandLimiter(lo, hi, fs).process(x.copyOfRange(a - lead, b))
        var s = 0.0
        for (i in lead until y.size) s += y[i] * y[i]
        return s / (b - a)
    }

    private fun dbfs(p: Double) = if (p.isNaN()) Double.NaN else 10 * log10(max(p, 1e-30))

    companion object {
        private fun fr(v: Double, decimals: Int = 1): String =
            String.format(Locale.FRANCE, "%.${decimals}f", v).replace('-', '−')

        private val NO_SIGNAL_ARGS = PointMessageArgs(listOf(PointProblem.NO_SIGNAL), 0.0, 0.0, Double.NaN, 20.0, 0.0, 0.0, 0.0)

        /** Message en français, une phrase par problème, avec l'action à faire. */
        fun message(args: PointMessageArgs): String = with(args) { problems.joinToString(" ") { p ->
            when (p) {
                PointProblem.NO_SIGNAL ->
                    "Aucun sweep n'a été détecté dans l'enregistrement. Vérifiez que l'enceinte est allumée, " +
                        "connectée au téléphone et que son volume n'est pas à zéro, puis refaites le point."
                PointProblem.CLIPPING ->
                    "Le son capté sature (pic à ${fr(peakDbfs)} dBFS, −3 dBFS au plus). Baissez le volume de " +
                        "l'enceinte ou éloignez le téléphone, puis refaites le point."
                PointProblem.LOW_SNR ->
                    "Le sweep ne dépasse le bruit de fond que de ${fr(snrDb, 0)} dB" +
                        (if (snrAtHz.isNaN()) "" else " vers ${hz(snrAtHz)}") +
                        " (${fr(minSnrDb, 0)} dB nécessaires de 100 Hz à 5 kHz). " +
                        "Montez le volume de l'enceinte ou faites le silence autour, puis refaites le point."
                PointProblem.SWEEPS_MISMATCH ->
                    "Les deux sweeps diffèrent de ${fr(mismatchDb)} dB (vers ${hz(mismatchAtHz)}) : un bruit ou un " +
                        "mouvement a perturbé la mesure. Gardez le téléphone immobile, faites le silence et refaites le point."
                PointProblem.GAIN_MOVED ->
                    "Le bruit de fond a ${if (noiseChangeDb > 0) "augmenté" else "baissé"} de ${fr(abs(noiseChangeDb))} dB " +
                        "entre avant et après les sweeps : le gain du micro a bougé ou un bruit extérieur est apparu. " +
                        "Refaites le point dans le calme."
            }
        } }

        private fun hz(f: Double) = if (f.isNaN()) "?" else if (f >= 1_000.0) "${fr(f / 1_000.0)} kHz" else "${f.roundToInt()} Hz"
    }
}
