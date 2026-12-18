// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Sinus de test à niveau crête donné, avec fondus en cosinus surélevé contre les clics. */
object TestTone {
    fun generate(
        freqHz: Double,
        peakDbfs: Double,
        durationS: Double,
        sampleRate: Int = 48_000,
        fadeS: Double = 0.01,
    ): DoubleArray {
        require(freqHz > 0.0 && freqHz < sampleRate / 2.0)
        require(durationS > 0.0 && fadeS >= 0.0 && 2 * fadeS <= durationS)
        require(peakDbfs <= 0.0)
        val n = (durationS * sampleRate).roundToInt()
        val fadeLen = (fadeS * sampleRate).roundToInt()
        val amp = 10.0.pow(peakDbfs / 20.0)
        val w = 2.0 * PI * freqHz / sampleRate
        return DoubleArray(n) { i ->
            val pos = min(i, n - 1 - i)
            val g = if (fadeLen == 0 || pos >= fadeLen) 1.0 else 0.5 * (1.0 - cos(PI * pos / fadeLen))
            amp * g * sin(w * i)
        }
    }
}

/**
 * Mesure du niveau d'une sinusoïde de fréquence connue, bloc par bloc.
 *
 * Chaque bloc (40 ms par défaut, fenêtre de Hann) est projeté sur cos et sin à la fréquence
 * cherchée (Goertzel fenêtré). Le résultat est l'amplitude crête de la sinusoïde : un sinus à
 * −24 dBFS crête se lit −24 dBFS. Le bruit n'entre que dans la bande équivalente de la fenêtre
 * (1,5 / 0,04 s ≈ 38 Hz) : le bruit large bande, le ronflement secteur ou les voix hors 1 kHz
 * sont rejetés. Une dérive d'horloge (quelques centaines de ppm, soit < 1 Hz) ne change rien.
 *
 * La « puissance » d'un bloc est l'amplitude crête au carré (A²). Pour un bruit seul, sa moyenne
 * est la puissance de bruit dans la bande de la fenêtre, dans la même unité : les deux se
 * comparent et se soustraient directement.
 */
class ToneMeter(val freqHz: Double, val sampleRate: Int = 48_000, windowS: Double = 0.04) {
    val windowLength: Int = (windowS * sampleRate).roundToInt()
    private val wc = DoubleArray(windowLength)
    private val ws = DoubleArray(windowLength)
    private val norm: Double

    init {
        require(windowLength >= 16)
        var sum = 0.0
        val w = 2.0 * PI * freqHz / sampleRate
        for (i in 0 until windowLength) {
            val hann = 0.5 * (1.0 - cos(2.0 * PI * (i + 0.5) / windowLength))
            wc[i] = hann * cos(w * i)
            ws[i] = hann * sin(w * i)
            sum += hann
        }
        norm = 2.0 / sum
    }

    /** Amplitude crête au carré de la sinusoïde dans le bloc qui commence en [start]. */
    fun blockPower(x: DoubleArray, start: Int): Double {
        var re = 0.0
        var im = 0.0
        for (i in 0 until windowLength) {
            val v = x[start + i]
            re += v * wc[i]
            im += v * ws[i]
        }
        return (re * re + im * im) * norm * norm
    }

    /** Puissance de chaque bloc, blocs espacés de [hop] échantillons (bloc k = [k·hop, k·hop + fenêtre)). */
    fun profile(x: DoubleArray, hop: Int): DoubleArray {
        if (x.size < windowLength) return DoubleArray(0)
        val count = (x.size - windowLength) / hop + 1
        return DoubleArray(count) { blockPower(x, it * hop) }
    }

    /** Niveau crête (dBFS) de la sinusoïde entre [from] et [to], moyenne d'énergie de blocs. */
    fun levelDbfs(x: DoubleArray, from: Int = 0, to: Int = x.size): Double {
        require(to - from >= windowLength)
        val hop = windowLength / 4
        var s = 0.0
        var n = 0
        var k = from
        while (k + windowLength <= to) { s += blockPower(x, k); n++; k += hop }
        return ToneLinearity.powerToDb(s / n)
    }
}

/**
 * Test de linéarité du micro (US-02) : 1 kHz joué à −24 puis −12 dBFS crête, l'écart capté doit
 * valoir 12 dB ± 0,5 dB (spec). Tout le calcul est ici ; l'appli ne fait que jouer et enregistrer.
 */
object ToneLinearity {

    enum class Verdict { LINEAR, LIMITER_DETECTED, TOO_QUIET, CLIPPING, INCONCLUSIVE }

