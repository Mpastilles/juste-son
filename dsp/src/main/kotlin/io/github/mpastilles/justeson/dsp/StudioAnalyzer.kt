// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Repère trouvé : position du pic de sa réponse dans l'enregistrement et proéminence (dB). */
class MarkerHit(val index: Int, val prominenceDb: Double)

/**
 * Recherche du repère du fichier de balayage ([StudioPlan.markerSamples]) dans un enregistrement, par
 * déconvolution (corrélation avec le balayage descendant, filtre inverse régularisé de la V1).
 *
 * Fenêtre glissante de [windowLength] échantillons (2¹⁷ ≈ 2,7 s) : un repère n'est retenu que s'il est
 * ENTIÈREMENT dans la fenêtre (pic entre le début de la fenêtre et sa fin moins la durée du repère), ce qui écarte
 * les repères coupés et les retours circulaires. Avec un pas de 0,5 s, chaque repère est vu entier au moins
 * une fois. Proéminence : pic au carré face à la MÉDIANE des carrés sur la zone cherchée (robuste à la traîne
 * de la pièce). Valeurs (tests) : bruit seul ≈ 16 dB pour 10⁵ échantillons ; balayage de mesure montant ≈ 32 dB
 * (croisement des deux trajectoires temps–fréquence, pas de vrai pic) ; repère au RSB large bande de +10 dB :
 * 43 dB, alors que la mesure elle-même exige davantage (RSB ≥ 20 dB par fréquence jusqu’à 5 kHz, soit ≈ +14 dB
 * en large bande sur un bruit blanc) ; ≈ 95 dB en conditions normales. Seuil [minProminenceDb] 40 dB.
 */
class StudioMarkerDetector(val plan: StudioPlan, val windowLength: Int = 131_072, val minProminenceDb: Double = 40.0) {
    private val fs = plan.sampleRate
    private val inverse = SweepInverse(plan.markerSweep, windowLength, plan.markerSamples())

    /** Pas conseillé entre deux recherches dans un flux. */
    val hop: Int get() = fs / 2

    /**
     * Cherche le repère dans [x][from, from + windowLength[ (zéros au-delà de la fin). null si rien d'assez net.
     * [minIndex] : position absolue en dessous de laquelle un pic est ignoré (repère déjà trouvé, par exemple).
     */
    fun scan(x: DoubleArray, from: Int, minIndex: Int = Int.MIN_VALUE): MarkerHit? {
        val n = windowLength
        val raw = inverse.deconvolve(x, from, n, taperS = 0.005)
        val valid = min(n, x.size - from) - plan.markerLength - fs / 20
        if (valid <= fs / 10) return null
        var peak = -1
        var peakAbs = 0.0
        for (i in 0 until valid) {
            if (from + i < minIndex) continue
            val a = abs(raw[i])
            if (a > peakAbs) { peakAbs = a; peak = i }
        }
        if (peak < 0 || peakAbs == 0.0) return null
        // Médiane des carrés (un échantillon sur 4 suffit).
        val sq = DoubleArray((valid + 3) / 4) { val v = raw[it * 4]; v * v }
        sq.sort()
        val median = max(sq[sq.size / 2], 1e-300)
        val prominence = 10 * log10(peakAbs * peakAbs / median)
        return if (prominence >= minProminenceDb) MarkerHit(from + peak, prominence) else null
    }

    /**
     * Repère le plus net dont le pic tombe dans [lo, hi] (indices absolus), cherché dans des fenêtres qui le
     * contiennent entier. Renvoie aussi la réponse brute et le début de sa fenêtre (mesure fine de la dérive).
     */
    fun find(x: DoubleArray, lo: Int, hi: Int): Located? {
        var best: Located? = null
        var from = max(0, lo - fs / 10)
        while (from <= hi) {
            val raw = inverse.deconvolve(x, from, windowLength, taperS = 0.005)
            val valid = min(windowLength, x.size - from) - plan.markerLength - fs / 20
            var peak = -1
            var peakAbs = 0.0
            for (i in 0 until max(valid, 0)) {
                val at = from + i
                if (at < lo || at > hi) continue
                val a = abs(raw[i])
                if (a > peakAbs) { peakAbs = a; peak = i }
            }
            if (peak >= 0 && peakAbs > 0.0) {
                val sq = DoubleArray((valid + 3) / 4) { val v = raw[it * 4]; v * v }
                sq.sort()
                val prominence = 10 * log10(peakAbs * peakAbs / max(sq[sq.size / 2], 1e-300))
                if (best == null || prominence > best.hit.prominenceDb) best = Located(MarkerHit(from + peak, prominence), raw, from)
            }
            from += max(valid - (hi - lo) - fs / 10, fs / 2)
        }
        return best?.takeIf { it.hit.prominenceDb >= minProminenceDb }
    }

