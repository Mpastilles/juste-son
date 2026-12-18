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
import io.github.mpastilles.justeson.EqTestActivity
import io.github.mpastilles.justeson.R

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
        startForegroundCompat()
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
        EqEngine.enable()
        return START_NOT_STICKY
    }

    private fun startForegroundCompat() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.eq_channel), NotificationManager.IMPORTANCE_LOW))
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this, 0, Intent(this, EqTestActivity::class.java), flags)
        val stop = PendingIntent.getService(this, 1, Intent(this, EqService::class.java).setAction(ACTION_STOP), flags)
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_eq)
            .setContentTitle(getString(R.string.eq_notif_title))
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
        private const val CHANNEL = "eq"
    }
}
