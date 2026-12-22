// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.imports

import io.github.mpastilles.justeson.Guide
import io.github.mpastilles.justeson.correction.ImportedCorrection
import io.github.mpastilles.justeson.devices.DeviceCategory
import io.github.mpastilles.justeson.devices.OutputKind
import io.github.mpastilles.justeson.dsp.EqFilter
import io.github.mpastilles.justeson.dsp.EqProfile
import io.github.mpastilles.justeson.dsp.FilterType
import io.github.mpastilles.justeson.dsp.HeadphoneTarget
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.TargetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportLogicTest {
    @Test fun defaultTargetFollowsCategory() {
        assertEquals(HeadphoneTarget.HARMAN_IN_EAR_2019, ImportLogic.defaultTarget(DeviceCategory.EARBUDS))
        assertEquals(HeadphoneTarget.HARMAN_OVER_EAR_2018, ImportLogic.defaultTarget(DeviceCategory.HEADPHONES))
        assertEquals(HeadphoneTarget.HARMAN_IN_EAR_2019, ImportLogic.defaultTarget(null))
        assertEquals(HeadphoneTarget.HARMAN_IN_EAR_2019, ImportLogic.defaultTarget(DeviceCategory.OTHER))
    }

    @Test fun asksToConnectHeadphonesUnlessTheOutputCanBeThem() {
        assertFalse(ImportLogic.headphonesConnected(null, null))
        assertFalse(ImportLogic.headphonesConnected(OutputKind.BUILTIN_SPEAKER, DeviceCategory.OTHER))
        assertFalse(ImportLogic.headphonesConnected(OutputKind.BLUETOOTH, DeviceCategory.SPEAKER))
        assertFalse(ImportLogic.headphonesConnected(OutputKind.BLUETOOTH, DeviceCategory.CAR))
        assertTrue(ImportLogic.headphonesConnected(OutputKind.BLUETOOTH, null)) // just connected, type to choose
        assertTrue(ImportLogic.headphonesConnected(OutputKind.BLUETOOTH, DeviceCategory.EARBUDS))
        assertTrue(ImportLogic.headphonesConnected(OutputKind.WIRED, DeviceCategory.HEADPHONES))
    }

    @Test fun targetListStartsWithTheDefaultAndKeepsAll() {
        val l = ImportLogic.targetsFor(DeviceCategory.HEADPHONES)
        assertEquals(HeadphoneTarget.HARMAN_OVER_EAR_2018, l.first())
        assertEquals(HeadphoneTarget.values().toSet(), l.toSet())
        assertEquals(HeadphoneTarget.values().size, l.size)
    }

    @Test fun profileNameComesFromTheFileName() {
        assertEquals("Sony WF-1000XM5 ParametricEQ", ImportLogic.defaultProfileName("Sony WF-1000XM5 ParametricEQ.txt", "x"))
        assertEquals("mesure", ImportLogic.defaultProfileName("dossier/mesure.csv", "x"))
        assertEquals(".bashrc", ImportLogic.defaultProfileName(".bashrc", "x"))
        assertEquals("a.b", ImportLogic.defaultProfileName("a.b.txt", "x"))
        assertEquals("Profil importé", ImportLogic.defaultProfileName("", "Profil importé"))
        assertEquals("Profil importé", ImportLogic.defaultProfileName(null, "Profil importé"))
        assertEquals(60, ImportLogic.defaultProfileName("a".repeat(100) + ".txt", "x").length)
    }

    @Test fun categoryFromTarget() {
        assertEquals(DeviceCategory.EARBUDS, ImportLogic.categoryForTarget(HeadphoneTarget.HARMAN_IN_EAR_2019))
        assertEquals(DeviceCategory.EARBUDS, ImportLogic.categoryForTarget(HeadphoneTarget.HARMAN_IN_EAR_2019_NO_BASS))
        assertEquals(DeviceCategory.HEADPHONES, ImportLogic.categoryForTarget(HeadphoneTarget.HARMAN_OVER_EAR_2018))
        assertEquals(DeviceCategory.HEADPHONES, ImportLogic.categoryForTarget(HeadphoneTarget.DIFFUSE_FIELD))
        // A category already chosen is never changed; without a target (ParametricEQ): earbuds.
        assertEquals(DeviceCategory.SPEAKER, ImportLogic.categoryToSave(DeviceCategory.SPEAKER, HeadphoneTarget.HARMAN_IN_EAR_2019))
        assertEquals(DeviceCategory.HEADPHONES, ImportLogic.categoryToSave(null, HeadphoneTarget.HARMAN_OVER_EAR_2018))
        assertEquals(DeviceCategory.EARBUDS, ImportLogic.categoryToSave(null, null))
    }

    @Test fun everyTargetHasATargetKindOfTheSameName() {
        for (t in HeadphoneTarget.values()) assertEquals(t.name, ImportedCorrection.targetKind(t).name)
        assertEquals(TargetKind.FLAT, ImportedCorrection.targetKind(HeadphoneTarget.FLAT))
    }

    @Test fun profileOnlyCorrectionIsRecognised() {
        val p = EqProfile(-3.0, listOf(EqFilter(FilterType.PEAKING, 1000.0, 2.0, 1.0)))
        val c = ImportedCorrection.fromProfile(p, 123L)
        assertEquals(MeasureMode.IMPORT, c.mode)
        assertEquals(c.freqsHz.size, c.measuredDb.size)
        assertEquals(c.freqsHz.size, c.targetDb.size)
        assertEquals(20.0, c.correctionLowHz, 0.5)
        assertEquals(20000.0, c.correctionHighHz, 150.0) // edges of the 1/48-octave grid
        assertEquals(p, c.originalProfile)
        assertTrue(ImportLogic.isProfileOnly(c))
        // The profile screen never explains the room targets for an imported profile.
        assertEquals(Guide.HEADPHONE_PROFILE_READY, Guide.forProfile(c))
        assertEquals(Guide.HEADPHONE_PROFILE, Guide.forProfile(c.copy(measuredDb = DoubleArray(c.freqsHz.size) { 1.0 })))
        assertEquals(Guide.PROFILE, Guide.forProfile(c.copy(mode = MeasureMode.ROOM)))
        assertEquals(Guide.PROFILE, Guide.forProfile(null))
        assertFalse(ImportLogic.isProfileOnly(c.copy(measuredDb = DoubleArray(c.freqsHz.size) { 1.0 })))
        assertFalse(ImportLogic.isProfileOnly(c.copy(mode = MeasureMode.ROOM)))
    }

    @Test fun textDecoding() {
        assertEquals("a;b", decodeImportedText("\uFEFFa;b".toByteArray(Charsets.UTF_8)))
        assertEquals("é", decodeImportedText("é".toByteArray(Charsets.UTF_8)))
        val utf16 = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "20 -1".toByteArray(Charsets.UTF_16LE)
        assertEquals("20 -1", decodeImportedText(utf16))
    }
}
