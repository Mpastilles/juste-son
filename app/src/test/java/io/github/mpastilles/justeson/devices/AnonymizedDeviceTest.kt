// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import io.github.mpastilles.justeson.correction.Correction
import io.github.mpastilles.justeson.dsp.EqProfile
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.TargetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Appareil vu sans l'autorisation Bluetooth (adresse masquée « XX:XX:XX:XX:52:06 »), puis avec : vraie
 * adresse retrouvée parmi les appareils appairés, entrée masquée fusionnée dans l'appareil réel.
 * Cas vu sur le téléphone de test : réinstallation, import de la sauvegarde, puis autorisation accordée.
 */
class AnonymizedDeviceTest {
    private val real = "0A:1B:2C:3D:52:06"
    private val anon = "XX:XX:XX:XX:52:06"
    private fun bt(a: String) = DeviceKey(OutputKind.BLUETOOTH, a)

    private val correction = Correction(
        profile = EqProfile(0.0, emptyList()), target = TargetKind.ROOM, mode = MeasureMode.ROOM,
        freqsHz = DoubleArray(0), measuredDb = DoubleArray(0), targetDb = DoubleArray(0),
        correctionLowHz = 40.0, correctionHighHz = 5_000.0, rmsErrorBeforeDb = 0.0, outputName = null, createdAtMs = 0,
    )

    private fun device(a: String, name: String, vararg profiles: String, active: String? = profiles.firstOrNull(),
                       category: DeviceCategory? = null, seen: Long = 0) =
        KnownDevice(bt(a), name, category, profiles.map { DeviceProfile(it, it, correction) }, active, true, seen)

    @Test fun adresseMasqueeReconnue() {
        assertTrue(DeviceLogic.isAnonymized(bt(anon)))
        assertFalse(DeviceLogic.isAnonymized(bt(real)))
        assertFalse(DeviceLogic.isAnonymized(DeviceKey(OutputKind.WIRED, "wired")))
    }

    @Test fun vraieAdresseRetrouveeParmiLesAppareilsAppaires() {
        val bonded = listOf("AA:BB:CC:DD:EE:FF" to "WF-1000XM5", real.lowercase() to "Bose Solo system")
        assertEquals(real, DeviceLogic.resolveAnonymized(anon, "Bose Solo system", bonded))
        // Le nom n'est exigé qu'en cas d'ambiguïté.
        assertEquals(real, DeviceLogic.resolveAnonymized(anon, "Autre nom", bonded))
    }

    @Test fun ambiguOuAbsentDonneNull() {
        val twins = listOf("11:22:33:44:52:06" to "Bose Solo system", "55:66:77:88:52:06" to "Bose Solo system")
        assertNull(DeviceLogic.resolveAnonymized(anon, "Bose Solo system", twins))
        val twinsNamed = listOf("11:22:33:44:52:06" to "JBL", real to "Bose Solo system")
        assertEquals(real, DeviceLogic.resolveAnonymized(anon, "Bose Solo system", twinsNamed))
        assertNull(DeviceLogic.resolveAnonymized(anon, "Bose Solo system", listOf("AA:BB:CC:DD:EE:FF" to "Bose Solo system")))
        assertNull(DeviceLogic.resolveAnonymized(real, "Bose Solo system", listOf(real to "Bose Solo system")))
    }

    @Test fun entreeMasqueeVideSupprimeeQuandLAppareilReelExiste() {
        val devices = listOf(device(anon, "Bose Solo system"), device(real, "Bose Solo system", "p1", category = DeviceCategory.SPEAKER))
        val m = DeviceLogic.mergeAnonymized(bt(real), "Bose Solo system", devices)!!
        assertEquals(listOf(bt(anon)), m.remove)
        assertEquals(bt(real), m.save.key)
        assertEquals(listOf("p1"), m.save.profiles.map { it.id })
        assertEquals("p1", m.save.activeProfileId)
        assertEquals(DeviceCategory.SPEAKER, m.save.category)
    }

    @Test fun profilsDeLEntreeMasqueeAjoutesALAppareilReel() {
        val devices = listOf(device(anon, "Bose Solo system", "p2"), device(real, "Bose Solo system", "p1"))
        val m = DeviceLogic.mergeAnonymized(bt(real), "Bose Solo system", devices)!!
        assertEquals(listOf("p1", "p2"), m.save.profiles.map { it.id })
        assertEquals("p1", m.save.activeProfileId)  // le profil actif de l'appareil réel reste
    }

    @Test fun sansAppareilReelLEntreeMasqueePrendLaVraieAdresse() {
        val devices = listOf(device(anon, "Bose Solo system", "p1", category = DeviceCategory.SPEAKER, seen = 42))
        val m = DeviceLogic.mergeAnonymized(bt(real), "Bose Solo system", devices)!!
        assertEquals(bt(real), m.save.key)
        assertEquals(listOf(bt(anon)), m.remove)
        assertEquals(listOf("p1"), m.save.profiles.map { it.id })
        assertEquals(42L, m.save.firstSeenMs)
    }

    @Test fun rienAFusionner() {
        // Autre appareil (autres octets), autre nom, ou clé elle-même masquée : on ne touche à rien.
        val other = listOf(device("XX:XX:XX:XX:AB:CD", "Bose Solo system", "p9"), device(real, "Bose Solo system", "p1"))
        assertNull(DeviceLogic.mergeAnonymized(bt(real), "Bose Solo system", other))
        val otherName = listOf(device(anon, "JBL Flip", "p9"), device(real, "Bose Solo system", "p1"))
        assertNull(DeviceLogic.mergeAnonymized(bt(real), "Bose Solo system", otherName))
        assertNull(DeviceLogic.mergeAnonymized(bt(anon), "Bose Solo system", listOf(device(anon, "Bose Solo system"))))
    }
}
