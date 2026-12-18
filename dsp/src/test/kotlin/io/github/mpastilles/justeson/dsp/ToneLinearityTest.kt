// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import io.github.mpastilles.justeson.dsp.ToneLinearity.Verdict
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ToneLinearityTest {
    private val fs = 48_000
    private val schedule = ToneLinearity.Schedule()

    /**
     * Simule la capture : la séquence jouée arrive après [latencyS] (au-delà de [playStartS]),
     * atténuée de [acousticDb], passe par [mic] (traitement du micro, échantillon par échantillon),
     * avec bruit blanc gaussien et ronflement secteur 50/150 Hz.
     */
    private fun capture(
        latencyS: Double,
        acousticDb: Double = -16.0,
        noiseRms: Double = 1e-3,
        playStartS: Double = 0.2,
        played: DoubleArray = schedule.playback(),
        seed: Int = 1,
        mic: (DoubleArray) -> DoubleArray = { it },
    ): DoubleArray {
        val total = ((playStartS + schedule.totalS + 1.5) * fs).toInt()
        val x = DoubleArray(total)
        val g = 10.0.pow(acousticDb / 20)
        val off = ((playStartS + latencyS) * fs).toInt()
        for (i in played.indices) if (off + i < total) x[off + i] = g * played[i]
        val rnd = Random(seed)
        for (i in x.indices) {
            x[i] += noiseRms * gaussian(rnd) + 0.02 * sin(2 * PI * 50 * i / fs) + 0.005 * sin(2 * PI * 150 * i / fs)
        }
        return mic(x)
    }

    private fun analyse(rec: DoubleArray, playStartS: Double = 0.2) =
        ToneLinearity.analyse(rec, schedule, (playStartS * fs).toInt())

    @Test
    fun sinusDeTestAuBonNiveauEtSansClic() {
        val t = TestTone.generate(1_000.0, -24.0, 1.0, fs)
        assertEquals(fs, t.size)
        assertEquals(0.0, t.first(), 1e-12)
        assertTrue(abs(t.last()) < 1e-3)
        assertEquals(-24.0, MeasurementChecks.peakDbfs(t), 0.01)
        assertEquals(-24.0, ToneMeter(1_000.0, fs).levelDbfs(t, 4800, 43200), 0.01)
    }

    @Test
    fun mesureDeNiveauInsensibleAuBruitHorsBande() {
        val tone = TestTone.generate(1_000.0, -40.0, 1.0, fs, 0.0)
        val rnd = Random(3)
        // Bruit fort hors bande : 50 Hz à −6 dBFS, 3 kHz à −10 dBFS, bruit large bande à −50 dBFS RMS.
        val x = DoubleArray(tone.size) {
            tone[it] + 0.5 * sin(2 * PI * 50 * it / fs) + 0.316 * sin(2 * PI * 3000 * it / fs) + 0.00316 * gaussian(rnd)
        }
        assertEquals(-40.0, ToneMeter(1_000.0, fs).levelDbfs(x), 0.1)
    }

    @Test
    fun chaineLineaireAvecLatenceAleatoireEstLineaire() {
        val rnd = Random(7)
        repeat(5) { run ->
            val latency = 0.1 + rnd.nextDouble() * 0.7
            val a = analyse(capture(latency, seed = run))
            assertEquals(Verdict.LINEAR, a.verdict, a.reason)
            assertEquals(12.0, a.deltaDb, 0.1)
            assertEquals(-40.0, a.low.levelDbfs, 0.1)
            assertEquals(latency, a.latencyS, 0.015)
            assertTrue(abs(a.high.driftDb) < 0.1 && abs(a.low.driftDb) < 0.1)
        }
    }

    @Test
    fun deriveDHorlogeLegereNeCasseRien() {
        // L'enceinte joue à 48 010 Hz ce qui est enregistré à 48 000 Hz : 999,79 Hz et durées étirées.
        val played = ToneLinearity.Schedule(sampleRate = 48_010).playback()
        val a = analyse(capture(0.25, played = played))
        assertEquals(Verdict.LINEAR, a.verdict, a.reason)
        assertEquals(12.0, a.deltaDb, 0.1)
    }

    @Test
    fun compresseurRapideDetecte() {
        // Compresseur 4:1 au-dessus de −30 dBFS, attaque 10 ms : la tonalité haute (−28) est écrasée.
        val a = analyse(capture(0.2) { compressor(it, thresholdDb = -30.0, ratio = 4.0, tauS = 0.01) })
        assertEquals(Verdict.LIMITER_DETECTED, a.verdict, a.reason)
        assertTrue(a.deltaDb < 11.0, "écart ${a.deltaDb}")
    }

    @Test
    fun agcLentDetecteParSaDerive() {
        // AGC qui ramène lentement (constante de temps 4 s) le niveau vers −32 dBFS.
        val a = analyse(capture(0.3) { slowAgc(it, targetDb = -32.0, tauS = 4.0) })
        assertEquals(Verdict.LIMITER_DETECTED, a.verdict, a.reason)
        assertTrue(a.high.driftDb < -0.5, "dérive ${a.high.driftDb}")
    }

    @Test
    fun saturationDetectee() {
        // Tonalité haute captée à +2 dBFS, écrêtée par le convertisseur.
        val a = analyse(capture(0.2, acousticDb = 14.0) { x -> DoubleArray(x.size) { x[it].coerceIn(-1.0, 1.0) } })
        assertEquals(Verdict.CLIPPING, a.verdict, a.reason)
        assertTrue(a.peakDbfs > -3.0)
    }

    @Test
    fun signalTropFaible() {
        // Tonalité basse à −40 dBFS ; bruit blanc à −24 dBFS RMS, soit ≈ −49,5 dBFS dans la bande :
        // la basse n'est qu'à ~9,5 dB au-dessus du bruit, la haute à ~21,5 dB.
        val a = analyse(capture(0.2, noiseRms = 0.06))
        assertEquals(Verdict.TOO_QUIET, a.verdict, a.reason)
        assertTrue(a.low.snrDb < 20.0 && a.high.snrDb > 10.0, "rsb ${a.low.snrDb} / ${a.high.snrDb}")
    }

    @Test
    fun sansTonaliteTropFaible() {
        val a = analyse(capture(0.2, played = DoubleArray(10)))
        assertEquals(Verdict.TOO_QUIET, a.verdict, a.reason)
    }

    @Test
    fun coupuresBluetoothNonConcluant() {
        // Trois coupures de 60 ms dans la tonalité haute, placées symétriquement (pas de pente).
        val played = schedule.playback()
        val hs = (schedule.highStartS * fs).toInt()
        for (c in listOf(0.55, 1.05, 1.55)) {
            val a = hs + (c * fs).toInt() - 1440
            for (i in a until a + 2880) played[i] = 0.0
        }
        val a = analyse(capture(0.2, played = played))
        assertEquals(Verdict.INCONCLUSIVE, a.verdict, a.reason)
    }

    // --- Simulations de traitement du micro ---

    private fun compressor(x: DoubleArray, thresholdDb: Double, ratio: Double, tauS: Double): DoubleArray {
        val alpha = exp(-1.0 / (tauS * fs))
        var env = 0.0
        return DoubleArray(x.size) { i ->
            env = alpha * env + (1 - alpha) * x[i] * x[i]
            val levelDb = 10 * log10(max(2 * env, 1e-20))
            val gainDb = if (levelDb > thresholdDb) -(levelDb - thresholdDb) * (1 - 1 / ratio) else 0.0
            x[i] * 10.0.pow(gainDb / 20)
        }
    }

    /** Gain qui ne fait que baisser, vers la cible, avec la constante de temps [tauS]. */
    private fun slowAgc(x: DoubleArray, targetDb: Double, tauS: Double): DoubleArray {
        val alpha = exp(-1.0 / (0.05 * fs))
        var env = 0.0
        var gainDb = 0.0
        return DoubleArray(x.size) { i ->
            env = alpha * env + (1 - alpha) * x[i] * x[i]
            val outDb = 10 * log10(max(2 * env, 1e-20)) + gainDb
            if (outDb > targetDb) gainDb -= (outDb - targetDb) / (tauS * fs)
            x[i] * 10.0.pow(gainDb / 20)
        }
    }

    private fun gaussian(rnd: Random): Double {
        var u: Double
        do { u = rnd.nextDouble() } while (u == 0.0)
        return kotlin.math.sqrt(-2.0 * kotlin.math.ln(u)) * kotlin.math.cos(2 * PI * rnd.nextDouble())
    }
}
