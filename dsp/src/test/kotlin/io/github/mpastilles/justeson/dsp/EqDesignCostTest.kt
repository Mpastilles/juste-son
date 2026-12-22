// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import java.io.File
import java.lang.management.ManagementFactory
import java.util.Locale
import kotlin.math.exp
import kotlin.math.log2
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Memory and time of the EQ calculation on fixed synthetic rooms.
 * EQ_DUMP=<file> also writes the exact filters (bits of each value) of about a hundred calculations, to compare two
 * versions of the code: an optimization of the calculation must leave this file identical.
 */
class EqDesignCostTest {
    private val grid = LogGrid.create()

    /** Speaker with a low cutoff, room modes, and small differences from one point to the next. */
    private fun points(seed: Int, count: Int = 5): List<FrequencyResponse> {
        val rnd = Random(seed)
        fun bumps(n: Int, lo: Double, hi: Double, gain: Double) = List(n) {
            Triple(lo + (hi - lo) * rnd.nextDouble(), gain * (2 * rnd.nextDouble() - 1), 0.05 + 0.3 * rnd.nextDouble())
        }
        val cutoff = log2(35.0 + 60.0 * rnd.nextDouble())
        val room = bumps(12, log2(50.0), log2(400.0), 10.0) + bumps(8, log2(400.0), log2(15_000.0), 5.0)
        return List(count) {
            val local = room + bumps(10, log2(50.0), log2(15_000.0), 4.0)
            FrequencyResponse(grid, DoubleArray(grid.size) { i ->
                val x = log2(grid[i])
                local.sumOf { (c, g, w) -> val d = (x - c) / w; g * exp(-d * d) } + (if (x < cutoff) -40.0 * (cutoff - x) else 0.0)
            }).normalized()
        }
    }

    private fun analyse(points: List<FrequencyResponse>, target: TargetCurve = TargetCurve.ROOM, config: EqDesignConfig = EqDesignConfig.uncalibratedInternalMic()) =
        RoomAnalysis.analyse(points, List(points.size) { if (it == 0) 2.0 else 1.0 }, target, config).profile

    @Test
    fun `memory allocated by an EQ calculation`() {
        val p = points(1)
        repeat(30) { analyse(p) }
        val bean = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        val id = Thread.currentThread().id
        val before = bean.getThreadAllocatedBytes(id)
        analyse(p)
        val mb = (bean.getThreadAllocatedBytes(id) - before) / 1e6
        val times = List(41) { val t = System.nanoTime(); analyse(p); (System.nanoTime() - t) / 1e6 }.sorted()
        println(String.format(Locale.ROOT, "calcul de l'EQ : %.1f Mo alloués, %.1f ms (médiane)", mb, times[times.size / 2]))
        assertTrue(mb < MAX_MB, "$mb MB")
    }

    @Test
    fun writeExactFilters() {
        val file = System.getenv("EQ_DUMP")?.ifEmpty { null } ?: return
        val out = StringBuilder()
        fun add(name: String, p: EqProfile) {
            out.append("$name ${p.preampDb.toRawBits()}")
            for (f in p.filters) out.append(" ${f.type}:${f.freqHz.toRawBits()}:${f.gainDb.toRawBits()}:${f.q.toRawBits()}")
            out.append("\n")
        }
        val narrow = EqDesignConfig.uncalibratedInternalMic().copy(correctionLowHz = 55.0, excludedHz = listOf(88.0 to 112.0))
        for (seed in 1..20) {
            val p = points(seed, 3 + seed % 7)
            for (t in TargetCurve.values()) add("room $seed $t", analyse(p, t))
            add("calibrated $seed", analyse(p, config = EqDesignConfig()))
            add("dip $seed", analyse(p, config = narrow))
        }
        val design = DefaultHeadphoneEqDesign()
        for (t in HeadphoneTarget.values()) for (seed in 21..23) add("headphone $t $seed", design.design(points(seed, 1)[0], t).profile)
        File(file).writeText(out.toString())
    }

    private companion object {
        /** 5 MB measured, 222 MB before the work arrays were shared (22/12/2026): a new copy in the loop would show here. */
        const val MAX_MB = 15.0
    }
}
