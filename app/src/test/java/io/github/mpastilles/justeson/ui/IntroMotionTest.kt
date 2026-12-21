// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Motion of the intro illustrations (D49). */
class IntroMotionTest {
    @Test fun `phase dans 0 1 meme pour un temps negatif`() {
        assertEquals(0f, IntroMotion.phase(0, 1000), 0f)
        assertEquals(0.25f, IntroMotion.phase(1250, 1000), 1e-6f)
        assertEquals(0.75f, IntroMotion.phase(-250, 1000), 1e-6f)
        for (t in longArrayOf(-5000, -1, 0, 1, 999, 1000, 123_456)) {
            val p = IntroMotion.phase(t, 1000)
            assertTrue("phase $p", p >= 0f && p < 1f)
        }
    }

    @Test fun `ondes bornees et plus pales en s eloignant`() {
        for (ph in floatArrayOf(0f, 0.3f, 0.99f)) {
            for ((r, a) in IntroMotion.ripples(ph, 3)) {
                assertTrue(r >= 0f && r < 1f)
                assertEquals(1f - r, a, 1e-6f)
            }
        }
    }

    @Test fun `points de mesure un par un puis tous`() {
        assertEquals(1, IntroMotion.visiblePoints(0f, 7))
        assertEquals(7, IntroMotion.visiblePoints(0.999f, 7))
        var last = 0
        for (i in 0..100) {
            val v = IntroMotion.visiblePoints(i / 101f, 7)
            assertTrue(v in 1..7 && v >= last)
            last = v
        }
    }

    @Test fun `appareil actif chacun son tour`() {
        assertEquals(listOf(0, 1, 2), listOf(0.1f, 0.5f, 0.9f).map { IntroMotion.activeIndex(it, 3) })
        assertEquals(2, IntroMotion.activeIndex(0.99999f, 3))
    }

    @Test fun `progression de la correction en boucle`() {
        assertEquals(0f, IntroMotion.correctionProgress(0.1f), 0f)
        assertEquals(1f, IntroMotion.correctionProgress(0.6f), 0f)
        assertTrue(IntroMotion.correctionProgress(0.999f) < 0.01f)
        for (i in 0..100) assertTrue(IntroMotion.correctionProgress(i / 101f) in 0f..1f)
    }

    @Test fun `courbe corrigee plate dans la bande et inchangee en dehors`() {
        // D42/D46 in the picture too: outside the reliable band, the curve is not touched.
        for (x in doubleArrayOf(0.0, 0.05, 0.9, 1.0)) assertEquals(IntroMotion.roomDb(x), IntroMotion.correctedDb(x, 1f), 1e-12)
        for (x in doubleArrayOf(0.2, 0.3, 0.5, 0.7)) assertEquals(0.0, IntroMotion.correctedDb(x, 1f), 1e-12)
        // Not corrected yet = measured curve everywhere.
        for (i in 0..50) { val x = i / 50.0; assertEquals(IntroMotion.roomDb(x), IntroMotion.correctedDb(x, 0f), 1e-12) }
    }

    @Test fun `pas de marche aux bords de la bande`() {
        var prev = IntroMotion.correctedDb(0.0, 1f)
        for (i in 1..1000) {
            val x = i / 1000.0
            val v = IntroMotion.correctedDb(x, 1f)
            assertTrue("saut à x=$x", abs(v - prev) < 0.5)
            prev = v
        }
    }
}