    class Located(val hit: MarkerHit, val raw: DoubleArray, val windowStart: Int)
}

/** Problèmes d'un point studio qui ne relèvent pas d'un seul canal. */
enum class StudioIssue {
    /** Repère de début introuvable : rien de joué, mauvais fichier, volume trop bas. */
    NO_MARKER,
    /** Le fichier ne s'est pas joué jusqu'au bout (repère de fin absent et un canal sans balayage net). */
    INTERRUPTED,
    /** Aucun balayage net sur le canal gauche (ou droit) : enceinte éteinte, câble, canal muet. */
    LEFT_SILENT,
    RIGHT_SILENT,
}

/** Résultat d'un point studio (deux canaux). */
class StudioPointAnalysis(
    /** Analyse de chaque canal, comme un point V1 (contrôles compris) ; null si le repère manque. */
    val left: PointAnalysis?,
    val right: PointAnalysis?,
    val issues: List<StudioIssue>,
    /** Repère de début : index du pic dans l'enregistrement, proéminence. */
    val markerIndex: Int,
    val markerProminenceDb: Double,
    val endMarkerFound: Boolean,
    /** Écart de cadence lecture / capture (ppm, > 0 : enregistrement plus long), et sa source. */
    val driftPpm: Double,
    val driftFromMarkers: Boolean,
    /** Retard de la droite sur la gauche à ce point, ms (> 0 : la droite arrive plus tard). NaN si non mesurable. */
    val delayMs: Double,
    /** Niveau gauche moins droite sur 500 Hz–2 kHz, dB (NaN si non mesurable). */
    val levelDiffDb: Double,
    /** Polarités opposées entre les deux enceintes (câblage + / − inversé d'un côté). */
    val polarityInverted: Boolean,
    /** Corrélation des réponses G et D (−1 à 1) au décalage retenu, pour les journaux. */
    val polarityCorrelation: Double,
    val analysisMs: Long,
) {
    /** Point exploitable : repère, deux canaux sans problème. La polarité n'est qu'un avertissement. */
    val ok: Boolean get() = issues.isEmpty() && left?.ok == true && right?.ok == true

    fun summary(): String = String.format(
        java.util.Locale.ROOT,
        "studio : problèmes=%s repère=%d (%.1f dB) fin=%s dérive=%.2f ppm (%s) délai D−G=%.3f ms niveau G−D=%.2f dB " +
            "polarité inversée=%s (c=%.2f) analyse=%d ms ; G : %s ; D : %s",
        issues, markerIndex, markerProminenceDb, endMarkerFound, driftPpm, if (driftFromMarkers) "repères" else "balayages",
        delayMs, levelDiffDb, polarityInverted, polarityCorrelation, analysisMs,
        left?.summary() ?: "—", right?.summary() ?: "—",
    )
}

/**
 * Analyse d'un enregistrement continu du fichier de balayage joué par une source externe (aucune liaison) :
 *
 * 1. repère de début (position déjà trouvée pendant l'écoute, affinée ici) et repère de fin, attendu à
 *    l'écart nominal ±0,25 s ;
 * 2. dérive d'horloge : écart fin entre les deux repères (même forme : pente de phase de l'interspectre,
 *    [ClockDrift.delaySamples]) rapporté à l'écart nominal (≈ 35 s) → précision ≈ 0,01 ppm ; sans repère de fin,
 *    moyenne des estimations entre les deux balayages de chaque canal ;
 * 3. chaque canal analysé comme un point V1 ([PointAnalyzer] sur [StudioPlan.channelPlan]) à la position prédite
 *    par le plan et la dérive (fenêtre de ±0,25 s), avec compensation de la dérive connue : RSB par fréquence,
 *    cohérence des deux balayages (D23), saturation, gain du micro ;
 * 4. stéréo : niveau G − D sur 500 Hz–2 kHz (réponses non normalisées) ; délai D − G = écart des arrivées dans
 *    l'enregistrement moins l'écart nominal × (1 + dérive), affiné à une fraction d'échantillon par la pente de
 *    phase de l'interspectre des deux réponses (300 Hz–8 kHz, 10 ms autour du pic) ; polarité par le signe de
 *    la corrélation des réponses filtrées 200 Hz–2 kHz.
 */
