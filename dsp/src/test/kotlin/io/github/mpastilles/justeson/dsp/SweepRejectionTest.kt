// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.abs
import kotlin.math.pow
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.Test

/** D47: 3 or 4 sweeps per point, one disturbed sweep set aside, SNR credited for the number of sweeps averaged. */
class SweepRejectionTest {
    private fun plan(n: Int) = SweepPlan(sweepsPerPoint = n)

    private fun analyse(sc: PointScenario, rec: DoubleArray = sc.record()) = PointAnalyzer(sc.plan).analyse(rec, sc.playStartIndex)

    /** Shout or slammed door: 0.4 s of noise (300 Hz–3 kHz) 10 dB above the captured sweep, 3 s into sweep [k]. */
    private fun addBurst(rec: DoubleArray, arrival: Int, seed: Int) {
        val rnd = kotlin.random.Random(seed)
        val burst = DoubleArray(19_200) { PointScenario.gaussian(rnd) * 0.3 }
        val filtered = BandLimiter(300.0, 3_000.0, 48_000).process(burst)
        val at = arrival + 3 * 48_000
        for (i in filtered.indices) rec[at + i] += filtered[i]
    }

    private fun maxError(a: PointAnalysis, sc: PointScenario): Double {
        val truth = FrequencyResponse(a.freqs, DoubleArray(a.freqs.size) { sc.trueCellDb(a.freqs[it]) }).normalized()
        return a.freqs.indices.filter { a.freqs[it] in 40.0..16_000.0 }.maxOf { abs(a.levelDb[it] - truth.db[it]) }
    }

    @Test
    fun oneDisturbedSweepOutOfThreeIsSetAside() {
        for (disturbed in 0 until 3) {
            val sc = PointScenario(plan = plan(3))
            val rec = sc.record()
            val clean = analyse(sc, rec)
            assertTrue(clean.ok, clean.summary())
            assertContentEquals(intArrayOf(0, 1, 2), clean.keptSweeps)
            addBurst(rec, clean.arrivals[disturbed], seed = 3)
            val a = analyse(sc, rec)
            assertTrue(a.ok, a.summary())
            assertContentEquals((0 until 3).filter { it != disturbed }.toIntArray(), a.keptSweeps, a.summary())
            // The kept average is as exact as the clean one.
            assertTrue(maxError(a, sc) < 0.5, "erreur ${maxError(a, sc)}")
            assertEquals(0.0, a.averagingGainDb, 1e-9)
        }
    }

    @Test
    fun twoDisturbedSweepsOutOfThreeAreRefused() {
        val sc = PointScenario(plan = plan(3))
        val rec = sc.record()
        val clean = analyse(sc, rec)
        addBurst(rec, clean.arrivals[0], seed = 3)
        addBurst(rec, clean.arrivals[2], seed = 5)
        val a = analyse(sc, rec)
        assertFalse(a.ok, a.summary())
        assertTrue(PointProblem.SWEEPS_MISMATCH in a.problems, a.summary())
        assertContentEquals(intArrayOf(0, 1, 2), a.keptSweeps)
    }

    @Test
    fun withTwoSweepsNothingIsSetAside() {
        val sc = PointScenario(plan = plan(2))
        val rec = sc.record()
        val clean = analyse(sc, rec)
        addBurst(rec, clean.arrivals[1], seed = 3)
        val a = analyse(sc, rec)
        assertFalse(a.ok, a.summary())
        assertContentEquals(intArrayOf(0, 1), a.keptSweeps)
    }

    @Test
    fun moreSweepsCreditTheirSnrAndRescueANoisyPoint() {
        // Noise raised until 2 sweeps fail just under 20 dB (18.5 dB) at 100 Hz; same noise with 4 sweeps: +3 dB, accepted.
        // D54: the level is set at 100 Hz, where the rumble buries the whole bass (nothing to cross), and no longer at the
        // minimum over 100 Hz–5 kHz, which falls in a dip of the simulated room's sound near 130 Hz: such a dip is now
        // crossed (not counted by LOW_SNR), so the minimum no longer measures the noise alone. Hence also the SNR
        // compared at a fixed frequency below, instead of the minimum.
        val base = analyse(PointScenario(plan = plan(2)))
        fun at(a: PointAnalysis, f: Double) = FrequencyResponse(a.freqs, a.snrByFreqDb).valueAt(f)
        val k = 10.0.pow((at(base, 100.0) - 18.5) / 20)
        fun noisy(n: Int) = PointScenario(plan = plan(n), whiteNoiseRms = 3e-5 * k, rumbleRms = 3e-4 * k)
        val two = analyse(noisy(2))
        val four = analyse(noisy(4))
        assertTrue(PointProblem.LOW_SNR in two.problems, two.summary())
        assertTrue(four.ok, four.summary())
        assertEquals(3.01, four.averagingGainDb, 0.01)
        // Same noise: the SNR of ONE sweep is the same, only the credit of the average differs.
        // Mean over 100 Hz–5 kHz (dB): steadier than one frequency, whose estimate varies with the noise draw.
        fun mean(a: PointAnalysis) = a.freqs.indices.filter { a.freqs[it] in 100.0..5_000.0 }.map { a.snrByFreqDb[it] }.average()
        assertEquals(mean(two) - two.averagingGainDb, mean(four) - four.averagingGainDb, 0.7)
        assertEquals(mean(two) + 3.0, mean(four), 0.7)
        // The reliable band widens accordingly.
        assertTrue(four.reliableLowHz <= two.reliableLowHz || two.reliableLowHz.isNaN())
    }

