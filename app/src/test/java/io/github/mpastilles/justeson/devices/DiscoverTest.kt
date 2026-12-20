// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Discovery of the current output, shared by the engine and the "Refresh" button of the device list. */
class DiscoverTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun registry() = FileDeviceRegistry(tmp.newFile("devices.txt").also { it.delete() }, tmp.newFile("correction.txt").also { it.delete() })
    private fun output(address: String, name: String) = CurrentOutput(DeviceKey(OutputKind.BLUETOOTH, address), name, 44_100)

    @Test fun nouvelAppareilEnregistreUneSeuleFois() {
        val reg = registry()
        val o = output("0A:1B:2C:3D:52:06", "Enceinte")
        val first = DeviceLogic.discover(o, reg, 10L)
        assertTrue(first.isNew)
        assertEquals(0, first.merged)
        val d = reg.get(o.key)!!
        assertEquals("Enceinte", d.name)
        assertNull(d.category)
        assertTrue(d.enabled)
        assertEquals(10L, d.firstSeenMs)
        // Second press of the button (or the engine afterwards): nothing changes.
        assertFalse(DeviceLogic.discover(o, reg, 20L).isNew)
        assertEquals(1, reg.all().size)
        assertEquals(10L, reg.get(o.key)!!.firstSeenMs)
    }

    @Test fun entreeMasqueeFusionneeDansLAppareilReel() {
        val reg = registry()
        DeviceLogic.discover(output("XX:XX:XX:XX:52:06", "Enceinte"), reg, 10L)
        val found = DeviceLogic.discover(output("0A:1B:2C:3D:52:06", "Enceinte"), reg, 20L)
        assertEquals(1, found.merged)
        assertFalse(found.isNew)
        assertEquals(listOf("0A:1B:2C:3D:52:06"), reg.all().map { it.key.address })
    }

    @Test fun hautParleurInterneDesactiveParDefaut() {
        val reg = registry()
        val o = CurrentOutput(DeviceKey(OutputKind.BUILTIN_SPEAKER, DeviceLogic.BUILTIN_ADDRESS), "Haut-parleur", 48_000)
        assertTrue(DeviceLogic.discover(o, reg, 0L).isNew)
        assertFalse(reg.get(o.key)!!.enabled)
    }
}
