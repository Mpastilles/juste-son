// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.eq

import io.github.mpastilles.justeson.dsp.DpBand
import io.github.mpastilles.justeson.dsp.DpEqSettings
import io.github.mpastilles.justeson.dsp.DynamicsProcessingMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

/** Steps of the fade between two corrections (sprint 4). */
class CrossfadePlanTest {
    private val cutoffs = listOf(100f, 1_000f, 24_000f)
    private val a = DpEqSettings(-3f, cutoffs.zip(listOf(-6f, 2f, 0f)) { c, g -> DpBand(c, g) })
    private val b = DpEqSettings(-1f, cutoffs.zip(listOf(4f, -8f, -2f)) { c, g -> DpBand(c, g) })

    private fun monotoneBetween(values: List<Float>, from: Float, to: Float) {
        val lo = min(from, to) - 1e-4f
        val hi = max(from, to) + 1e-4f
        assertTrue("borné : $values", values.all { it in lo..hi })
        val steps = (listOf(from) + values).zipWithNext { x, y -> y - x }
        assertTrue("monotone : $values", steps.all { it * (to - from) >= -1e-5f })
    }

    @Test fun `meme decoupage paliers monotones bornes et cible exacte`() {
        val plan = CrossfadePlan.steps(a, b, 8)
        assertEquals(8, plan.size)
        assertEquals(b, plan.last())
        assertTrue(plan.all { CrossfadePlan.sameLayout(it, b) })
        monotoneBetween(plan.map { it.inputGainDb }, a.inputGainDb, b.inputGainDb)
        for (i in cutoffs.indices) monotoneBetween(plan.map { it.bands[i].gainDb }, a.bands[i].gainDb, b.bands[i].gainDb)
    }

    @Test fun `decoupages differents descente au neutre puis montee`() {
        val m48 = DynamicsProcessingMapper.forOutput(48_000)
        val m441 = DynamicsProcessingMapper.forOutput(44_100)
        val from = m48.neutral().let { n -> n.copy(inputGainDb = -2f, bands = n.bands.mapIndexed { i, bd -> bd.copy(gainDb = (i % 7) - 3f) }) }
        val to = m441.neutral().let { n -> n.copy(inputGainDb = -1f, bands = n.bands.mapIndexed { i, bd -> bd.copy(gainDb = 2f - (i % 5)) }) }
        val plan = CrossfadePlan.steps(from, to, 8)
        assertEquals(8, plan.size)
        val down = plan.take(4)
        val up = plan.drop(4)
        assertEquals(CrossfadePlan.neutralOf(from), down.last())
        assertEquals(to, up.last())
        assertTrue(down.all { CrossfadePlan.sameLayout(it, from) })
        assertTrue(up.all { CrossfadePlan.sameLayout(it, to) })
        for (i in from.bands.indices) monotoneBetween(down.map { it.bands[i].gainDb }, from.bands[i].gainDb, 0f)
        for (i in to.bands.indices) monotoneBetween(up.map { it.bands[i].gainDb }, 0f, to.bands[i].gainDb)
    }

    @Test fun `one step per half block at each mixer rate`() {
        val frame = DynamicsProcessingMapper().frameDurationMs
        val steps = listOf(44_100, 48_000, 88_200, 96_000).map { CrossfadePlan.stepMs(DynamicsProcessingMapper.forOutput(it).neutral(), frame) }
        assertEquals(listOf(93, 86, 93, 86), steps) // 4096 or 8192 samples
        assertEquals(3, CrossfadePlan.stepCount(200, 93))
        assertEquals(3, CrossfadePlan.stepCount(200, 86))
        assertEquals(1, CrossfadePlan.stepCount(0, 93))
    }

    @Test fun `only the bands whose gain changes are written`() {
        assertEquals(emptyList<Int>(), CrossfadePlan.changedBands(a, a.copy(inputGainDb = 0f)))
        val c = a.copy(bands = a.bands.mapIndexed { i, b -> if (i == 1) b.copy(gainDb = 3f) else b })
        assertEquals(listOf(1), CrossfadePlan.changedBands(a, c))
        // another split, even slightly, or another number of bands: everything is written
        assertEquals(null, CrossfadePlan.changedBands(a, a.copy(bands = a.bands.map { it.copy(cutoffHz = it.cutoffHz + 0.005f) })))
        assertEquals(null, CrossfadePlan.changedBands(a, a.copy(bands = a.bands.take(2))))
    }

    @Test fun `writing only the changes ends on the exact target`() {
        // Replays a fade on a copy of what the effect holds, as the engine does.
        val held = a.bands.toMutableList()
        var prev = a
        for (s in CrossfadePlan.steps(a, b, 3)) {
            CrossfadePlan.changedBands(prev, s)!!.forEach { held[it] = s.bands[it] }
            prev = s
            assertEquals(s.bands, held)
        }
        assertEquals(b.bands, held)
    }

    @Test fun `nombres de bandes differents un seul palier`() {
        val other = DpEqSettings(0f, listOf(DpBand(24_000f, 0f)))
        assertEquals(listOf(other), CrossfadePlan.steps(a, other, 8))
        assertEquals(listOf(b), CrossfadePlan.steps(a, b, 0))
    }
}
