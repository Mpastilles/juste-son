// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import io.github.mpastilles.justeson.correction.Correction
import io.github.mpastilles.justeson.dsp.EqProfile
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.TargetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** "Undo" after a deletion (D58): what is put back, and what done since is kept. */
class UndoDeleteTest {
    private fun correction() = Correction(
        profile = EqProfile(-1.0, emptyList()), target = TargetKind.ROOM, mode = MeasureMode.ROOM,
        freqsHz = DoubleArray(0), measuredDb = DoubleArray(0), targetDb = DoubleArray(0),
        correctionLowHz = 40.0, correctionHighHz = 5_000.0, rmsErrorBeforeDb = 0.0, outputName = null, createdAtMs = 0,
    )
    private val key = DeviceKey(OutputKind.BLUETOOTH, "AA:BB:CC:DD:EE:01")
    private fun p(id: String, name: String = "Profil $id") = DeviceProfile(id, name, correction())
    private fun dev(active: String?, vararg profiles: DeviceProfile, name: String = "Bose") =
        KnownDevice(key, name, DeviceCategory.SPEAKER, profiles.toList(), active, true, 0)

    @Test fun `forgotten device comes back whole`() {
        val before = dev("b", p("a"), p("b"))
        assertEquals(before, UndoDelete.merge(null, before, wholeDevice = true))
    }

    @Test fun `deleted active profile comes back at its place and active again`() {
        val before = dev("b", p("a"), p("b"), p("c"))
        val after = dev(null, p("a"), p("c"))
        val r = UndoDelete.merge(after, before, wholeDevice = false)
        assertEquals(listOf("a", "b", "c"), r.profiles.map { it.id })
        assertEquals("b", r.activeProfileId)
    }

    @Test fun `changes made since the deletion are kept`() {
        val before = dev("b", p("a"), p("b"))
        // Since: "a" renamed, "a" chosen as active, device renamed, a new profile "n" added.
        val now = dev("a", p("a", "Salon"), p("n"), name = "Bose cuisine")
        val r = UndoDelete.merge(now, before, wholeDevice = false)
        assertEquals(listOf("a", "b", "n"), r.profiles.map { it.id })
        assertEquals("Salon", r.profiles[0].name)
        assertEquals("a", r.activeProfileId)
        assertEquals("Bose cuisine", r.name)
    }

    // Found on the emulator: the forgotten device was the current output, and the app re-created it blank at once.
    @Test fun `forgotten device re-created blank gets its settings and profiles back`() {
        val before = KnownDevice(key, "Bose", DeviceCategory.SPEAKER, listOf(p("a")), "a", true, 5)
        val blank = KnownDevice(key, "Bose Solo", null, emptyList(), null, false, 99)
        assertEquals(before, UndoDelete.merge(blank, before, wholeDevice = true))
    }

    @Test fun `undo is offered once, for the same device, within the window`() {
        val before = dev("a", p("a"))
        UndoDelete.offer(before, false, "msg", nowMs = 1_000)
        assertNull(UndoDelete.take(DeviceKey(OutputKind.WIRED, "wired"), nowMs = 2_000))
        assertNotNull(UndoDelete.take(key, nowMs = 2_000))
        assertNull(UndoDelete.take(key, nowMs = 2_000))
        UndoDelete.offer(before, false, "msg", nowMs = 1_000)
        assertNull(UndoDelete.take(key, nowMs = 1_000 + UndoDelete.WINDOW_MS + 1))
    }
}
