// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Motion of the intro illustrations (D49). */
class GuideMotionTest {
    @Test fun `phase dans 0 1 meme pour un temps negatif`() {
        assertEquals(0f, GuideMotion.phase(0, 1000), 0f)
        assertEquals(0.25f, GuideMotion.phase(1250, 1000), 1e-6f)
        assertEquals(0.75f, GuideMotion.phase(-250, 1000), 1e-6f)
        for (t in longArrayOf(-5000, -1, 0, 1, 999, 1000, 123_456)) {
            val p = GuideMotion.phase(t, 1000)
            assertTrue("phase $p", p >= 0f && p < 1f)
        }
    }

    @Test fun `ondes bornees et plus pales en s eloignant`() {
        for (ph in floatArrayOf(0f, 0.3f, 0.99f)) {
            for ((r, a) in GuideMotion.ripples(ph, 3)) {
                assertTrue(r >= 0f && r < 1f)
                assertEquals(1f - r, a, 1e-6f)
            }
        }
    }

    @Test fun `points de mesure un par un puis tous`() {
        assertEquals(1, GuideMotion.visiblePoints(0f, 7))
        assertEquals(7, GuideMotion.visiblePoints(0.999f, 7))
        var last = 0
        for (i in 0..100) {
            val v = GuideMotion.visiblePoints(i / 101f, 7)
            assertTrue(v in 1..7 && v >= last)
            last = v
        }
    }

    @Test fun `etape bornee et lisse`() {
        assertEquals(0f, GuideMotion.segment(0.1f, 0.2f, 0.5f), 0f)
        assertEquals(0.5f, GuideMotion.segment(0.35f, 0.2f, 0.5f), 1e-6f)
        assertEquals(1f, GuideMotion.segment(0.9f, 0.2f, 0.5f), 0f)
    }

    @Test fun `tournee attente puis deplacement vers le point suivant`() {
        val start = GuideMotion.tour(0f, 6)
        assertEquals(GuideMotion.TourStep(0, 0f, 0f), start)
        // Each point: 70 % waiting, then the move.
        val waiting = GuideMotion.tour(0.5f / 6, 6)
        assertEquals(0, waiting.index)
        assertEquals(0f, waiting.move, 0f)
        assertTrue(waiting.dwell > 0f && waiting.dwell < 1f)
        val moving = GuideMotion.tour(0.9f / 6, 6)
        assertEquals(0, moving.index)
        assertEquals(1f, moving.dwell, 0f)
        assertTrue(moving.move > 0f && moving.move < 1f)
        assertEquals(5, GuideMotion.tour(0.9999f, 6).index)
        for (i in 0..200) {
            val s = GuideMotion.tour(i / 200f, 6)
            assertTrue(s.index in 0..5 && s.dwell in 0f..1f && s.move in 0f..1f)
        }
    }

    @Test fun `appareil actif chacun son tour`() {
        assertEquals(listOf(0, 1, 2), listOf(0.1f, 0.5f, 0.9f).map { GuideMotion.activeIndex(it, 3) })
        assertEquals(2, GuideMotion.activeIndex(0.99999f, 3))
    }

    @Test fun `un reglage nettement different par appareil`() {
        val all = GuideMotion.DEVICE_SLIDERS
        assertEquals(3, all.size)
        for (s in all) assertTrue(s.size == 5 && s.all { it in 0f..1f })
        // Any two devices: at least two sliders clearly apart (a third of the travel).
        for (a in all) for (b in all) if (a !== b) assertTrue(a.indices.count { abs(a[it] - b[it]) > 0.33f } >= 2)
        assertEquals(all[0].toList(), GuideMotion.mix(all[0], all[1], 0f).toList())
        for (i in 0..4) assertEquals(all[1][i], GuideMotion.mix(all[0], all[1], 1f)[i], 1e-6f)
    }

    @Test fun `progression de la correction en boucle`() {
        assertEquals(0f, GuideMotion.correctionProgress(0.1f), 0f)
        assertEquals(1f, GuideMotion.correctionProgress(0.6f), 0f)
        assertTrue(GuideMotion.correctionProgress(0.999f) < 0.01f)
        for (i in 0..100) assertTrue(GuideMotion.correctionProgress(i / 101f) in 0f..1f)
    }

    @Test fun `courbe corrigee plate dans la bande et inchangee en dehors`() {
        // D42/D46 in the picture too: outside the reliable band, the curve is not touched.
        for (x in doubleArrayOf(0.0, 0.05, 0.9, 1.0)) assertEquals(GuideMotion.roomDb(x), GuideMotion.correctedDb(x, 1f), 1e-12)
        for (x in doubleArrayOf(0.2, 0.3, 0.5, 0.7)) assertEquals(0.0, GuideMotion.correctedDb(x, 1f), 1e-12)
        // Not corrected yet = measured curve everywhere.
        for (i in 0..50) { val x = i / 50.0; assertEquals(GuideMotion.roomDb(x), GuideMotion.correctedDb(x, 0f), 1e-12) }
    }

    @Test fun `pas de marche aux bords de la bande`() {
        var prev = GuideMotion.correctedDb(0.0, 1f)
        for (i in 1..1000) {
            val x = i / 1000.0
            val v = GuideMotion.correctedDb(x, 1f)
            assertTrue("saut à x=$x", abs(v - prev) < 0.5)
            prev = v
        }
    }

    @Test fun `cibles de casque reelles, seul le grave change sans renfort`() {
        assertEquals(0.0, GuideMotion.headphoneTargetDb(Math.log10(1000.0 / 20.0) / 3, 1f), 0.3) // 0 dB at 1 kHz
        assertTrue(GuideMotion.headphoneTargetDb(0.1, 1f) - GuideMotion.headphoneTargetDb(0.1, 0f) > 3.0)
        for (x in doubleArrayOf(0.5, 0.7, 0.9)) assertEquals(GuideMotion.headphoneTargetDb(x, 0f), GuideMotion.headphoneTargetDb(x, 1f), 0.5)
        // Everything fits in the chart (3 ± 14 dB) down to the last octave.
        for (i in 0..90) assertTrue("x=$i", abs(GuideMotion.headphoneMeasuredDb(i / 100.0) - 3.0) < 14.0)
    }
}
