// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.eq

import io.github.mpastilles.justeson.dsp.DpBand
import io.github.mpastilles.justeson.dsp.DpEqSettings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** D48: the session 0 effect only exists when there is something to apply. */
class GlobalEffectPolicyTest {
    private val correction = DpEqSettings(-2f, listOf(DpBand(100f, -3f), DpBand(24_000f, 0f)))

    @Test fun `sans correction aucun effet`() {
        assertFalse(GlobalEffectPolicy.needed(testMode = false, requested = null))
    }

    @Test fun `une correction a appliquer demande l effet`() {
        assertTrue(GlobalEffectPolicy.needed(testMode = false, requested = correction))
    }

    @Test fun `l EQ de test demande l effet meme sans correction`() {
        assertTrue(GlobalEffectPolicy.needed(testMode = true, requested = null))
    }
}