    /**
     * Séquence jouée : silence initial (le lien Bluetooth se réveille pendant ce silence, et le
     * bruit de fond est mesuré), tonalité basse, silence, tonalité haute, court silence final.
     * Tonalités de 2 s : après 0,2 s d'attente, il reste 1,7 s d'analyse, assez pour voir un
     * contrôle de gain lent dériver.
     */
    data class Schedule(
        val sampleRate: Int = 48_000,
        val freqHz: Double = 1_000.0,
        val lowPeakDbfs: Double = -24.0,
        val highPeakDbfs: Double = -12.0,
        val leadSilenceS: Double = 1.5,
        val toneS: Double = 2.0,
        val gapS: Double = 0.5,
        val tailSilenceS: Double = 0.3,
        val fadeS: Double = 0.01,
    ) {
        val expectedStepDb get() = highPeakDbfs - lowPeakDbfs
        val lowStartS get() = leadSilenceS
        val highStartS get() = leadSilenceS + toneS + gapS
        val totalS get() = leadSilenceS + 2 * toneS + gapS + tailSilenceS

        private fun n(s: Double) = (s * sampleRate).roundToInt()

        /** Signal complet à jouer (mono). */
        fun playback(): DoubleArray {
            val out = DoubleArray(n(totalS))
            TestTone.generate(freqHz, lowPeakDbfs, toneS, sampleRate, fadeS).copyInto(out, n(lowStartS))
            TestTone.generate(freqHz, highPeakDbfs, toneS, sampleRate, fadeS).copyInto(out, n(highStartS))
            return out
        }
    }

    /** Mesure d'une tonalité sur sa partie centrale. */
    data class ToneStats(
        /** Niveau crête de la sinusoïde, bruit de bande soustrait (dBFS). */
        val levelDbfs: Double,
        /** Rapport à la puissance de bruit dans la même bande (dB). */
        val snrDb: Double,
        /** Variation du niveau entre début et fin de la partie analysée (dB, régression linéaire). */
        val driftDb: Double,
        /** Écart type des niveaux de blocs autour de la droite de régression (dB). */
        val roughnessDb: Double,
        /** Dérive admise compte tenu du bruit (dB). */
        val driftLimitDb: Double,
        /** Irrégularité admise compte tenu du bruit (dB). */
        val roughnessLimitDb: Double,
    )

    data class Analysis(
        val verdict: Verdict,
        /** Explication courte (journal de diagnostic). */
        val reason: String,
        val tonesFound: Boolean,
        val low: ToneStats,
        val high: ToneStats,
        val deltaDb: Double,
        /** Bruit de fond large bande (RMS, dBFS) avant les sons. */
        val noiseFloorDbfs: Double,
        /** Bruit de fond dans la bande de mesure autour de 1 kHz, même unité que les niveaux (dBFS). */
        val noiseInBandDbfs: Double,
        /** Pic d'échantillon sur la zone des tonalités (enregistrement entier si non trouvées), dBFS. */
        val peakDbfs: Double,
        /** Retard entre l'ordre de lecture et l'arrivée du son au micro (s). */
        val latencyS: Double,
        /** Niveau 1 kHz dans le silence entre les tonalités (dBFS). */
        val gapLevelDbfs: Double,
    )

    /** Pic au-dessus duquel la capture est jugée saturée (spec). */
    const val CLIP_DBFS = -3.0

    /**
     * Rapport signal sur bruit minimal de la tonalité basse dans la bande. À 20 dB, même si le
     * bruit de fond remonte de 6 dB pendant la tonalité (pas, ventilation), l'erreur de niveau
     * reste sous 10·log10(1 + 10^−1,4) ≈ 0,17 dB, et les fluctuations aléatoires moyennées sur
     * 1,7 s sont sous 0,05 dB : on garde l'essentiel de la tolérance de ± 0,5 dB pour le micro.
     * À 10 dB, une simple variation de 3 dB du bruit fausserait déjà le niveau de 0,8 dB.
     */
    const val MIN_SNR_DB = 20.0

    /** En dessous, la tonalité haute n'est pas considérée comme trouvée. */
    const val DETECT_SNR_DB = 10.0

    /**
     * Dérive minimale signalée comme contrôle de gain actif sur 1,7 s. Un AGC qui bouge de 0,5 dB
     * en 1,7 s fausse un sweep de 6 s de près de 2 dB. Une chaîne linéaire dérive de moins de
     * 0,05 dB à 30 dB de rapport signal sur bruit.
     */
    const val MAX_DRIFT_DB = 0.5

    /** Irrégularité au-delà de laquelle la mesure est perturbée (coupure Bluetooth, bruit, mouvement). */
    const val MAX_ROUGHNESS_DB = 1.5

