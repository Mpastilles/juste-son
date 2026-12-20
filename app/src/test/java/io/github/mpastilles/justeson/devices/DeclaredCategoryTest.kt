// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import android.bluetooth.BluetoothClass.Device
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Device type proposed from the declared Bluetooth class (D45); classes read on the test phone. */
class DeclaredCategoryTest {
    @Test fun `speakers and hi-fi give speaker`() {
        assertEquals(DeviceCategory.SPEAKER, DeviceLogic.declaredCategory(Device.AUDIO_VIDEO_LOUDSPEAKER)) // Bose Micro SoundLink
        assertEquals(DeviceCategory.SPEAKER, DeviceLogic.declaredCategory(Device.AUDIO_VIDEO_HIFI_AUDIO)) // Bose Solo system
        assertEquals(DeviceCategory.SPEAKER, DeviceLogic.declaredCategory(Device.AUDIO_VIDEO_PORTABLE_AUDIO))
    }

    @Test fun `car audio gives car`() = assertEquals(DeviceCategory.CAR, DeviceLogic.declaredCategory(Device.AUDIO_VIDEO_CAR_AUDIO))

    @Test fun `headsets give headphones`() {
        assertEquals(DeviceCategory.HEADPHONES, DeviceLogic.declaredCategory(Device.AUDIO_VIDEO_WEARABLE_HEADSET)) // WF-1000XM5
        assertEquals(DeviceCategory.HEADPHONES, DeviceLogic.declaredCategory(Device.AUDIO_VIDEO_HEADPHONES)) // AfterShokz Air
    }

    @Test fun `hands-free and unknown propose nothing`() {
        assertNull(DeviceLogic.declaredCategory(Device.AUDIO_VIDEO_HANDSFREE)) // MEDIA-NAV car radio
        assertNull(DeviceLogic.declaredCategory(Device.AUDIO_VIDEO_UNCATEGORIZED))
        assertNull(DeviceLogic.declaredCategory(null))
    }
}
