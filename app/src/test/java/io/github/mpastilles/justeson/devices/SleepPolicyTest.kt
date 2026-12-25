// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import io.github.mpastilles.justeson.correction.Correction
import io.github.mpastilles.justeson.devices.SleepPolicy.Link
import io.github.mpastilles.justeson.dsp.EqProfile
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.TargetKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** D74: the service only runs while it is useful. */
class SleepPolicyTest {
    private val correction = Correction(
        profile = EqProfile(-1.0, emptyList()), target = TargetKind.ROOM, mode = MeasureMode.ROOM,
        freqsHz = DoubleArray(0), measuredDb = DoubleArray(0), targetDb = DoubleArray(0),
        correctionLowHz = 40.0, correctionHighHz = 5_000.0, rmsErrorBeforeDb = 0.0, outputName = null, createdAtMs = 0,
    )
    private val phone = DeviceKey(OutputKind.BUILTIN_SPEAKER, "builtin")
    private val wired = DeviceKey(OutputKind.WIRED, "wired")
    private val a = "AA:BB:CC:DD:EE:01"
    private val b = "AA:BB:CC:DD:EE:02"
    private fun bt(address: String) = DeviceKey(OutputKind.BLUETOOTH, address)
    private fun device(key: DeviceKey, profile: Boolean = true, enabled: Boolean = true) = KnownDevice(
        key, "x", DeviceCategory.SPEAKER, if (profile) listOf(DeviceProfile("p", "P", correction)) else emptyList(),
        if (profile) "p" else null, enabled, 0,
    )

    @Test fun `sleeps when no corrected device is connected`() {
        assertTrue(SleepPolicy.canSleep(emptyList(), setOf(phone), true))
        assertTrue(SleepPolicy.canSleep(listOf(device(bt(a))), setOf(phone), true))
        assertTrue(SleepPolicy.canSleep(listOf(device(bt(a)), device(bt(b), profile = false)), setOf(phone, bt(b)), true))
        assertTrue(SleepPolicy.canSleep(listOf(device(bt(a), enabled = false)), setOf(phone, bt(a)), true))
    }

    @Test fun `stays while a corrected device is connected, whatever the case of its address`() {
        assertFalse(SleepPolicy.canSleep(listOf(device(bt(a))), setOf(phone, bt(a)), true))
        assertFalse(SleepPolicy.canSleep(listOf(device(bt(a.lowercase()))), setOf(phone, bt(a)), true))
    }

    @Test fun `stays if a corrected output cannot wake the app`() {
        assertFalse(SleepPolicy.canSleep(listOf(device(wired)), setOf(phone), true))
        assertFalse(SleepPolicy.canSleep(listOf(device(phone)), setOf(phone), true))
        assertFalse(SleepPolicy.canSleep(listOf(device(bt("XX:XX:XX:XX:EE:01"))), setOf(phone), true))
        assertFalse(SleepPolicy.canSleep(listOf(device(bt(a))), setOf(phone), false))
    }

    @Test fun `a corrected device wakes from its radio link on`() {
        for (l in Link.values()) assertTrue(SleepPolicy.shouldWake(a.lowercase(), l, listOf(device(bt(a))), false))
    }

    @Test fun `an unknown device wakes only when it plays sound`() {
        assertFalse(SleepPolicy.shouldWake(b, Link.RADIO, listOf(device(bt(a))), false))
        assertTrue(SleepPolicy.shouldWake(b, Link.MUSIC, listOf(device(bt(a))), false))
        assertFalse(SleepPolicy.shouldWake(null, Link.RADIO, emptyList(), false))
        assertTrue(SleepPolicy.shouldWake(null, Link.MUSIC, emptyList(), false))
    }

    @Test fun `a known device without an active correction does not wake`() {
        for (d in listOf(device(bt(a), profile = false), device(bt(a), enabled = false)))
            for (l in Link.values()) assertFalse(SleepPolicy.shouldWake(a, l, listOf(d), false))
        assertTrue(SleepPolicy.shouldWake(a, Link.MUSIC, listOf(device(bt(a), profile = false)), legacyPending = true))
    }
}
