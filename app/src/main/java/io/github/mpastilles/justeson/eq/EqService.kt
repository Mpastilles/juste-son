// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.eq

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.audiofx.AudioEffect
import android.os.Build
import android.os.IBinder
import android.util.Log
import io.github.mpastilles.justeson.CorrectionActivity
import io.github.mpastilles.justeson.EqTestActivity
import io.github.mpastilles.justeson.R
import io.github.mpastilles.justeson.correction.CorrectionHub

/**
 * Service au premier plan : garde l'EQ de test actif écran éteint et écoute les sessions audio
 * annoncées par les lecteurs. Le receiver est enregistré dynamiquement car ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION
 * est un broadcast implicite, non livré aux receivers déclarés dans le manifeste (Android 8+).
 */
class EqService : Service() {
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val session = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, AudioEffect.ERROR_BAD_VALUE)
            val pkg = intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME)
            Log.i(EqEngine.TAG, "broadcast ${intent.action} session=$session pkg=$pkg")
            when (intent.action) {
                AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> EqEngine.onSessionOpened(session, pkg)
                AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION -> EqEngine.onSessionClosed(session, pkg)
            }
        }
    }
    private var registered = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopEq()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_DISABLE_CORRECTION) {
            // Bouton « Désactiver » de la notification : la correction reste enregistrée, mais inactive.
            val store = CorrectionHub.store(this)
            store.load()?.let { store.save(it.copy(active = false)) }
            stopEq()
            return START_NOT_STICKY
        }
        val correctionMode = intent?.action == ACTION_CORRECTION
        startForegroundCompat(correctionMode)
        if (!registered) {
            val filter = IntentFilter().apply {
                addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
                addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
            }
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, RECEIVER_EXPORTED)
            else registerReceiver(receiver, filter)
            registered = true
            Log.i(EqEngine.TAG, "receiver de sessions enregistré")
        }
        // Sans action : écran de test du sprint 1 (EQ de test) ; avec ACTION_CORRECTION : correction enregistrée.
        if (correctionMode) EqEngine.enable() else EqEngine.enableTest()
        if (correctionMode) {
            // Relit la correction enregistrée : appliquée seulement si elle est active.
            val c = CorrectionHub.store(this).load()
            if (c == null || !c.active) {
                stopEq()
                return START_NOT_STICKY
            }
            CorrectionHub.applyNow(c)
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat(correctionMode: Boolean) {
        val nm = getSystemService(NotificationManager::class.java)
        val channel = if (correctionMode) CHANNEL_CORRECTION else CHANNEL
        val channelName = getString(if (correctionMode) R.string.corr_channel else R.string.eq_channel)
        nm.createNotificationChannel(NotificationChannel(channel, channelName, NotificationManager.IMPORTANCE_LOW))
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val target = if (correctionMode) CorrectionActivity::class.java else EqTestActivity::class.java
        val open = PendingIntent.getActivity(this, 0, Intent(this, target), flags)
        val stopAction = if (correctionMode) ACTION_DISABLE_CORRECTION else ACTION_STOP
        val stop = PendingIntent.getService(this, 1, Intent(this, EqService::class.java).setAction(stopAction), flags)
        val n = Notification.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_stat_eq)
            .setContentTitle(getString(if (correctionMode) R.string.corr_notif_title else R.string.eq_notif_title))
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.eq_notif_disable), stop).build())
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
    }

    private fun stopEq() {
        EqEngine.disable()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (registered) { runCatching { unregisterReceiver(receiver) }; registered = false }
        EqEngine.disable()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "io.github.mpastilles.justeson.EQ_STOP"
        /** Démarre le service pour appliquer la correction enregistrée (sans cette action : EQ de test du sprint 1). */
        const val ACTION_CORRECTION = "io.github.mpastilles.justeson.EQ_CORRECTION"
        /** Désactive la correction enregistrée (bouton de la notification) puis arrête le service. */
        const val ACTION_DISABLE_CORRECTION = "io.github.mpastilles.justeson.EQ_DISABLE_CORRECTION"
        private const val CHANNEL = "eq"
        private const val CHANNEL_CORRECTION = "correction"
    }
}
