// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.safety

import android.bluetooth.BluetoothClass
import android.media.AudioDeviceInfo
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

    @Test fun `haut-parleur autorise`() =
        assertEquals(Decision.ALLOWED, OutputGuard.decide(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, null))

    @Test fun `permission manquante A2DP autorise avec avertissement`() =
        assertEquals(Decision.ALLOWED_UNVERIFIED, OutputGuard.decide(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, null))
}
