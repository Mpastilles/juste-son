// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import android.content.Context

/** Point d'accès partagé au registre des appareils (interface et moteur). */
object DeviceHub {
    /** Registre enregistré dans un fichier privé. Implémentation : interface (`FileDeviceRegistry`). */
    fun registry(context: Context): DeviceRegistry = FileDeviceRegistry.of(context.applicationContext)
}
