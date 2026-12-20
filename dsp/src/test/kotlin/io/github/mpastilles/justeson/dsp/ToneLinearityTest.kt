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
     * Simulates the capture: the played sequence arrives after [latencyS] (beyond [playStartS]),
     * attenuated by [acousticDb], goes through [mic] (microphone processing, sample by sample),
     * with Gaussian white noise and 50/150 Hz mains hum.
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
        // Strong out-of-band noise: 50 Hz at −6 dBFS, 3 kHz at −10 dBFS, wideband noise at −50 dBFS RMS.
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
        // The speaker plays at 48,010 Hz what is recorded at 48,000 Hz: 999.79 Hz and stretched durations.
        val played = ToneLinearity.Schedule(sampleRate = 48_010).playback()
        val a = analyse(capture(0.25, played = played))
        assertEquals(Verdict.LINEAR, a.verdict, a.reason)
        assertEquals(12.0, a.deltaDb, 0.1)
    }

    @Test
    fun compresseurRapideDetecte() {
        // 4:1 compressor above −30 dBFS, 10 ms attack: the high tone (−28) is squashed.
        val a = analyse(capture(0.2) { compressor(it, thresholdDb = -30.0, ratio = 4.0, tauS = 0.01) })
        assertEquals(Verdict.LIMITER_DETECTED, a.verdict, a.reason)
        assertTrue(a.deltaDb < 11.0, "écart ${a.deltaDb}")
    }

    @Test
    fun agcLentDetecteParSaDerive() {
        // AGC slowly bringing the level back (time constant 4 s) towards −32 dBFS.
        val a = analyse(capture(0.3) { slowAgc(it, targetDb = -32.0, tauS = 4.0) })
        assertEquals(Verdict.LIMITER_DETECTED, a.verdict, a.reason)
        assertTrue(a.high.driftDb < -0.5, "dérive ${a.high.driftDb}")
    }

    @Test
    fun saturationDetectee() {
        // High tone captured at +2 dBFS, clipped by the converter.
        val a = analyse(capture(0.2, acousticDb = 14.0) { x -> DoubleArray(x.size) { x[it].coerceIn(-1.0, 1.0) } })
        assertEquals(Verdict.CLIPPING, a.verdict, a.reason)
        assertTrue(a.peakDbfs > -3.0)
    }

    @Test
    fun signalTropFaible() {
        // Low tone at −40 dBFS; white noise at −24 dBFS RMS, i.e. ≈ −49.5 dBFS in the band:
        // the low tone is only ~9.5 dB above the noise, the high one ~21.5 dB.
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
        // Three 60 ms dropouts in the high tone, placed symmetrically (no slope).
        val played = schedule.playback()
        val hs = (schedule.highStartS * fs).toInt()
        for (c in listOf(0.55, 1.05, 1.55)) {
            val a = hs + (c * fs).toInt() - 1440
            for (i in a until a + 2880) played[i] = 0.0
        }
        val a = analyse(capture(0.2, played = played))
        assertEquals(Verdict.INCONCLUSIVE, a.verdict, a.reason)
    }

    // --- Simulations of microphone processing ---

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

    /** Gain that only decreases, towards the target, with the time constant [tauS]. */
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
