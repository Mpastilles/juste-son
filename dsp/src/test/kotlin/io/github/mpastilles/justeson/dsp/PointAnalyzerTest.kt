// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.abs
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PointAnalyzerTest {

    /** Largest deviation (dB) between the measured and the true response, normalized, over [lo, hi]. */
    private fun maxError(a: PointAnalysis, sc: PointScenario, lo: Double = 40.0, hi: Double = 16_000.0): Pair<Double, Double> {
        val truth = FrequencyResponse(a.freqs, DoubleArray(a.freqs.size) { sc.trueCellDb(a.freqs[it]) }).normalized()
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
            // The peak arrives just after the start of the sweep (group delay of the speaker: a few ms).
            assertEquals(latency * 1000, a.latencyMs, 5.0)
            assertTrue(abs(a.clockDriftPpm) < 1.0, "dérive ${a.clockDriftPpm} ppm")
            assertTrue(abs(a.warpMs.single()) < 0.05, "déformation ${a.warpMs.single()} ms")
        }
    }

    /**
     * CONSTANT sample rate deviation (true clock deviation, or 48,000 against 48,130 Hz):
     * estimated within 1 ppm; the response stays correct without compensation (40 ms window before the peak)
     * up to ±3,000 ppm, and with the compensation (stretched sweep), which remains available.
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
            // Same rate during both sweeps: their responses have the same shape.
            assertTrue(abs(a.warpMs.single()) < 0.1, "déformation ${a.warpMs.single()} ms")
        }
    }

    /**
     * Case of the real measurements (Bose Solo over A2DP, sprint 2): playback rate that varies during
     * the measurement (≈ 2,800 ppm during the first sweep, 500 ppm during the second) and ≈ 1,000
     * extra samples between the sweeps. The response stays correct, the point is accepted, and the
     * deformation between sweeps is reported.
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
        // Slower rate during the second sweep: its treble arrives earlier than in the first.
        assertTrue(a.warpMs.single() < -2.0, "déformation ${a.warpMs.single()} ms")
        assertTrue(a.sweepMismatchDb < 0.5, a.summary())
    }

    /** 50 ms playback gap during the second sweep (around 200–400 Hz): the point must be redone. */
    @Test
    fun trouDeLecturePendantUnSweep() {
        val sc = PointScenario(latencyS = 0.5, gaps = listOf(13.0 to 0.05))
        val a = analyse(sc)
        println("trou de 50 ms dans le sweep 2 : ${a.summary()}")
        assertTrue(PointProblem.SWEEPS_MISMATCH in a.problems, a.summary())
        assertTrue(a.mismatchAtHz in 150.0..700.0, "écart à ${a.mismatchAtHz} Hz")
    }

    /** Playback gap in the silence between two sweeps: no effect on the response. */
    @Test
    fun trouDeLectureEntreDeuxSweeps() {
        val sc = PointScenario(latencyS = 0.5, gaps = listOf(9.6 to 0.021))
        val a = analyse(sc)
        val (err, at) = maxError(a, sc)
        assertTrue(a.ok, a.message)
        assertTrue(err < 0.5, "écart $err dB à $at Hz")
        // 21 ms over 7.5 s: the apparent "drift" is 2,800 ppm, but the sweeps keep the same shape.
        assertEquals(2_800.0, a.clockDriftPpm, 30.0)
        assertTrue(abs(a.warpMs.single()) < 0.1, "déformation ${a.warpMs.single()} ms")
    }

    @Test
    fun saturationDetectee() {
        val sc = PointScenario(gain = 3.0)
        val rec = sc.record().map { it.coerceIn(-1.0, 1.0) }.toDoubleArray()
        val a = analyse(sc, rec)
        assertTrue(PointProblem.CLIPPING in a.problems, a.summary())
        // Since 20/12/2026: never change the volume between the points; lower it and start the whole measurement again.
        assertTrue(a.message.contains("baissez-le, puis recommencez toute la mesure"), a.message)
        // The same figures, as data, to write it in another language.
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
        // Since 20/12/2026: silence first, without touching the volume; raising it means starting the whole measurement again.
        assertTrue(a.message.contains("sans toucher au volume"), a.message)
        assertTrue(a.message.contains("20 dB nécessaires"), a.message)
    }

    /**
     * Strong low rumble (ventilation, traffic): the old criterion (40 dB wideband) made
     * the point fail. The per-frequency SNR only counts it below 100 Hz: the point is accepted,
     * the bass is marked unreliable (reliable band starting higher).
     */
    @Test
    fun grondementGraveNeFaitPasEchouer() {
        val sc = PointScenario()
        val rec = sc.record()
        // Rumble below 40 Hz (8th-order filter), −34 dBFS rms.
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

    /** The predicted noise (noise spectrum × inverse filter × window) is that of the measured response. */
    @Test
    fun bruitDeLaReponsePrevuParLeSpectreDuBruit() {
        val sc = PointScenario(whiteNoiseRms = 3e-3, rumbleRms = 0.0)
        val rec = sc.record()
        val a = analyse(sc, rec)
        // Noise really present in the response of each sweep: the deconvolution is linear, so it is the response of the
        // recording minus the same one without noise, in the same window.
        val silent = PointScenario(whiteNoiseRms = 0.0, rumbleRms = 0.0).record()
        val noiseOnly = DoubleArray(rec.size) { rec[it] - silent[it] }
        val truth = DoubleArray(a.freqs.size) { FrequencyResponse.dbToPower(sc.trueCellDb(a.freqs[it])) }
        val c = PointAnalysisConfig()
        val inverse = SweepInverse.cached(sc.plan.sweep, 524_288)
        val noise = SpatialAverage.average(a.arrivals.map { arrival ->
            val from = arrival - 28_800
            val raw = inverse.deconvolve(noiseOnly, from, 412_800)
            FrequencyResponse.fromImpulse(Deconvolution.extractAt(raw, sc.fs, arrival - from, c.irPreMs, c.irFadeInMs, c.irLengthMs), a.freqs)
        }).mean
        val noiseDb = noise.db
        // Noise and response smoothed separately (as power) over 1 octave.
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
        // Shout or slammed door: 0.4 s of noise (300 Hz–3 kHz) 10 dB above the captured sweep,
        // in the middle of the second sweep.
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
        // The microphone gain rises by 1.5 dB after the last sweep (case seen in sprint 1).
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
        // Total digital silence: same verdict, without exception.
        val sc = PointScenario()
        val b = PointAnalyzer(sc.plan).analyse(DoubleArray(sc.record().size), sc.playStartIndex)
        assertEquals(listOf(PointProblem.NO_SIGNAL), b.problems)
    }

    @Test
    fun unSeulSweepEtLatenceInconnue() {
        // Unknown playback index (0): the latency seen is then 0.25 s + Bluetooth latency.
        val plan = SweepPlan(sweepsPerPoint = 1)
        val sc = PointScenario(plan = plan, latencyS = 1.0)
        val a = PointAnalyzer(plan).analyse(sc.record(), playStartIndex = 0)
        assertTrue(a.ok, a.message)
        assertEquals(1250.0, a.latencyMs, 5.0)
        assertTrue(maxError(a, sc).first < 0.5)
    }

    @Test
    fun troisSweeps() {
        // Odd number: two sweeps deconvolved together, the third alone.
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
        PointAnalyzer(sc.plan).analyse(rec, sc.playStartIndex) // JVM warm-up, inverse filter in memory
        val runs = 3
        var total = 0L
        repeat(runs) { total += PointAnalyzer(sc.plan).analyse(rec, sc.playStartIndex).analysisMs }
        println("analyse d'un point (2 sweeps de 6 s, ${rec.size} échantillons) : ${total / runs} ms sur JVM")
        assertTrue(total / runs < 3_000)
    }
}
