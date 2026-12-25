// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.safety

import android.bluetooth.BluetoothClass
import android.media.AudioDeviceInfo
import io.github.mpastilles.justeson.devices.DeviceCategory
import io.github.mpastilles.justeson.safety.OutputGuard.Decision
import org.junit.Assert.assertEquals
import org.junit.Test

class OutputGuardTest {
    @Test fun `enceinte A2DP autorisee`() =
        assertEquals(Decision.ALLOWED, OutputGuard.decide(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER))

    @Test fun `casque A2DP refuse`() =
        assertEquals(Decision.BLOCKED_HEADPHONES, OutputGuard.decide(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES))

    @Test fun `oreillette A2DP refusee`() =
        assertEquals(Decision.BLOCKED_HEADPHONES, OutputGuard.decide(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET))

    @Test fun `filaire refuse`() {
        assertEquals(Decision.BLOCKED_HEADPHONES, OutputGuard.decide(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, null))
        assertEquals(Decision.BLOCKED_HEADPHONES, OutputGuard.decide(AudioDeviceInfo.TYPE_WIRED_HEADSET, null))
    }

    @Test fun `USB et BLE casques refuses`() {
        assertEquals(Decision.BLOCKED_HEADPHONES, OutputGuard.decide(AudioDeviceInfo.TYPE_USB_HEADSET, null))
        assertEquals(Decision.BLOCKED_HEADPHONES, OutputGuard.decide(AudioDeviceInfo.TYPE_BLE_HEADSET, null))
    }

    // D56 (expectation changed): the phone's own loudspeaker used to be allowed; its microphone, a few centimetres
    // away in the same body, cannot measure what reaches the ear, so no test sound is played on it any more.
    @Test fun `phone loudspeaker and earpiece refused`() {
        for (t in listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE))
            assertEquals(Decision.BLOCKED_PHONE_SPEAKER, OutputGuard.decide(t, null))
    }

    @Test fun `wired line out or USB speaker allowed`() {
        assertEquals(Decision.ALLOWED, OutputGuard.decide(AudioDeviceInfo.TYPE_LINE_ANALOG, null))
        assertEquals(Decision.ALLOWED, OutputGuard.decide(AudioDeviceInfo.TYPE_USB_DEVICE, null))
    }

    @Test fun `Bluetooth LE speaker allowed`() =
        assertEquals(Decision.ALLOWED, OutputGuard.decide(AudioDeviceInfo.TYPE_BLE_SPEAKER, null))

    @Test fun `permission manquante A2DP autorise avec avertissement`() =
        assertEquals(Decision.ALLOWED_UNVERIFIED, OutputGuard.decide(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, null))

    // D45: hands-free is often a car radio (MEDIA-NAV on the test phone): warning, not refusal.
    @Test fun `hands-free allowed with a warning`() =
        assertEquals(Decision.ALLOWED_HANDSFREE, OutputGuard.decide(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE))

    // D45: the type chosen by the user can forbid more.
    @Test fun `earbuds or headphones chosen by the user are refused`() {
        for (c in listOf(DeviceCategory.EARBUDS, DeviceCategory.HEADPHONES)) {
            assertEquals(Decision.BLOCKED_HEADPHONES, OutputGuard.decide(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE, c))
            assertEquals(Decision.BLOCKED_HEADPHONES, OutputGuard.decide(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, null, c))
            assertEquals(Decision.BLOCKED_HEADPHONES, OutputGuard.decide(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, null, c))
        }
    }

    // D73 (expectation changed, was "stays refused"): a Bluetooth receiver plugged into a speaker declares itself as
    // headphones; the type confirmed by the user now wins over the declared class.
    @Test fun `a declared headset set as a speaker or a car is allowed with a warning`() {
        for (cls in listOf(BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES, BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET))
            for (c in listOf(DeviceCategory.SPEAKER, DeviceCategory.CAR))
                assertEquals(Decision.ALLOWED_USER_CHOICE, OutputGuard.decide(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, cls, c))
    }

    @Test fun `a declared headset set as other stays refused`() =
        assertEquals(Decision.BLOCKED_HEADPHONES, OutputGuard.decide(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES, DeviceCategory.OTHER))

    @Test fun `a wired, USB or BLE headset stays refused even if set as a speaker`() {
        for (t in listOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_HEARING_AID))
            assertEquals(Decision.BLOCKED_HEADPHONES, OutputGuard.decide(t, null, DeviceCategory.SPEAKER))
    }

    @Test fun `confirmation asked only when a declared headset is set as a speaker or a car`() {
        val headset = BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES
        assertEquals(listOf(DeviceCategory.SPEAKER, DeviceCategory.CAR), DeviceCategory.values().filter { OutputGuard.overridesHeadsetClass(headset, it) })
        for (c in DeviceCategory.values()) {
            assertEquals(false, OutputGuard.overridesHeadsetClass(BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER, c))
            assertEquals(false, OutputGuard.overridesHeadsetClass(null, c))
        }
    }

    @Test fun `a hands-free set as a car is allowed with the warning`() =
        assertEquals(Decision.ALLOWED_HANDSFREE, OutputGuard.decide(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE, DeviceCategory.CAR))
}
