// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.mpastilles.justeson.eq.EqEngine
import io.github.mpastilles.justeson.eq.EqService

/**
 * Restart of the switching service after a phone reboot (and after an app update).
 *
 * Restrictions on foreground starts from the background:
 * - Android 12+ forbids `startForegroundService` from the background, EXCEPT exemptions, including
 *   receiving BOOT_COMPLETED, LOCKED_BOOT_COMPLETED and MY_PACKAGE_REPLACED: that is what is used.
 * - Android 15 removes this exemption for some types (dataSync, camera, mediaPlayback,
 *   phoneCall, mediaProjection, microphone): specialUse is not one of them.
 * - BOOT_COMPLETED (and not LOCKED_BOOT_COMPLETED): the registry is in credential-encrypted
 *   storage, readable only after the first unlock; the broadcast arrives at that moment.
 * - No broadcast is received as long as the app has not been opened once after installation
 *   ("stopped state"), nor after a force stop.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val start = EqService.shouldStartAtBoot(context)
        Log.i(EqEngine.TAG, "démarrage ($action) : bascule ${if (start) "relancée" else "non demandée"}")
        if (!start) return
        try {
            context.startForegroundService(Intent(context, EqService::class.java).setAction(EqService.ACTION_BOOT))
        } catch (t: Throwable) {
            // ForegroundServiceStartNotAllowedException (Android 12+) if the exemption does not apply.
            Log.w(EqEngine.TAG, "démarrage : service refusé (${t.javaClass.simpleName}: ${t.message})")
        }
    }
}
