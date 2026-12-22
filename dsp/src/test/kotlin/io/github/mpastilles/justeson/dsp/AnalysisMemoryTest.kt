// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import java.lang.management.ManagementFactory
import kotlin.math.log10
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Memory used by the analysis of a point, for 3 sweeps (usual case) and 4 (noisy room). */
class AnalysisMemoryTest {

    @Test fun `memory allocated by the analysis of a point`() {
        for (sweeps in 3..4) {
            // 35 ppm: rate deviation of an ordinary Bluetooth speaker.
            val sc = PointScenario(plan = SweepPlan(sweepsPerPoint = sweeps), driftPpm = 35.0)
            val rec = sc.record()
            val analyzer = PointAnalyzer(sc.plan)
            assertTrue(analyzer.analyse(rec, sc.playStartIndex).ok) // inverse filter and FFT tables in memory
            val mb = allocatedMb { analyzer.analyse(rec, sc.playStartIndex) }
            // 80 and 97 MB before the work arrays were shared (22/12/2026): a new copy of the recording would show here.
            assertTrue(mb < 40.0, "$sweeps sweeps: $mb MB")
            println("mémoire allouée par l'analyse de $sweeps sweeps (${rec.size} échantillons) : ${"%.1f".format(mb)} Mo")
        }
    }

    @Test fun `filtered energy without copy equals the filtered excerpt`() {
        val x = PointScenario(plan = SweepPlan(sweepsPerPoint = 1, sweepDurationS = 1.0)).record()
        val filter = BandLimiter(200.0, 5_000.0, 48_000)
        val y = filter.process(x.copyOfRange(20_000, 60_000))
        var s = 0.0
        for (i in 4_800 until y.size) s += y[i] * y[i]
        assertEquals(s, filter.energy(x, 20_000, 24_800, 60_000), 0.0)
    }

    @Test fun `signal for the audio output equals the reference signal`() {
        val plan = SweepPlan(sweepsPerPoint = 3, sweepDurationS = 1.0)
        val reference = plan.playback()
        assertContentEquals(FloatArray(reference.size) { reference[it].toFloat() }, plan.playbackFloat())
    }

    @Test fun `peak on a part of the recording`() {
        val x = doubleArrayOf(0.9, -0.5, 0.25, 0.8)
        assertEquals(20 * log10(0.5), MeasurementChecks.peakDbfs(x, 1, 3), 1e-12)
        assertEquals(20 * log10(0.9), MeasurementChecks.peakDbfs(x, -5, 9), 1e-12)
        assertEquals(-300.0, MeasurementChecks.peakDbfs(x, 3, 1), 1e-9)
    }

    private fun allocatedMb(block: () -> Unit): Double {
        val bean = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        val id = Thread.currentThread().id
        val before = bean.getThreadAllocatedBytes(id)
        block()
        return (bean.getThreadAllocatedBytes(id) - before) / 1e6
    }
}