    /** Le silence entre les tonalités doit être au moins à ce nombre de dB sous la tonalité basse. */
    const val MIN_GAP_DROP_DB = 6.0

    // Pas d'analyse et marges dans chaque tonalité.
    private const val HOP_S = 0.01
    private const val CORE_SKIP_START_S = 0.2
    private const val CORE_SKIP_END_S = 0.1
    private const val NOISE_START_S = 0.15
    private const val NOISE_MARGIN_S = 0.05

    fun powerToDb(p: Double) = 10.0 * log10(max(p, 1e-15))

    /**
     * Analyse un enregistrement.
     *
     * @param playStartSample position dans l'enregistrement où la lecture a été lancée (borne basse :
     *   le son ne peut pas arriver avant). Le bruit de fond est mesuré de 0,15 s jusqu'au début
     *   prévu de la tonalité basse, la latence (Bluetooth : 100 à 300 ms, parfois plus) étant inconnue.
     * @param maxLatencyS retard maximal cherché.
     */
    fun analyse(
        recording: DoubleArray,
        schedule: Schedule = Schedule(),
        playStartSample: Int = 0,
        maxLatencyS: Double = 1.2,
    ): Analysis {
        val fs = schedule.sampleRate
        val meter = ToneMeter(schedule.freqHz, fs)
        val w = meter.windowLength
        val hop = (HOP_S * fs).roundToInt()
        val p = meter.profile(recording, hop)
        val prefix = DoubleArray(p.size + 1).also { for (i in p.indices) it[i + 1] = it[i] + p[i] }
        fun mean(a: Int, b: Int): Double = if (b <= a) 0.0 else (prefix[b] - prefix[a]) / (b - a)
        fun blocksS(s: Double) = (s * fs / hop).roundToInt()

        // Bruit de fond, avant toute arrivée possible du son.
        val nominalLow = playStartSample + (schedule.lowStartS * fs).roundToInt()
        val noiseFrom = (NOISE_START_S * fs).roundToInt()
        val noiseTo = min(nominalLow - (NOISE_MARGIN_S * fs).roundToInt(), recording.size)
        val noiseOk = noiseTo - noiseFrom >= 4 * w
        val noiseFloorDbfs = if (noiseOk) MeasurementChecks.rmsDbfs(recording, noiseFrom, noiseTo) else -150.0
        val kNoiseA = (noiseFrom + hop - 1) / hop
        val kNoiseB = (noiseTo - w) / hop + 1
        val noiseP = if (noiseOk) mean(kNoiseA, kNoiseB) else 1e-15
        val wholePeak = MeasurementChecks.peakDbfs(recording)

        // Recherche de la latence : modèle « deux tonalités » glissé sur le profil d'énergie à 1 kHz.
        // La somme est maximale quand la tonalité haute (16 fois plus d'énergie) est bien alignée.
        val nTone = ((schedule.toneS * fs - w) / hop).toInt() + 1
        val offHigh = blocksS(schedule.toneS + schedule.gapS)
        val bFrom = max(0, (nominalLow - (NOISE_MARGIN_S * fs).roundToInt()) / hop)
        val bTo = min((nominalLow + (maxLatencyS * fs).roundToInt()) / hop, p.size - (offHigh + nTone))
        if (!noiseOk || bTo < bFrom) {
            val none = ToneStats(-150.0, 0.0, 0.0, 0.0, MAX_DRIFT_DB, MAX_ROUGHNESS_DB)
            return Analysis(
                if (wholePeak > CLIP_DBFS) Verdict.CLIPPING else Verdict.INCONCLUSIVE,
                "enregistrement trop court", false, none, none, 0.0, noiseFloorDbfs, powerToDb(noiseP), wholePeak, 0.0, -150.0,
            )
        }
        var best = bFrom
        var bestScore = -1.0
        for (b in bFrom..bTo) {
            val score = mean(b, b + nTone) + mean(b + offHigh, b + offHigh + nTone)
            if (score > bestScore) { bestScore = score; best = b }
        }
        val startSample = best * hop
        val latencyS = (startSample - nominalLow).toDouble() / fs

        // Partie centrale de chaque tonalité.
        val coreA = blocksS(CORE_SKIP_START_S)
        val coreB = ((schedule.toneS - CORE_SKIP_END_S) * fs - w).toInt() / hop + 1
        val low = toneStats(p, best + coreA, best + coreB, noiseP, hop, fs, w)
        val high = toneStats(p, best + offHigh + coreA, best + offHigh + coreB, noiseP, hop, fs, w)
        val delta = high.levelDbfs - low.levelDbfs
        val gapA = best + blocksS(schedule.toneS + 0.15)
        val gapB = best + ((schedule.toneS + schedule.gapS - 0.05) * fs - w).toInt() / hop + 1
        val gapDb = powerToDb(mean(gapA, gapB))

        val spanFrom = max(0, startSample - (NOISE_MARGIN_S * fs).roundToInt())
        val spanTo = min(recording.size, startSample + ((schedule.highStartS - schedule.lowStartS + schedule.toneS + 0.3) * fs).roundToInt())
        val spanPeak = MeasurementChecks.peakDbfs(recording.copyOfRange(spanFrom, spanTo))

        val found = high.snrDb >= DETECT_SNR_DB
        val (verdict, reason) = when {
            !found && wholePeak > CLIP_DBFS -> Verdict.CLIPPING to "tonalités non trouvées, enregistrement saturé"
            // Aucun 1 kHz capté sans saturation : le son n'arrive pas au micro (volume trop bas, enceinte éteinte).
            !found -> Verdict.TOO_QUIET to "aucun 1 kHz détecté (%.1f dB au-dessus du bruit)".format(high.snrDb)
            spanPeak > CLIP_DBFS -> Verdict.CLIPPING to "pic %.1f dBFS > %.0f dBFS".format(spanPeak, CLIP_DBFS)
            low.snrDb < MIN_SNR_DB -> Verdict.TOO_QUIET to "tonalité basse %.1f dB au-dessus du bruit (< %.0f)".format(low.snrDb, MIN_SNR_DB)
            gapDb > low.levelDbfs - MIN_GAP_DROP_DB -> Verdict.INCONCLUSIVE to "le 1 kHz ne s'arrête pas entre les tonalités"
            delta < -3.0 || delta > 2 * schedule.expectedStepDb - 4.0 -> Verdict.INCONCLUSIVE to "écart incohérent %.2f dB".format(delta)
            abs(low.driftDb) > low.driftLimitDb || abs(high.driftDb) > high.driftLimitDb ->
                Verdict.LIMITER_DETECTED to "gain qui dérive : %.2f dB (basse), %.2f dB (haute)".format(low.driftDb, high.driftDb)
            low.roughnessDb > low.roughnessLimitDb || high.roughnessDb > high.roughnessLimitDb ->
                Verdict.INCONCLUSIVE to "niveau instable : %.2f / %.2f dB".format(low.roughnessDb, high.roughnessDb)
            MeasurementChecks.isLinear(low.levelDbfs, high.levelDbfs, schedule.expectedStepDb) ->
                Verdict.LINEAR to "écart %.2f dB".format(delta)
            else -> Verdict.LIMITER_DETECTED to "écart %.2f dB au lieu de %.0f".format(delta, schedule.expectedStepDb)
        }
        return Analysis(verdict, reason, found, low, high, delta, noiseFloorDbfs, powerToDb(noiseP), if (found) spanPeak else wholePeak, latencyS, gapDb)
    }