    /** Playback interrupted for 0.3 s just before sweep [k] (Bluetooth link renegotiated): it and the next ones arrive late. */
    private fun delayedFrom(n: Int, k: Int): PointScenario {
        val p = plan(n)
        return PointScenario(plan = p, gaps = listOf(p.sweepStart(k).toDouble() / p.sampleRate - 0.5 to 0.3))
    }

    @Test
    fun aLateLastSweepIsSetAsideInsteadOfNoSignal() {
        val sc = delayedFrom(3, 2)
        val a = analyse(sc)
        assertTrue(a.ok, a.summary())
        assertContentEquals(intArrayOf(0, 1), a.keptSweeps, a.summary())
        assertTrue(maxError(a, sc) < 0.5, "erreur ${maxError(a, sc)}")
    }

    @Test
    fun theMajorityPositionWinsWhenTheFirstSweepIsTheOddOne() {
        // Delay before sweep 2: sweeps 2 and 3 agree on a later position, sweep 1 is the odd one.
        val sc = delayedFrom(3, 1)
        val a = analyse(sc)
        assertTrue(a.ok, a.summary())
        assertContentEquals(intArrayOf(1, 2), a.keptSweeps, a.summary())
        assertTrue(maxError(a, sc) < 0.5, "erreur ${maxError(a, sc)}")
    }

    @Test
    fun withTwoSweepsOrTwoLateSweepsItStaysNoSignal() {
        assertEquals(listOf(PointProblem.NO_SIGNAL), analyse(delayedFrom(2, 1)).problems)
        // 4 sweeps, delay before sweep 3: two at each position, nothing tells which pair is right.
        assertEquals(listOf(PointProblem.NO_SIGNAL), analyse(delayedFrom(4, 2)).problems)
    }

    @Test
    fun averagingGain() {
        assertEquals(0.0, PointAnalyzer.averagingGainDb(2), 1e-12)
        assertEquals(1.76, PointAnalyzer.averagingGainDb(3), 0.01)
        assertEquals(3.01, PointAnalyzer.averagingGainDb(4), 0.01)
        assertEquals(18.24, SweepCount.requiredSweepSnrDb(3), 0.01)
        assertEquals(16.99, SweepCount.requiredSweepSnrDb(4), 0.01)
    }

    @Test
    fun rejectionRule() {
        val ok = PairDeviation(coreMargin = -0.5, outsideMargin = -0.3)
        val bad = PairDeviation(coreMargin = 1.2, outsideMargin = -0.3)
        // Sweep 1 disturbed: both of its pairs fail, the third agrees.
        assertEquals(listOf(0, 2), PointAnalyzer.keptSweeps(3, mapOf((0 to 1) to bad, (0 to 2) to ok, (1 to 2) to bad)))
        // Nothing fails: all kept.
        assertEquals(listOf(0, 1, 2), PointAnalyzer.keptSweeps(3, mapOf((0 to 1) to ok, (0 to 2) to ok, (1 to 2) to ok)))
        // No single removal is enough: all kept (the point is refused).
        assertEquals(listOf(0, 1, 2), PointAnalyzer.keptSweeps(3, mapOf((0 to 1) to bad, (0 to 2) to bad, (1 to 2) to bad)))
        // Two sweeps: nothing tells which one is right.
        assertEquals(listOf(0, 1), PointAnalyzer.keptSweeps(2, mapOf((0 to 1) to bad)))
        // Four sweeps, sweep 3 disturbed: the three others agree.
        val four = mutableMapOf<Pair<Int, Int>, PairDeviation>()
        for (a in 0 until 4) for (b in a + 1 until 4) four[a to b] = if (b == 3) bad else ok
        assertEquals(listOf(0, 1, 2), PointAnalyzer.keptSweeps(4, four))
    }

    @Test
    fun sweepsOfTheNextPoint() {
        assertEquals(3, SweepCount.next(null))
        assertEquals(3, SweepCount.next(Double.NaN))
        assertEquals(3, SweepCount.next(25.0))
        assertEquals(3, SweepCount.next(21.3))
        assertEquals(4, SweepCount.next(21.2))
        assertEquals(4, SweepCount.next(19.7))
    }
}
