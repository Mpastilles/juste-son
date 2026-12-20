// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.abs
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PointAnalyzerTest {

    /** Plus grand écart (dB) entre la réponse mesurée et la vraie, normalisées, sur [lo, hi]. */
    private fun maxError(a: PointAnalysis, sc: PointScenario, lo: Double = 40.0, hi: Double = 16_000.0): Pair<Double, Double> {
        val truth = FrequencyResponse(a.freqs, DoubleArray(a.freqs.size) { sc.trueDb(a.freqs[it]) }).normalized()
        var worst = 0.0
        var at = 0.0
        for (i in a.freqs.indices) {
            if (a.freqs[i] < lo || a.freqs[i] > hi) continue
            val d = abs(a.levelDb[i] - truth.db[i])
            if (d > worst) { worst = d; at = a.freqs[i] }
        }
        return worst to at
    }

    private fun analyse(sc: PointScenario, rec: DoubleArray = sc.record(), cfg: PointAnalysisConfig = PointAnalysisConfig()) =
        PointAnalyzer(sc.plan, cfg).analyse(rec, sc.playStartIndex)

    @Test
    fun chaineCompleteRetrouveLaReponseQuelleQueSoitLaLatence() {
        for (latency in listOf(0.4, 0.97, 1.2)) {
            val sc = PointScenario(latencyS = latency)
            val a = analyse(sc)
            val (err, at) = maxError(a, sc)
            println("latence ${latency * 1000} ms : ${a.summary()} erreurMax=$err dB à $at Hz")
            assertTrue(a.ok, a.message)
            assertTrue(err < 0.5, "latence $latency s : écart $err dB à $at Hz")
            // Le pic arrive juste après le début du sweep (retard de groupe de l'enceinte : quelques ms).
            assertEquals(latency * 1000, a.latencyMs, 5.0)
            assertTrue(abs(a.clockDriftPpm) < 1.0, "dérive ${a.clockDriftPpm} ppm")
            assertTrue(abs(a.warpMs.single()) < 0.05, "déformation ${a.warpMs.single()} ms")
        }
    }

    /**
     * Écart de fréquence d'échantillonnage CONSTANT (vrai écart d'horloge, ou 48 000 contre 48 130 Hz) :
     * estimé à 1 ppm près ; la réponse reste juste sans compensation (fenêtre de 40 ms avant le pic)
     * jusqu'à ±3 000 ppm, et avec la compensation (sweep étiré), qui reste disponible.
     */
    @Test
    fun ecartDeFrequenceDEchantillonnageConstant() {
        for (ppm in listOf(-3_000.0, -200.0, -50.0, 50.0, 200.0, 3_000.0)) {
            val sc = PointScenario(latencyS = 0.8, driftPpm = ppm)
            val rec = sc.record()
            val a = analyse(sc, rec)
            val (err, at) = maxError(a, sc)
            val comp = analyse(sc, rec, PointAnalysisConfig(compensateDrift = true))
            val (errComp, atComp) = maxError(comp, sc)
            println("écart constant $ppm ppm : estimé ${a.clockDriftPpm} ppm, erreur $err dB à $at Hz, compensé $errComp dB à $atComp Hz")
            assertEquals(ppm, a.clockDriftPpm, 1.0)
            assertTrue(a.ok, a.message)
            assertTrue(err < 0.5, "$ppm ppm : écart $err dB à $at Hz")
            assertTrue(comp.driftCompensated && comp.ok, comp.message)
            assertTrue(errComp < 0.5, "$ppm ppm compensé : écart $errComp dB à $atComp Hz")
            // Même cadence pendant les deux sweeps : leurs réponses ont la même forme.
            assertTrue(abs(a.warpMs.single()) < 0.1, "déformation ${a.warpMs.single()} ms")
        }
    }

    /**
     * Cas des mesures réelles (Bose Solo en A2DP, sprint 2) : cadence de lecture qui varie au cours
     * de la mesure (≈ 2 800 ppm pendant le premier sweep, 500 ppm pendant le second) et ≈ 1 000
     * échantillons de plus entre les sweeps. La réponse reste juste, le point est accepté, et la
     * déformation entre sweeps est signalée.
     */
    @Test
    fun cadenceVariableCommeEnBluetooth() {
        val rate = { t: Double -> if (t < 9.5) 2_800.0 else if (t > 11.0) 500.0 else 2_800.0 - (t - 9.5) / 1.5 * 2_300.0 }
        val sc = PointScenario(latencyS = 0.5, ratePpmAt = rate, gaps = listOf(9.8 to 0.01))
        val a = analyse(sc)
        val (err, at) = maxError(a, sc)
        println("cadence variable : ${a.summary()} erreurMax=$err dB à $at Hz")
        assertTrue(a.ok, a.message)
        assertTrue(err < 0.5, "écart $err dB à $at Hz")
        assertTrue(a.clockDriftPpm in 1_000.0..4_500.0, "cadence moyenne ${a.clockDriftPpm} ppm")
        // Cadence plus lente pendant le second sweep : son aigu arrive plus tôt que dans le premier.
        assertTrue(a.warpMs.single() < -2.0, "déformation ${a.warpMs.single()} ms")
        assertTrue(a.sweepMismatchDb < 0.5, a.summary())
    }

    /** Trou de lecture de 50 ms pendant le second sweep (vers 200–400 Hz) : le point est à refaire. */
    @Test
    fun trouDeLecturePendantUnSweep() {
        val sc = PointScenario(latencyS = 0.5, gaps = listOf(13.0 to 0.05))
        val a = analyse(sc)
        println("trou de 50 ms dans le sweep 2 : ${a.summary()}")
        assertTrue(PointProblem.SWEEPS_MISMATCH in a.problems, a.summary())
        assertTrue(a.mismatchAtHz in 150.0..700.0, "écart à ${a.mismatchAtHz} Hz")
    }

    /** Trou de lecture dans le silence entre deux sweeps : sans effet sur la réponse. */
    @Test
    fun trouDeLectureEntreDeuxSweeps() {
        val sc = PointScenario(latencyS = 0.5, gaps = listOf(9.6 to 0.021))
        val a = analyse(sc)
        val (err, at) = maxError(a, sc)
        assertTrue(a.ok, a.message)
        assertTrue(err < 0.5, "écart $err dB à $at Hz")
        // 21 ms sur 7,5 s : la « dérive » apparente vaut 2 800 ppm, mais les sweeps gardent la même forme.
        assertEquals(2_800.0, a.clockDriftPpm, 30.0)
        assertTrue(abs(a.warpMs.single()) < 0.1, "déformation ${a.warpMs.single()} ms")
    }

    @Test
    fun saturationDetectee() {
        val sc = PointScenario(gain = 3.0)
        val rec = sc.record().map { it.coerceIn(-1.0, 1.0) }.toDoubleArray()
        val a = analyse(sc, rec)
        assertTrue(PointProblem.CLIPPING in a.problems, a.summary())
        assertTrue(a.message.contains("Baissez le volume"), a.message)
        // Les mêmes chiffres, en données, pour l'écrire dans une autre langue.
        assertEquals(a.problems, a.messageArgs.problems)
        assertEquals(a.peakDbfs, a.messageArgs.peakDbfs)
        assertEquals(a.message, PointAnalyzer.message(a.messageArgs))
    }

    @Test
    fun signalSurBruitInsuffisant() {
        val a = analyse(PointScenario(whiteNoiseRms = 2e-2))
        println("bruit blanc fort : ${a.summary()}\n  rsb ${a.snrSummary()}")
        assertTrue(PointProblem.LOW_SNR in a.problems, a.summary())
        assertTrue(a.snrDb in 5.0..20.0, a.summary())
        assertTrue(a.message.contains("Montez le volume"), a.message)
        assertTrue(a.message.contains("20 dB nécessaires"), a.message)
    }

    /**
     * Grondement grave fort (ventilation, trafic) : l'ancien critère (40 dB en large bande) faisait
     * échouer le point. Le RSB par fréquence ne le compte que sous 100 Hz : le point est accepté,
     * le grave est marqué peu fiable (bande fiable qui commence plus haut).
     */
    @Test
    fun grondementGraveNeFaitPasEchouer() {
        val sc = PointScenario()
        val rec = sc.record()
        // Grondement sous 40 Hz (filtre d'ordre 8), −34 dBFS efficaces.
        val rnd = kotlin.random.Random(5)
        var rumble = DoubleArray(rec.size) { PointScenario.gaussian(rnd) }
        repeat(2) { for (q in doubleArrayOf(0.5412, 1.3066)) rumble = Biquad(BandLimiter.lowPass(40.0, q, 48_000)).process(rumble) }
        val rms = kotlin.math.sqrt(rumble.sumOf { it * it } / rumble.size)
        for (i in rec.indices) rec[i] += 0.02 * rumble[i] / rms
        val a = analyse(sc, rec)
        println("grondement : ${a.summary()}\n  rsb ${a.snrSummary()}")
        assertTrue(a.broadbandSnrDb < 40.0, "le cas doit échouer à l'ancien critère : ${a.broadbandSnrDb} dB")
        assertTrue(PointProblem.LOW_SNR !in a.problems, a.summary())
        assertTrue(a.reliableLowHz > 40.0 && a.reliableLowHz < 100.0, "bande fiable dès ${a.reliableLowHz} Hz")
        val (err, at) = maxError(a, sc, lo = a.reliableLowHz)
        assertTrue(err < 0.5, "écart $err dB à $at Hz dans la bande fiable")
    }

    /** Le bruit prévu (spectre du bruit × filtre inverse × fenêtre) est celui de la réponse mesurée. */
    @Test
    fun bruitDeLaReponsePrevuParLeSpectreDuBruit() {
        val sc = PointScenario(whiteNoiseRms = 3e-3, rumbleRms = 0.0)
        val rec = sc.record()
        val a = analyse(sc, rec)
        // Erreur réelle de chaque sweep face à la vérité : bruit seul (la chaîne est connue).
        val truth = DoubleArray(a.freqs.size) { FrequencyResponse.dbToPower(sc.trueDb(a.freqs[it])) }
        val errPower = DoubleArray(a.freqs.size)
        for (r in a.sweepResponses) {
            for (i in a.freqs.indices) {
                val p = FrequencyResponse.dbToPower(r.db[i])
                // |H + N|² − |H|² a pour moyenne |N|² ; on lisse sur 1 octave pour avoir une estimation stable.
                errPower[i] += (p - truth[i]).let { it * it } / a.sweepResponses.size
            }
        }
        // Pour |N| ≪ |H| : E[(|H+N|² − |H|²)²] = 2|H|²·E|N|², d'où E|N|² estimé.
        val noiseDb = DoubleArray(a.freqs.size) { FrequencyResponse.powerToDb(errPower[it] / (2 * truth[it])) }
        // Bruit et réponse lissés séparément (en puissance) sur 1 octave.
        val noiseSmooth = Smoothing.fractionalOctave(FrequencyResponse(a.freqs, noiseDb), 1.0)
        val truthSmooth = Smoothing.fractionalOctave(FrequencyResponse(a.freqs, DoubleArray(a.freqs.size) { FrequencyResponse.powerToDb(truth[it]) }), 1.0)
        val measuredSnr = FrequencyResponse(a.freqs, DoubleArray(a.freqs.size) { truthSmooth.db[it] - noiseSmooth.db[it] })
        val predicted = Smoothing.fractionalOctave(FrequencyResponse(a.freqs, a.snrByFreqDb), 1.0)
        for (f in listOf(200.0, 500.0, 1_000.0, 2_000.0, 5_000.0)) {
            val m = measuredSnr.valueAt(f)
            val p = predicted.valueAt(f)
            println("RSB à $f Hz : prévu $p dB, mesuré $m dB")
            assertEquals(m, p, 3.0, "RSB à $f Hz")
        }
    }

    @Test
    fun bruitParasitePendantUnSweep() {
        val sc = PointScenario()
        val rec = sc.record()
        val clean = analyse(sc, rec)
        // Cri ou porte claquée : 0,4 s de bruit (300 Hz–3 kHz) 10 dB au-dessus du sweep capté,
        // au milieu du second sweep.
        val rnd = kotlin.random.Random(3)
        val burst = DoubleArray(19_200) { PointScenario.gaussian(rnd) * 0.3 }
        val filtered = BandLimiter(300.0, 3_000.0, 48_000).process(burst)
        val at = clean.arrivals[1] + 3 * 48_000
        for (i in filtered.indices) rec[at + i] += filtered[i]
        val a = analyse(sc, rec)
        assertTrue(PointProblem.SWEEPS_MISMATCH in a.problems || PointProblem.LOW_SNR in a.problems, a.summary())
        assertTrue(a.message.contains("immobile") || a.message.contains("silence"), a.message)
    }

    @Test
    fun gainQuiBougeEntreAvantEtApres() {
        val sc = PointScenario()
        val rec = sc.record()
        val clean = analyse(sc, rec)
        assertTrue(PointProblem.GAIN_MOVED !in clean.problems, clean.summary())
        // Le gain du micro remonte de 1,5 dB après le dernier sweep (cas vu au sprint 1).
        val from = clean.arrivals.last() + sc.plan.sweepLength + 4_800
        val g = 10.0.pow(1.5 / 20)
        for (i in from until rec.size) rec[i] *= g
        val a = analyse(sc, rec)
        assertTrue(PointProblem.GAIN_MOVED in a.problems, a.summary())
        assertEquals(1.5, a.noiseAfterDbfs - a.noiseBeforeDbfs, 0.2)
        assertTrue(a.message.contains("augmenté de 1,5 dB"), a.message)
    }

    @Test
    fun aucunSweepDetecte() {
        val a = analyse(PointScenario(gain = 0.0))
        assertEquals(listOf(PointProblem.NO_SIGNAL), a.problems)
        assertTrue(a.message.contains("allumée"), a.message)
        // Silence numérique total : même verdict, sans exception.
        val sc = PointScenario()
        val b = PointAnalyzer(sc.plan).analyse(DoubleArray(sc.record().size), sc.playStartIndex)
        assertEquals(listOf(PointProblem.NO_SIGNAL), b.problems)
    }

    @Test
    fun unSeulSweepEtLatenceInconnue() {
        // Index de lecture inconnu (0) : la latence vue est alors 0,25 s + latence Bluetooth.
        val plan = SweepPlan(sweepsPerPoint = 1)
        val sc = PointScenario(plan = plan, latencyS = 1.0)
        val a = PointAnalyzer(plan).analyse(sc.record(), playStartIndex = 0)
        assertTrue(a.ok, a.message)
        assertEquals(1250.0, a.latencyMs, 5.0)
        assertTrue(maxError(a, sc).first < 0.5)
    }

    @Test
    fun troisSweeps() {
        // Nombre impair : deux sweeps déconvolués ensemble, le troisième seul.
        val plan = SweepPlan(sweepsPerPoint = 3, sweepDurationS = 4.0)
        val sc = PointScenario(plan = plan, latencyS = 0.7, driftPpm = 120.0)
        val a = analyse(sc)
        assertTrue(a.ok, a.message)
        assertEquals(120.0, a.clockDriftPpm, 1.0)
        assertEquals(3, a.arrivals.size)
        assertTrue(maxError(a, sc).first < 0.5)
    }

    @Test
    fun dureeDAnalyse() {
        val sc = PointScenario()
        val rec = sc.record()
        PointAnalyzer(sc.plan).analyse(rec, sc.playStartIndex) // échauffement de la JVM, filtre inverse en mémoire
        val runs = 3
        var total = 0L
        repeat(runs) { total += PointAnalyzer(sc.plan).analyse(rec, sc.playStartIndex).analysisMs }
        println("analyse d'un point (2 sweeps de 6 s, ${rec.size} échantillons) : ${total / runs} ms sur JVM")
        assertTrue(total / runs < 3_000)
    }
}
