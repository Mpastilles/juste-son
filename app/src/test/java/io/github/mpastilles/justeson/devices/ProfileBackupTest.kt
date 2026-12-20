// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import io.github.mpastilles.justeson.correction.Correction
import io.github.mpastilles.justeson.dsp.EqProfile
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.TargetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Backup and restore of profiles (sprint 7). */
class ProfileBackupTest {
    private fun corr(preamp: Double) = Correction(
        profile = EqProfile(preamp, emptyList()), target = TargetKind.ROOM, mode = MeasureMode.ROOM,
        freqsHz = doubleArrayOf(100.0, 1000.0), measuredDb = doubleArrayOf(1.0, 0.0), targetDb = doubleArrayOf(0.0, 0.0),
        correctionLowHz = 40.0, correctionHighHz = 5_000.0, rmsErrorBeforeDb = 1.0, outputName = null, createdAtMs = 5,
    )
    private fun dev(addr: String, active: String?, vararg ids: String, cat: DeviceCategory? = DeviceCategory.SPEAKER, name: String = addr) =
        KnownDevice(DeviceKey(OutputKind.BLUETOOTH, addr), name, cat, ids.map { DeviceProfile(it, "P$it", corr(-1.5)) }, active, true, 1)

    @Test fun `export puis lecture redonne les memes appareils et profils`() {
        val devices = listOf(dev("AA", "1", "1", "2"), dev("BB", null, cat = null))
        val back = ProfileBackup.read(ProfileBackup.export(devices))!!
        assertEquals(devices.map { it.key }, back.map { it.key })
        assertEquals(listOf("1", "2"), back[0].profiles.map { it.id })
        assertEquals(-1.5, back[0].profiles[0].correction.profile.preampDb, 1e-9)
        assertEquals("1", back[0].activeProfileId)
    }

    @Test fun `fichier illisible ou vide refuse`() {
        assertNull(ProfileBackup.read("n'importe quoi"))
        assertNull(ProfileBackup.read(ProfileBackup.export(emptyList())))
    }

    @Test fun `restauration sur une app vide ajoute tout`() {
        val m = ProfileBackup.merge(emptyList(), listOf(dev("AA", "1", "1", "2"), dev("BB", "3", "3")))
        assertEquals(2, m.addedDevices); assertEquals(3, m.addedProfiles)
        assertEquals("1", m.devices[0].activeProfileId)
    }

    @Test fun `fusion sans ecraser l'existant`() {
        val current = listOf(dev("AA", null, "1", name = "Mon enceinte", cat = DeviceCategory.OTHER))
        val m = ProfileBackup.merge(current, listOf(dev("AA", "2", "1", "2", name = "Ancien nom")))
        assertEquals(0, m.addedDevices); assertEquals(1, m.addedProfiles)
        val d = m.devices.single()
        assertEquals("Mon enceinte", d.name); assertEquals(DeviceCategory.OTHER, d.category)
        assertEquals(listOf("1", "2"), d.profiles.map { it.id })
        assertEquals("2", d.activeProfileId)  // no active profile before: taken from the backup
        // Importing twice duplicates nothing.
        assertEquals(0, ProfileBackup.merge(m.devices, listOf(dev("AA", "2", "1", "2"))).addedProfiles)
    }

    @Test fun `a backup of 60 full room profiles fits the backup limit`() {
        // Full profile as the app saves it: 1/48-octave curves (measured, target, design input, spread), 10 filters.
        val grid = io.github.mpastilles.justeson.dsp.LogGrid.create()
        val curve = DoubleArray(grid.size) { -3.123456789 + it * 0.0123456789 }
        val filters = (1..10).map { io.github.mpastilles.justeson.dsp.EqFilter(io.github.mpastilles.justeson.dsp.FilterType.PEAKING, 100.0 * it + 0.123456789, -3.123456789, 1.23456789) }
        val full = corr(-1.5).copy(
            profile = EqProfile(-1.9, filters), originalProfile = EqProfile(-1.9, filters),
            freqsHz = grid, measuredDb = curve, targetDb = curve, designInputDb = curve, stdDevDb = curve,
        )
        val devices = (1..6).map { d ->
            KnownDevice(DeviceKey(OutputKind.BLUETOOTH, "AA:00:00:00:00:0$d"), "D$d", DeviceCategory.SPEAKER,
                (1..10).map { DeviceProfile("$d-$it", "P$it", full) }, "$d-1", true, 1)
        }
        val bytes = ProfileBackup.export(devices).toByteArray(Charsets.UTF_8).size
        val perProfile = bytes / 60
        println("backup: $bytes bytes, $perProfile per profile")
        // Beyond the 2 MiB of an ordinary import (refused before), within the backup limit.
        org.junit.Assert.assertTrue(bytes > io.github.mpastilles.justeson.imports.ImportLogic.MAX_FILE_BYTES)
        org.junit.Assert.assertTrue(bytes < io.github.mpastilles.justeson.imports.ImportLogic.MAX_BACKUP_BYTES)
        org.junit.Assert.assertTrue("≈ 300 profiles at least", io.github.mpastilles.justeson.imports.ImportLogic.MAX_BACKUP_BYTES / perProfile >= 250)
        assertEquals(60, ProfileBackup.read(ProfileBackup.export(devices))!!.sumOf { it.profiles.size })
    }
}
