// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import io.github.mpastilles.justeson.correction.Correction
import io.github.mpastilles.justeson.dsp.EqProfile
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.TargetKind
import org.junit.Assert.assertEquals
import org.junit.Test

/** Step offered by the home screen for the connected device (D76). */
class HomeStepTest {
    private fun profile(mode: MeasureMode = MeasureMode.ROOM, target: TargetKind = TargetKind.ROOM, measured: Boolean = true) = DeviceProfile(
        "p0", "P0", Correction(
            profile = EqProfile(0.0, emptyList()), target = target, mode = mode,
            freqsHz = doubleArrayOf(1_000.0), measuredDb = doubleArrayOf(if (measured) 1.0 else 0.0), targetDb = doubleArrayOf(0.0),
            correctionLowHz = 40.0, correctionHighHz = 5_000.0, rmsErrorBeforeDb = 0.0, outputName = null, createdAtMs = 0,
        ),
    )
    private fun dev(cat: DeviceCategory?, p: DeviceProfile? = null, chosen: Boolean = true, enabled: Boolean = true, kind: OutputKind = OutputKind.BLUETOOTH) =
        KnownDevice(DeviceKey(kind, "AA"), "x", cat, listOfNotNull(p), p?.id.takeIf { chosen }, enabled, 0)

    private fun step(d: KnownDevice?, onPhone: Boolean = false, canMeasure: Boolean = true, paused: Boolean = false) =
        HomeStep.of(d, onPhone, canMeasure, paused)

    @Test fun `phone speaker without a correction asks to connect`() {
        val phone = dev(DeviceCategory.OTHER, enabled = false, kind = OutputKind.BUILTIN_SPEAKER)
        assertEquals(HomeStep.CONNECT, step(phone, onPhone = true, canMeasure = false))
        assertEquals(HomeStep.CONNECT, step(null, onPhone = true, canMeasure = false))
        // A profile switched off on the phone does not hide the way to connect the device to correct.
        assertEquals(HomeStep.CONNECT, step(phone.copy(profiles = listOf(profile()), activeProfileId = "p0"), onPhone = true, canMeasure = false))
    }

    @Test fun `phone speaker with an active correction can be adjusted`() =
        assertEquals(HomeStep.LISTEN, step(dev(DeviceCategory.OTHER, profile(MeasureMode.IMPORT, TargetKind.FLAT, false)), onPhone = true, canMeasure = false))

    @Test fun `unknown type is asked first, even when paused or with a ready-made profile`() {
        assertEquals(HomeStep.CHOOSE_TYPE, step(dev(null)))
        assertEquals(HomeStep.CHOOSE_TYPE, step(dev(null), paused = true, canMeasure = false))
        assertEquals(HomeStep.CHOOSE_TYPE, step(dev(null, profile(MeasureMode.IMPORT, TargetKind.FLAT, false))))
    }

    @Test fun `type fixed by a measured profile is not asked`() = assertEquals(HomeStep.LISTEN, step(dev(null, profile())))

    @Test fun `without a profile the type decides`() {
        assertEquals(HomeStep.MEASURE, step(dev(DeviceCategory.SPEAKER)))
        assertEquals(HomeStep.MEASURE, step(dev(DeviceCategory.CAR)))
        assertEquals(HomeStep.IMPORT, step(dev(DeviceCategory.HEADPHONES), canMeasure = false))
        assertEquals(HomeStep.IMPORT, step(dev(DeviceCategory.EARBUDS), canMeasure = false))
        assertEquals(HomeStep.MEASURE_OR_IMPORT, step(dev(DeviceCategory.OTHER)))
    }

    @Test fun `a measurement is never offered where test sounds are blocked`() {
        for (cat in DeviceCategory.values()) assertEquals(HomeStep.IMPORT, step(dev(cat), canMeasure = false))
        assertEquals(HomeStep.IMPORT, step(null, canMeasure = false))
    }

    @Test fun `unidentified output keeps both ways open`() = assertEquals(HomeStep.MEASURE_OR_IMPORT, step(null))

    @Test fun `with profiles`() {
        val s = DeviceCategory.SPEAKER
        assertEquals(HomeStep.LISTEN, step(dev(s, profile())))
        assertEquals(HomeStep.RESUME, step(dev(s, profile()), paused = true))
        assertEquals(HomeStep.TURN_ON, step(dev(s, profile(), enabled = false)))
        assertEquals(HomeStep.CHOOSE_PROFILE, step(dev(s, profile(), chosen = false)))
    }

    @Test fun `the type gives the place of the measurement, otherwise it is asked`() {
        assertEquals(MeasureMode.ROOM, DeviceLogic.measureMode(DeviceCategory.SPEAKER))
        assertEquals(MeasureMode.CAR, DeviceLogic.measureMode(DeviceCategory.CAR))
        for (c in listOf(DeviceCategory.OTHER, DeviceCategory.EARBUDS, DeviceCategory.HEADPHONES, null)) assertEquals(null, DeviceLogic.measureMode(c))
    }
}
