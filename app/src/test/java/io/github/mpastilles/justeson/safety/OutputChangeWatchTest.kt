// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.safety

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The test sound stops when the output changes while it plays (earphones connected during the countdown). */
class OutputChangeWatchTest {
    private fun out(type: Int, address: String, name: String = "x", decision: OutputGuard.Decision = OutputGuard.Decision.ALLOWED) =
        OutputGuard.OutputInfo(name, type, 0, decision, false, address)

    private val bose = out(8, "0A:1B:2C:3D:52:06", "Bose Solo system")

    @Test fun `same output, even renamed or in another case, is not a change`() {
        assertFalse(OutputChangeWatch.changed(bose, bose.copy(name = "Bose")))
        assertFalse(OutputChangeWatch.changed(bose, bose.copy(address = "0a:1b:2c:3d:52:06")))
    }

    @Test fun `earphones taking over, or the phone speaker, is a change`() {
        assertTrue(OutputChangeWatch.changed(bose, out(8, "0B:2C:3D:4E:DC:F4", "WF-1000XM5", OutputGuard.Decision.BLOCKED_HEADPHONES)))
        assertTrue(OutputChangeWatch.changed(bose, out(2, "", "Haut-parleur")))
    }
}
