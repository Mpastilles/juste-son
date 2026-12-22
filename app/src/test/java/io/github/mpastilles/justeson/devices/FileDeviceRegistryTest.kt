// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import io.github.mpastilles.justeson.correction.Correction
import io.github.mpastilles.justeson.correction.CorrectionCodec
import io.github.mpastilles.justeson.correction.FileCorrectionStore
import io.github.mpastilles.justeson.dsp.EqFilter
import io.github.mpastilles.justeson.dsp.EqProfile
import io.github.mpastilles.justeson.dsp.FilterType
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.TargetKind
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileDeviceRegistryTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun correction(output: String? = "Enceinte Bose", active: Boolean = true) = Correction(
        profile = EqProfile(-3.0, listOf(EqFilter(FilterType.PEAKING, 110.0, -5.0, 1.4), EqFilter(FilterType.LOW_SHELF, 80.0, 3.0, 0.7))),
        intensity = 0.8, active = active, target = TargetKind.ROOM, mode = MeasureMode.ROOM,
        freqsHz = doubleArrayOf(20.0, 100.0, 1000.0), measuredDb = doubleArrayOf(-3.0, 1.0, 0.0), targetDb = doubleArrayOf(0.0, 0.0, 0.0),
        correctionLowHz = 40.0, correctionHighHz = 5000.0, rmsErrorBeforeDb = 4.0,
        outputName = output, createdAtMs = 1_766_000_000_000L, pointCount = 5,
    )

    private fun device(addr: String, name: String = "Enceinte; Salon = 1", profiles: Int = 2, category: DeviceCategory? = DeviceCategory.SPEAKER): KnownDevice {
        val ps = (1..profiles).map { DeviceProfile("p$it", "Profil $it é", correction()) }
        return KnownDevice(DeviceKey(OutputKind.BLUETOOTH, addr), name, category, ps, ps.firstOrNull()?.id, true, 1_000L)
    }

    private fun files() = File(tmp.root, "devices.txt") to File(tmp.root, "correction.txt")

    @Test fun `aller-retour du registre et rechargement depuis le fichier`() {
        val (f, legacy) = files()
        val reg = FileDeviceRegistry(f, legacy)
        val a = device("AA:BB:CC:DD:EE:01")
        val b = device("AA:BB:CC:DD:EE:02", "Casque", 0, null).copy(enabled = false)
        reg.save(a); reg.save(b)
        val again = FileDeviceRegistry(f, legacy) // new instance: reads the file again
        assertEquals(2, again.all().size)
        val ra = again.get(a.key)!!
        assertEquals(a.name, ra.name)
        assertEquals(a.category, ra.category)
        assertEquals(a.activeProfileId, ra.activeProfileId)
        assertEquals(listOf("p1", "p2"), ra.profiles.map { it.id })
        assertEquals("Profil 2 é", ra.profiles[1].name)
        assertEquals(CorrectionCodec.encode(correction()), CorrectionCodec.encode(ra.profiles[0].correction))
        val rb = again.get(b.key)!!
        assertNull(rb.category); assertNull(rb.activeProfileId); assertFalse(rb.enabled)
        // replacement with the same key, then deletion
        again.save(ra.copy(name = "Renommée"))
        assertEquals(2, again.all().size)
        assertEquals("Renommée", FileDeviceRegistry(f, legacy).get(a.key)!!.name)
        again.remove(a.key)
        assertNull(FileDeviceRegistry(f, legacy).get(a.key))
        assertFalse(File(tmp.root, "devices.txt.tmp").exists())
    }

    @Test fun `fichier corrompu donne un registre vide sans planter`() {
        val (f, legacy) = files()
        for (junk in listOf("", "n'importe quoi", "justeson-devices 1\nligne sans egal", "justeson-devices 1\nname=orphelin", "justeson-devices 9\n")) {
            f.writeText(junk)
            val reg = FileDeviceRegistry(f, legacy)
            assertTrue("«$junk»", reg.all().isEmpty())
            assertNull(reg.get(DeviceKey(OutputKind.BLUETOOTH, "AA")))
        }
        // and the registry stays usable: the next save repairs the file
        val reg = FileDeviceRegistry(f, legacy)
        reg.save(device("AA:BB:CC:DD:EE:01"))
        assertEquals(1, FileDeviceRegistry(f, legacy).all().size)
        // an unreadable profile is discarded on its own, the device survives
        val good = DeviceCodec.encode(RegistryData(listOf(device("AA:BB:CC:DD:EE:03", profiles = 1))))
        f.writeText(good + "profile=p9;x;corrompu\n")
        val d = FileDeviceRegistry(f, legacy).all().single()
        assertEquals(listOf("p1"), d.profiles.map { it.id })
    }

    @Test fun `unknown line or field from a newer version keeps the devices and the original file`() {
        val (f, legacy) = files()
        val good = DeviceCodec.encode(RegistryData(listOf(device("AA:BB:CC:DD:EE:01", profiles = 1), device("AA:BB:CC:DD:EE:02", profiles = 1))))
        val lines = good.lines().toMutableList()
        val variants = listOf(
            lines.toMutableList().also { it.add(1, "studio=1") },                        // unknown top-level field
            lines.toMutableList().also { it.add(1, "stray line") },                      // line without '='
            lines.toMutableList().also { it.add(3, "colour=red") },                     // unknown device field
            lines.map { it.replace("category=SPEAKER", "category=STUDIO") },             // unknown category
        )
        for ((n, v) in variants.withIndex()) {
            val dir = tmp.newFolder("v$n")
            val file = File(dir, "devices.txt")
            val text = v.joinToString("\n")
            file.writeText(text)
            var t = 1L
            val reg = FileDeviceRegistry(file, null, clock = { t++ })
            assertEquals("variant $n", 2, reg.all().size)
            assertEquals("variant $n", listOf(1, 1), reg.all().map { it.profiles.size })
            // the startup save that used to wipe everything
            reg.save(device("AA:BB:CC:DD:EE:09", profiles = 0))
            assertEquals("variant $n", 3, FileDeviceRegistry(file, null).all().size)
            val kept = dir.listFiles()!!.filter { it.name.startsWith("devices.txt.kept-") }
            assertEquals("variant $n", 1, kept.size)
            assertEquals("variant $n", text, kept.single().readText())
        }
    }

    @Test fun `unreadable file is kept aside before being overwritten`() {
        val (f, legacy) = files()
        f.writeText("justeson-devices 9\ndevice=BLUETOOTH%7CAA\n")
        val reg = FileDeviceRegistry(f, legacy, clock = { 42L })
        assertTrue(reg.all().isEmpty())
        reg.save(device("AA:BB:CC:DD:EE:01"))
        assertEquals("justeson-devices 9\ndevice=BLUETOOTH%7CAA\n", File(tmp.root, "devices.txt.kept-42").readText())
    }

    @Test fun `leftover temporary file is never taken for the registry`() {
        val (f, legacy) = files()
        val leftover = File(tmp.root, "devices.txt.tmp")
        leftover.writeText(DeviceCodec.encode(RegistryData(listOf(device("AA:BB:CC:DD:EE:07")))))
        assertTrue(FileDeviceRegistry(f, legacy).all().isEmpty()) // no real file: empty registry
        val a = device("AA:BB:CC:DD:EE:01")
        f.writeText(DeviceCodec.encode(RegistryData(listOf(a))))
        val reg = FileDeviceRegistry(f, legacy)
        assertEquals(listOf(a.key), reg.all().map { it.key })
        reg.save(a)
        assertEquals(DeviceCodec.encode(RegistryData(listOf(a))), f.readText())
        assertFalse(leftover.exists())
    }

    @Test fun `empty file is reported as an incident, absent or complete file is not`() {
        val (f, legacy) = files()
        val incidents = ArrayList<String>()
        fun open() = FileDeviceRegistry(f, legacy, onIncident = { incidents += it })
        assertTrue(open().all().isEmpty())
        assertEquals(0, incidents.size)
        f.writeText("")
        val reg = open()
        assertTrue(reg.all().isEmpty())
        assertEquals(1, incidents.size)
        assertTrue(incidents.single(), "empty" in incidents.single())
        assertTrue(tmp.root.listFiles()!!.none { ".kept-" in it.name })
        reg.save(device("AA:BB:CC:DD:EE:01"))
        assertEquals(1, open().all().size)
        assertEquals(1, incidents.size)
    }

    @Test fun `kept copies are limited to the most recent ones, without duplicates`() {
        val (f, legacy) = files()
        fun kept() = tmp.root.listFiles()!!.map { it.name }.filter { ".kept-" in it }.toSet()
        for (t in 8L..15L) { // 8, 9, 10…: numeric order, not alphabetical
            f.writeText("damaged $t")
            FileDeviceRegistry(f, legacy, clock = { t }).all()
        }
        assertEquals((11L..15L).map { "devices.txt.kept-$it" }.toSet(), kept())
        // same content read again at the next start: no new copy, nothing purged
        FileDeviceRegistry(f, legacy, clock = { 16L }).all()
        assertEquals((11L..15L).map { "devices.txt.kept-$it" }.toSet(), kept())
        // clock gone back: the new copy is kept all the same
        f.writeText("damaged later")
        FileDeviceRegistry(f, legacy, clock = { 1L }).all()
        assertEquals((listOf(1L) + (12L..15L)).map { "devices.txt.kept-$it" }.toSet(), kept())
    }

    @Test fun `complete file leaves no copy`() {
        val (f, legacy) = files()
        f.writeText(DeviceCodec.encode(RegistryData(listOf(device("AA:BB:CC:DD:EE:01")))))
        FileDeviceRegistry(f, legacy).save(device("AA:BB:CC:DD:EE:02"))
        assertTrue(tmp.root.listFiles()!!.none { it.name.contains(".kept-") })
    }

    @Test fun `deux appareils du meme nom restent distincts`() {
        val (f, legacy) = files()
        val reg = FileDeviceRegistry(f, legacy)
        val a = device("AA:AA:AA:AA:AA:01", "Bose SoundLink", 1)
        val b = device("AA:AA:AA:AA:AA:02", "Bose SoundLink", 1)
        reg.save(a); reg.save(b)
        reg.save(b.copy(activeProfileId = null))
        val again = FileDeviceRegistry(f, legacy)
        assertEquals(2, again.all().size)
        assertEquals("p1", again.get(a.key)!!.activeProfileId)
        assertNull(again.get(b.key)!!.activeProfileId)
        // the engine's selection does not mix them up either: profile of a, nothing for b
        assertNotNull(DefaultProfileSelector.select(CurrentOutput(a.key, "Bose SoundLink", 44_100), again))
        assertNull(DefaultProfileSelector.select(CurrentOutput(b.key, "Bose SoundLink", 44_100), again))
        // same name, no address in common: unknown
        assertNull(again.get(DeviceKey(OutputKind.BLUETOOTH, "AA:AA:AA:AA:AA:03")))
    }

    @Test fun `migration de la correction du sprint 3 vers l'appareil mesure`() {
        val (f, legacy) = files()
        FileCorrectionStore(legacy).save(correction("Enceinte Bose"))
        val reg = FileDeviceRegistry(f, legacy, "Profil 1", clock = { 5_000L })
        assertTrue(reg.all().isEmpty()) // no known address: nothing is made up
        assertFalse("ancien fichier supprimé", legacy.exists())
        assertEquals("Enceinte Bose", reg.pendingLegacyName())
        // the pending correction survives a restart
        val reg2 = FileDeviceRegistry(f, legacy, "Profil 1", clock = { 5_000L })
        assertEquals("Enceinte Bose", reg2.pendingLegacyName())
        // another name, or a non-Bluetooth device: nothing
        val key = DeviceKey(OutputKind.BLUETOOTH, "11:22:33:44:55:66")
        assertNull(reg2.claimLegacy(key, "Autre enceinte"))
        assertNull(reg2.claimLegacy(DeviceKey(OutputKind.BUILTIN_SPEAKER, "builtin"), "Enceinte Bose"))
        // first connection of the device with this name
        val d = reg2.claimLegacy(key, "Enceinte Bose")!!
        assertEquals(DeviceCategory.SPEAKER, d.category)
        assertEquals("Profil 1", d.activeProfile!!.name)
        assertTrue(d.enabled)
        assertEquals(5_000L, d.firstSeenMs)
        assertNull(reg2.pendingLegacyName())
        assertNull(reg2.claimLegacy(DeviceKey(OutputKind.BLUETOOTH, "AA:AA:AA:AA:AA:AA"), "Enceinte Bose")) // only once
        val reloaded = FileDeviceRegistry(f, legacy).get(key)!!
        assertEquals(CorrectionCodec.encode(correction("Enceinte Bose")), CorrectionCodec.encode(reloaded.activeProfile!!.correction))
        assertNull(FileDeviceRegistry(f, legacy).pendingLegacyName())
    }

    @Test fun `migration rattache aussi un appareil deja cree sans profil, et respecte une correction desactivee`() {
        val (f, legacy) = files()
        FileCorrectionStore(legacy).save(correction("Bose", active = false))
        val reg = FileDeviceRegistry(f, legacy)
        val key = DeviceKey(OutputKind.BLUETOOTH, "11:22:33:44:55:66")
        reg.save(KnownDevice(key, "Bose", null, emptyList(), null, true, 10L)) // created by the service as a "new device"
        val d = reg.claimLegacy(key, "Bose")!!
        assertEquals(1, reg.all().size)
        assertEquals(DeviceCategory.SPEAKER, d.category)
        assertEquals(10L, d.firstSeenMs)
        assertFalse(d.enabled)
        assertEquals(1, d.profiles.size)
    }

    @Test fun `ancien fichier illisible supprime sans erreur`() {
        val (f, legacy) = files()
        legacy.writeText("pas une correction")
        val reg = FileDeviceRegistry(f, legacy)
        assertTrue(reg.all().isEmpty())
        assertNull(reg.pendingLegacyName())
        assertFalse(legacy.exists())
    }

    @Test fun `acces concurrents depuis deux threads`() {
        val (f, legacy) = files()
        val reg = FileDeviceRegistry(f, legacy)
        val threads = (1..4).map { t ->
            Thread { repeat(10) { i -> reg.save(device("AA:00:00:00:0$t:0$i", "T$t-$i", 1)); reg.all() } }
        }
        threads.forEach { it.start() }; threads.forEach { it.join() }
        assertEquals(40, reg.all().size)
        assertEquals(40, FileDeviceRegistry(f, legacy).all().size)
    }

    @Test fun `regles pures des appareils`() {
        assertEquals(TargetKind.ROOM, DeviceLogic.defaultTarget(DeviceCategory.SPEAKER))
        assertEquals(TargetKind.ROOM, DeviceLogic.defaultTarget(DeviceCategory.OTHER))
        assertEquals(TargetKind.CAR, DeviceLogic.defaultTarget(DeviceCategory.CAR))
        assertEquals(TargetKind.FLAT, DeviceLogic.defaultTarget(DeviceCategory.EARBUDS))
        assertEquals(TargetKind.FLAT, DeviceLogic.defaultTarget(DeviceCategory.HEADPHONES))
        assertEquals("Profil 1", DeviceLogic.nextProfileName(emptyList(), "Profil"))
        assertEquals("Profil 4", DeviceLogic.nextProfileName(listOf("Profil 1", "Salon", "Profil 3"), "Profil"))
        assertEquals("Profil 3", DeviceLogic.nextProfileName(listOf("Profil 2"), "Profil"))
        val k = DeviceKey(OutputKind.BLUETOOTH, "AA:BB:CC:DD:EE:FF")
        assertEquals("BLUETOOTH|AA:BB:CC:DD:EE:FF", DeviceLogic.keyString(k))
        assertEquals(k, DeviceLogic.parseKey(DeviceLogic.keyString(k)))
        assertNull(DeviceLogic.parseKey("n'importe quoi")); assertNull(DeviceLogic.parseKey("BLUETOOTH|")); assertNull(DeviceLogic.parseKey(null))
        val old = device("01", "Ancien", 0).copy(firstSeenMs = 1)
        val newer = device("02", "Récent", 0, null).copy(firstSeenMs = 9)
        val newest = device("03", "Dernier", 0, null).copy(firstSeenMs = 20)
        val zed = device("04", "Zed", 0)
        assertEquals(listOf("Dernier", "Récent", "Ancien", "Zed"), DeviceLogic.sortForList(listOf(zed, old, newer, newest)).map { it.name })
    }
}
