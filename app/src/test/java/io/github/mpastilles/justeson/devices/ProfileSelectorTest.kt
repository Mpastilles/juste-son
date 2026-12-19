// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import android.media.AudioDeviceInfo
import io.github.mpastilles.justeson.correction.Correction
import io.github.mpastilles.justeson.dsp.EqProfile
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.TargetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Règle de bascule du moteur (sprint 4). */
class ProfileSelectorTest {
    private class MemoryRegistry(vararg devices: KnownDevice) : DeviceRegistry {
        val map = LinkedHashMap<DeviceKey, KnownDevice>().apply { devices.forEach { put(it.key, it) } }
        override fun all() = map.values.toList()
        override fun get(key: DeviceKey) = map[key]
        override fun save(device: KnownDevice) { map[device.key] = device }
        override fun remove(key: DeviceKey) { map.remove(key) }
    }

    private fun correction(preamp: Double) = Correction(
        profile = EqProfile(preamp, emptyList()), target = TargetKind.ROOM, mode = MeasureMode.ROOM,
        freqsHz = DoubleArray(0), measuredDb = DoubleArray(0), targetDb = DoubleArray(0),
        correctionLowHz = 40.0, correctionHighHz = 5_000.0, rmsErrorBeforeDb = 0.0, outputName = null, createdAtMs = 0,
    )

    private fun bt(address: String) = DeviceKey(OutputKind.BLUETOOTH, address)
    private fun profile(id: String) = DeviceProfile(id, "Profil $id", correction(-1.0))
    private fun device(key: DeviceKey, name: String, active: String?, enabled: Boolean = true, vararg ids: String) =
        KnownDevice(key, name, DeviceCategory.SPEAKER, ids.map { profile(it) }, active, enabled, 0)
    private fun out(key: DeviceKey, name: String) = CurrentOutput(key, name, 44_100)

    private val bose = bt("AA:BB:CC:DD:EE:01")

    @Test fun `profil actif de l'appareil connecte`() {
        val reg = MemoryRegistry(device(bose, "Bose Solo", "chambre", true, "salon", "chambre"))
        assertEquals("chambre", DefaultProfileSelector.select(out(bose, "Bose Solo"), reg)?.id)
    }

    @Test fun `appareil inconnu ou aucune sortie donne aucune correction`() {
        val reg = MemoryRegistry(device(bose, "Bose Solo", "salon", true, "salon"))
        assertNull(DefaultProfileSelector.select(out(bt("11:22:33:44:55:66"), "Sony"), reg))
        assertNull(DefaultProfileSelector.select(null, reg))
    }

    @Test fun `appareil desactive donne aucune correction`() {
        val reg = MemoryRegistry(device(bose, "Bose Solo", "salon", false, "salon"))
        assertNull(DefaultProfileSelector.select(out(bose, "Bose Solo"), reg))
    }

    @Test fun `deux appareils du meme nom distingues par l'adresse`() {
        val other = bt("AA:BB:CC:DD:EE:02")
        val reg = MemoryRegistry(
            device(bose, "Bose Solo", "a", true, "a"),
            device(other, "Bose Solo", "b", true, "b"),
        )
        assertEquals("a", DefaultProfileSelector.select(out(bose, "Bose Solo"), reg)?.id)
        assertEquals("b", DefaultProfileSelector.select(out(other, "Bose Solo"), reg)?.id)
        // Adresse en minuscules (ancien fichier) : retrouvée quand même, jamais par le nom.
        assertEquals("b", DefaultProfileSelector.select(out(bt("aa:bb:cc:dd:ee:02"), "Bose Solo"), reg)?.id)
    }

    @Test fun `profil actif absent ou non choisi donne aucune correction`() {
        val reg = MemoryRegistry(device(bose, "Bose Solo", "supprime", true, "salon"))
        assertNull(DefaultProfileSelector.select(out(bose, "Bose Solo"), reg))
        reg.save(device(bose, "Bose Solo", null, true, "salon"))
        assertNull(DefaultProfileSelector.select(out(bose, "Bose Solo"), reg))
    }

    @Test fun `nouvel appareil active en Bluetooth seulement`() {
        val builtin = OutputWatcher.keyFor(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "")
        val wired = OutputWatcher.keyFor(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, "")
        assertEquals(DeviceKey(OutputKind.BUILTIN_SPEAKER, "builtin"), builtin)
        assertEquals(DeviceKey(OutputKind.WIRED, "wired"), wired)
        assertFalse(DefaultProfileSelector.newDevice(out(builtin, "Haut-parleur"), 1).enabled)
        assertFalse(DefaultProfileSelector.newDevice(out(wired, "Filaire"), 1).enabled)
        val n = DefaultProfileSelector.newDevice(out(bose, "Bose Solo"), 7)
        assertTrue(n.enabled)
        assertNull(n.category)
        assertNull(n.activeProfileId)
        assertEquals(7L, n.firstSeenMs)
    }

    @Test fun `cle Bluetooth en majuscules et extra device_key reversible`() {
        val k = OutputWatcher.keyFor(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "aa:bb:cc:dd:ee:01")
        assertEquals(bose, k)
        assertEquals("BLUETOOTH|AA:BB:CC:DD:EE:01", OutputWatcher.encodeKey(k))
        assertEquals(k, OutputWatcher.decodeKey(OutputWatcher.encodeKey(k)))
        // HFP (SCO) et A2DP du même casque : même appareil.
        assertEquals(k, OutputWatcher.keyFor(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, "AA:BB:CC:DD:EE:01"))
        assertNull(OutputWatcher.decodeKey("n'importe quoi"))
    }
}
