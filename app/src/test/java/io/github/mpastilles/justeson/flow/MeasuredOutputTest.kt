// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.flow

import io.github.mpastilles.justeson.devices.DeviceKey
import io.github.mpastilles.justeson.devices.OutputKind
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.PointResult
import io.github.mpastilles.justeson.measure.TargetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The correction is saved on the output that was measured, never on another one. */
class MeasuredOutputTest {
    private val bose = DeviceKey(OutputKind.BLUETOOTH, "0A:1B:2C:3D:52:06")
    private val phone = DeviceKey(OutputKind.BUILTIN_SPEAKER, "builtin")
    private fun ok() = PointResult(true, emptyList(), "", doubleArrayOf(100.0), doubleArrayOf(0.0), 40.0, -10.0, 0.2, 100.0, 0.0)

    private fun session(vararg outputs: DeviceKey?) {
        MeasureSession.start(MeasureMode.ROOM, TargetKind.ROOM, outputs.size)
        MeasureSession.entries.forEachIndexed { i, e ->
            e.outputKey = outputs.getOrNull(i)
            e.outputName = if (outputs.getOrNull(i) == bose) "Bose" else "Phone"
            e.result = ok()
        }
    }

    @Test fun `same output allows saving`() {
        session(bose, bose, bose)
        assertEquals(MeasureSession.OutputMatch.SAME, MeasureSession.outputMatch(bose))
        assertEquals("Bose", MeasureSession.measuredName())
    }

    @Test fun `speaker switched off before Apply is refused`() {
        session(bose, bose, bose)
        assertEquals(MeasureSession.OutputMatch.OTHER, MeasureSession.outputMatch(phone))
        assertEquals(MeasureSession.OutputMatch.OTHER, MeasureSession.outputMatch(null))
    }

    @Test fun `points on different outputs are refused`() {
        session(bose, phone, bose)
        assertEquals(MeasureSession.OutputMatch.MIXED, MeasureSession.outputMatch(bose))
    }

    @Test fun `failed or unmeasured points do not count`() {
        session(bose, phone, bose)
        MeasureSession.entries[1].result = PointResult(false, emptyList(), "", doubleArrayOf(100.0), doubleArrayOf(0.0), 5.0, -10.0, 0.2, 100.0, 0.0)
        assertEquals(MeasureSession.OutputMatch.SAME, MeasureSession.outputMatch(bose))
    }

    @Test fun `unidentified outputs keep the previous behaviour`() {
        session(null, null, null)
        assertEquals(MeasureSession.OutputMatch.SAME, MeasureSession.outputMatch(phone))
        assertNull(MeasureSession.measuredName())
    }
}