class StudioAnalyzer(val plan: StudioPlan = StudioPlan(), val baseConfig: PointAnalysisConfig = PointAnalysisConfig()) {
    private val fs = plan.sampleRate
    private val channelPlan = plan.channelPlan()
    private fun sec(s: Double) = (s * fs).roundToInt()

    val detector: StudioMarkerDetector by lazy { StudioMarkerDetector(plan) }

    /** Durée à enregistrer après le pic du repère de début (fin du fichier, dérive de 100 ppm et marge comprises). */
    val recordAfterMarker: Int get() =
        ((plan.totalLength - plan.markerStart) * (1 + 1e-4)).roundToInt() + sec(0.5)

    /** Calculs qui ne dépendent que du plan (filtres inverses, tables de FFT), à lancer pendant l'écoute. */
    fun prepare() {
        detector.hop
        PointAnalyzer(channelPlan, baseConfig).prepare()
    }

    /**
     * @param recording enregistrement continu (−1 à 1).
     * @param markerHint position du pic du repère trouvée pendant l'écoute ([StudioMarkerDetector.scan]).
     */
    fun analyse(recording: DoubleArray, markerHint: Int, onProgress: (Double) -> Unit = {}): StudioPointAnalysis {
        val t0 = System.nanoTime()
        val start = detector.find(recording, markerHint - sec(0.3), markerHint + sec(0.3))
            ?: return failed(StudioIssue.NO_MARKER, markerHint, Double.NaN, t0)
        onProgress(0.1)
        val nominalEnd = (plan.endMarkerStart - plan.markerStart).toDouble()
        val endGuess = start.hit.index + nominalEnd.roundToInt()
        val end = if (endGuess + plan.markerLength <= recording.size)
            detector.find(recording, endGuess - sec(0.25), endGuess + sec(0.25)) else null
        var drift = 0.0
        var fromMarkers = false
        if (end != null) {
            val d = ClockDrift.delaySamples(
                start.raw, start.hit.index - start.windowStart, end.raw, end.hit.index - end.windowStart, fs,
            ) + (end.windowStart - start.windowStart)
            drift = (d / nominalEnd - 1.0) * 1e6
            fromMarkers = abs(drift) <= 1_000.0
            if (!fromMarkers) drift = 0.0
        }
        onProgress(0.2)

        // Positions prédites des balayages : arrivée du repère + écart nominal × (1 + dérive).
        val a = 1.0 + drift * 1e-6
        fun predicted(channel: Int) = start.hit.index + ((plan.sweepStart(channel, 0) - plan.markerStart) * a).roundToInt()
        fun analyseChannel(channel: Int, knownDrift: Double?): PointAnalysis {
            val cfg = baseConfig.copy(knownDriftPpm = knownDrift, compensateDrift = knownDrift == null)
            val playStart = predicted(channel) - channelPlan.sweepStart(0) - sec(0.25)
            return PointAnalyzer(channelPlan, cfg).analyse(recording, playStart)
        }
        var left = analyseChannel(0, if (fromMarkers) drift else null)
        onProgress(0.55)
        var right = analyseChannel(1, if (fromMarkers) drift else null)
        onProgress(0.9)
        if (!fromMarkers) {
            // Sans repère de fin : dérive des balayages (moyenne des canaux mesurés), puis seconde passe compensée.
            val est = listOfNotNull(left.takeIf { it.sweepResponses.isNotEmpty() }, right.takeIf { it.sweepResponses.isNotEmpty() })
                .map { it.clockDriftPpm }
            if (est.isNotEmpty()) {
                drift = est.average()
                left = if (left.sweepResponses.isNotEmpty()) analyseChannel(0, drift) else left
                right = if (right.sweepResponses.isNotEmpty()) analyseChannel(1, drift) else right
            }
        }

        val issues = mutableListOf<StudioIssue>()
        val leftSilent = PointProblem.NO_SIGNAL in left.problems
        val rightSilent = PointProblem.NO_SIGNAL in right.problems
        if (end == null && (rightSilent || !right.ok)) {
            issues += StudioIssue.INTERRUPTED
        } else {
            if (leftSilent) issues += StudioIssue.LEFT_SILENT
            if (rightSilent) issues += StudioIssue.RIGHT_SILENT
        }

        var delayMs = Double.NaN
        var level = Double.NaN
        var inverted = false
        var corr = 0.0
        if (!leftSilent && !rightSilent && left.impulses.isNotEmpty() && right.impulses.isNotEmpty()) {
            level = bandLevelDb(left) - bandLevelDb(right)
            val rel = relativeDelay(left.impulses[0], right.impulses[0], fs)
            inverted = rel.inverted
            corr = rel.correlation
            val recorded = (right.arrivals[0] - left.arrivals[0]) + rel.fractionSamples
            delayMs = (recorded - plan.leftToRight * (1.0 + drift * 1e-6)) * 1000.0 / fs
        }
        onProgress(1.0)
        return StudioPointAnalysis(
            left = left, right = right, issues = issues,
            markerIndex = start.hit.index, markerProminenceDb = start.hit.prominenceDb,
            endMarkerFound = end != null, driftPpm = drift, driftFromMarkers = fromMarkers,
            delayMs = delayMs, levelDiffDb = level, polarityInverted = inverted, polarityCorrelation = corr,
            analysisMs = (System.nanoTime() - t0) / 1_000_000,
        )
    }