    private fun toneStats(p: DoubleArray, a: Int, b: Int, noiseP: Double, hop: Int, fs: Int, w: Int): ToneStats {
        val n = b - a
        var meanP = 0.0
        for (k in a until b) meanP += p[k]
        meanP /= n
        val toneP = max(meanP - noiseP, 1e-15)
        val snr = powerToDb(toneP) - powerToDb(noiseP)

        // Régression linéaire du niveau (dB) en fonction du temps.
        val tMean = (n - 1) / 2.0
        var yMean = 0.0
        for (k in a until b) yMean += powerToDb(p[k])
        yMean /= n
        var sxy = 0.0
        var sxx = 0.0
        for (k in a until b) {
            val t = (k - a) - tMean
            sxy += t * (powerToDb(p[k]) - yMean)
            sxx += t * t
        }
        val slope = if (sxx > 0) sxy / sxx else 0.0
        var res = 0.0
        for (k in a until b) {
            val r = powerToDb(p[k]) - (yMean + slope * ((k - a) - tMean))
            res += r * r
        }
        val roughness = sqrt(res / max(n - 2, 1))
        val drift = slope * (n - 1)

        // Fluctuation attendue d'un bloc due au bruit seul : 8,686 · √(Pb / 2Ps) dB.
        val sigma = 8.686 * sqrt(noiseP / (2.0 * toneP))
        // Blocs de Hann recouvrants : environ un bloc indépendant par demi-fenêtre.
        val nIndep = max(2.0, n * hop / (w / 2.0))
        val driftLimit = max(MAX_DRIFT_DB, 4.0 * sigma * sqrt(12.0 / nIndep))
        val roughLimit = max(MAX_ROUGHNESS_DB, 3.0 * sigma)
        return ToneStats(powerToDb(toneP), snr, drift, roughness, driftLimit, roughLimit)
    }
}
