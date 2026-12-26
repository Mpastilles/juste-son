// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.eq

import io.github.mpastilles.justeson.dsp.DpBand
import io.github.mpastilles.justeson.dsp.DpEqSettings
import io.github.mpastilles.justeson.dsp.DynamicsProcessingMapper
import io.github.mpastilles.justeson.dsp.EqFilter
import io.github.mpastilles.justeson.dsp.EqProfile
import io.github.mpastilles.justeson.dsp.FilterType
import io.github.mpastilles.justeson.dsp.SplitEqMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectLimitsTest {
    /** Phones that keep the block (Armor, emulator), or that cannot be asked: exactly the correction of before D82. */
    @Test fun longBlockKept() {
        for (held in listOf(153.6f, 170f, null, 0f)) {
            val l = EffectLimits.decide(held, classicUsable = true)
            assertEquals(EffectLimits.Limits(EffectLimits.Mode.FULL, 153.6f), l)
            assertTrue(EffectLimits.mapperFor(l, 44_100) is DynamicsProcessingMapper)
        }
    }

    /** Pixel 8 Pro. */
    @Test fun shortBlock() {
        val l = EffectLimits.decide(10f, classicUsable = true)
        assertEquals(EffectLimits.Limits(EffectLimits.Mode.CLASSIC_BASS, 10f), l)
        assertTrue((EffectLimits.mapperFor(l, 48_000) as SplitEqMapper).classic)
        val n = EffectLimits.decide(10f, classicUsable = false)
        assertEquals(EffectLimits.Mode.NO_BASS, n.mode)
        assertFalse((EffectLimits.mapperFor(n, 48_000) as SplitEqMapper).classic)
    }

    @Test fun onlyTheKnownClassicEqualizer() {
        val pixel = listOf(60, 230, 910, 3_600, 14_000)
        assertTrue(EffectLimits.classicMatches(pixel, -1_500))
        assertFalse(EffectLimits.classicMatches(pixel, -1_200))
        assertFalse(EffectLimits.classicMatches(listOf(31, 62, 125, 250, 500, 1_000, 2_000, 4_000, 8_000, 16_000), -1_500))
        assertFalse(EffectLimits.classicMatches(listOf(100, 230, 910, 3_600, 14_000), -1_500))
    }

    private val s = DpEqSettings(-2f, listOf(DpBand(400f, 1f), DpBand(24_000f, 0f)), listOf(-2, -7, 0, 0, 0))

    @Test fun classicReadBack() {
        assertNull(EffectReadback.classicProblem(s, listOf(-200, -700, 0, 0, 0)))
        assertNull(EffectReadback.classicProblem(s.copy(classicDb = emptyList()), null))
        assertEquals("classic equalizer missing", EffectReadback.classicProblem(s, null))
        assertTrue(EffectReadback.classicProblem(s, listOf(-200, 0, 0, 0, 0))!!.contains("instead of"))
    }

    /** The expected curve does not promise the narrow bumps of the bass, but follows the filters above. */
    @Test fun expectedCurveIsHonest() {
        val p = EqProfile(-1.0, listOf(EqFilter(FilterType.PEAKING, 86.0, -10.0, 8.0), EqFilter(FilterType.PEAKING, 2_500.0, -4.0, 1.5)))
        val m = EffectLimits.mapperFor(EffectLimits.decide(10f, true), 48_000)
        val r = EffectLimits.realizedDb(m, p, doubleArrayOf(86.0, 2_500.0))
        assertTrue("${r[0]} dB", r[0] > -6.0)
        assertEquals(-4.0, r[1], 0.3)
    }

    /** Bypass and fades cover the classic equalizer too. */
    @Test fun fades() {
        val neutral = CrossfadePlan.neutralOf(s)
        assertEquals(listOf(0, 0, 0, 0, 0), neutral.classicDb)
        val steps = CrossfadePlan.steps(neutral, s, 3)
        assertEquals(s, steps.last())
        assertEquals(listOf(0, -2, -5, -7), (listOf(neutral) + steps).map { it.classicDb[1] })
    }
}
