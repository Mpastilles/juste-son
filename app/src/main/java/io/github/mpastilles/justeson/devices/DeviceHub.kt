// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import android.content.Context

/** Shared access point to the device registry (interface and engine). */
object DeviceHub {
    /** Registry saved in a private file. Implementation: interface (`FileDeviceRegistry`). */
    fun registry(context: Context): DeviceRegistry = FileDeviceRegistry.of(context.applicationContext)
}
