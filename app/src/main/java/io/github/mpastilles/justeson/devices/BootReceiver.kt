// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.mpastilles.justeson.eq.EqEngine
import io.github.mpastilles.justeson.eq.EqService

/**
 * Relance du service de bascule après un redémarrage du téléphone (et après une mise à jour de l'app).
 *
 * Restrictions de démarrage au premier plan depuis l'arrière-plan :
 * - Android 12+ interdit `startForegroundService` depuis l'arrière-plan, SAUF exemptions, dont la
 *   réception de BOOT_COMPLETED, LOCKED_BOOT_COMPLETED et MY_PACKAGE_REPLACED : c'est ce qu'on utilise.
 * - Android 15 retire cette exemption pour certains types (dataSync, camera, mediaPlayback,
 *   phoneCall, mediaProjection, microphone) : specialUse n'en fait pas partie.
 * - BOOT_COMPLETED (et non LOCKED_BOOT_COMPLETED) : le registre est dans le stockage chiffré par
 *   l'identifiant, lisible seulement après le premier déverrouillage ; la diffusion arrive à ce moment.
 * - Aucune diffusion n'est reçue tant que l'app n'a pas été ouverte une fois après l'installation
 *   (« stopped state »), ni après un arrêt forcé.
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
            // ForegroundServiceStartNotAllowedException (Android 12+) si l'exemption ne s'applique pas.
            Log.w(EqEngine.TAG, "démarrage : service refusé (${t.javaClass.simpleName}: ${t.message})")
        }
    }
}