    private fun failed(issue: StudioIssue, marker: Int, prominence: Double, t0: Long) = StudioPointAnalysis(
        left = null, right = null, issues = listOf(issue), markerIndex = marker, markerProminenceDb = prominence,
        endMarkerFound = false, driftPpm = 0.0, driftFromMarkers = false, delayMs = Double.NaN, levelDiffDb = Double.NaN,
        polarityInverted = false, polarityCorrelation = 0.0, analysisMs = (System.nanoTime() - t0) / 1_000_000,
    )

    /** Écart fin entre deux réponses impulsionnelles (b par rapport à a). */
    class RelativeDelay(
        /** Retard de b sur a au-delà de l'écart de leurs pics, en échantillons (fraction comprise). */
        val fractionSamples: Double,
        val inverted: Boolean,
        val correlation: Double,
    )

    companion object {
        /** Niveau moyen (dB re pleine échelle) sur 500 Hz–2 kHz de la moyenne en énergie des sweeps d'un canal. */
        fun bandLevelDb(a: PointAnalysis): Double {
            val r = if (a.sweepResponses.size == 1) a.sweepResponses[0] else SpatialAverage.average(a.sweepResponses).mean
            return r.meanDb(500.0, 2_000.0)
        }

        /**
         * Retard et polarité de [b] par rapport à [a] (réponses prises chacune à son pic) :
         * 1. réponses filtrées 200 Hz–2 kHz, corrélation normalisée sur ±1,5 ms ; le décalage au plus grand |c|
         *    donne la partie grossière, le signe de c la polarité relative ;
         * 2. affinage à une fraction d'échantillon par la pente de phase de l'interspectre (300 Hz–8 kHz,
         *    fenêtre de 10,7 ms commençant 2,7 ms avant le pic), après inversion de b si besoin.
         */
        fun relativeDelay(a: ImpulseResponse, b: ImpulseResponse, fs: Int): RelativeDelay {
            val bl = BandLimiter(200.0, 2_000.0, fs)
            val fa = bl.process(a.samples)
            val fb = BandLimiter(200.0, 2_000.0, fs).process(b.samples)
            val pre = (0.002 * fs).roundToInt()
            val len = (0.010 * fs).roundToInt()
            val maxLag = (0.0015 * fs).roundToInt()
            var best = 0
            var bestC = 0.0
            for (lag in -maxLag..maxLag) {
                var s = 0.0
                var ea = 0.0
                var eb = 0.0
                for (i in -pre until len) {
                    val x = at(fa, a.peakIndex + i)
                    val y = at(fb, b.peakIndex + i + lag)
                    s += x * y; ea += x * x; eb += y * y
                }
                val c = if (ea > 0 && eb > 0) s / sqrt(ea * eb) else 0.0
                if (abs(c) > abs(bestC)) { bestC = c; best = lag }
            }
            val inverted = bestC < 0
            val bs = if (inverted) DoubleArray(b.samples.size) { -b.samples[it] } else b.samples
            // delaySamples renvoie (pic b décalé − pic a) + correction fine : retard total de b sur a dans leurs
            // repères propres ; on retire l'écart des indices de pic pour ne garder que l'écart « au-delà des pics ».
            val total = ClockDrift.delaySamples(
                a.samples, a.peakIndex, bs, b.peakIndex + best, fs,
                length = 512, pre = 128, loHz = 300.0, hiHz = 8_000.0,
            )
            return RelativeDelay(total - (b.peakIndex - a.peakIndex), inverted, bestC)
        }

        private fun at(x: DoubleArray, i: Int) = if (i in x.indices) x[i] else 0.0
    }
}
