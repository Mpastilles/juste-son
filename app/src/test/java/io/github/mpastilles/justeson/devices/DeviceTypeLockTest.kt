// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import io.github.mpastilles.justeson.correction.Correction
import io.github.mpastilles.justeson.dsp.EqProfile
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.TargetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Device type fixed by the saving as soon as it has a profile (sprint 7, Mathias's request). */
class DeviceTypeLockTest {
    private fun corr(mode: MeasureMode, target: TargetKind) = Correction(
        profile = EqProfile(0.0, emptyList()), target = target, mode = mode,
        freqsHz = DoubleArray(0), measuredDb = DoubleArray(0), targetDb = DoubleArray(0),
        correctionLowHz = 40.0, correctionHighHz = 5_000.0, rmsErrorBeforeDb = 0.0, outputName = null, createdAtMs = 0,
    )
    private fun dev(cat: DeviceCategory?, vararg c: Correction) = KnownDevice(
        DeviceKey(OutputKind.BLUETOOTH, "AA"), "x", cat,
        c.mapIndexed { i, x -> DeviceProfile("p$i", "P$i", x) }, c.firstOrNull()?.let { "p0" }, true, 0,
    )

    @Test fun `sans profil le type reste libre`() = assertNull(DeviceLogic.lockedCategory(dev(DeviceCategory.EARBUDS)))

    @Test fun `mesure de piece donne une enceinte meme si on a choisi ecouteurs`() {
        assertEquals(DeviceCategory.SPEAKER, DeviceLogic.lockedCategory(dev(DeviceCategory.EARBUDS, corr(MeasureMode.ROOM, TargetKind.ROOM))))
        // A changed target sound (flat, car) does not change the type: the measurement is what counts.
        assertEquals(DeviceCategory.SPEAKER, DeviceLogic.lockedCategory(dev(null, corr(MeasureMode.ROOM, TargetKind.CAR))))
        assertEquals(DeviceCategory.OTHER, DeviceLogic.lockedCategory(dev(DeviceCategory.OTHER, corr(MeasureMode.ROOM, TargetKind.FLAT))))
    }

    @Test fun `mesure en voiture donne voiture`() =
        assertEquals(DeviceCategory.CAR, DeviceLogic.lockedCategory(dev(DeviceCategory.SPEAKER, corr(MeasureMode.CAR, TargetKind.CAR))))

    @Test fun `import de casque garde ecouteurs ou casque`() {
        assertEquals(DeviceCategory.EARBUDS, DeviceLogic.lockedCategory(dev(DeviceCategory.SPEAKER, corr(MeasureMode.IMPORT, TargetKind.HARMAN_IN_EAR_2019))))
        assertEquals(DeviceCategory.HEADPHONES, DeviceLogic.lockedCategory(dev(null, corr(MeasureMode.IMPORT, TargetKind.HARMAN_OVER_EAR_2018))))
        assertEquals(DeviceCategory.HEADPHONES, DeviceLogic.lockedCategory(dev(DeviceCategory.HEADPHONES, corr(MeasureMode.IMPORT, TargetKind.HARMAN_IN_EAR_2019_NO_BASS))))
    }
}
