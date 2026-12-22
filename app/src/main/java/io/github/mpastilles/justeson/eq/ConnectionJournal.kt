// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.eq

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper

/**
 * Listens to the Bluetooth and audio events while the correction service runs and notes them in [ConnectionLog].
 * It only observes: the switching does not depend on it. The radio link (ACL) tells a real loss of connection
 * from a mere interruption of the music link (A2DP).
 */
class ConnectionJournal(context: Context) {
    private val ctx = context.applicationContext
    private val am = ctx.getSystemService(AudioManager::class.java)
    private val log = ConnectionLog.shared
    private var started = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val what = EVENTS[intent.action] ?: return
            @Suppress("DEPRECATION")
            val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
            val state = intent.getIntExtra(EXTRA_STATE, -1)
            log.add("$what ${log.alias(device?.address)}${if (state >= 0) " ${stateName(state)}" else ""}")
        }
    }

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = note("audio device added", added)
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = note("audio device removed", removed)
        private fun note(what: String, list: Array<out AudioDeviceInfo>) {
            val types = list.filter { it.isSink }.map { it.type }.distinct()
            if (types.isNotEmpty()) log.add("$what: type ${types.joinToString(",")}")
        }
    }

    // API 33+: RECEIVER_EXPORTED is given; the flag does not exist before (same case as EqService.registerSessions).
    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag")
    fun start() {
        if (started) return
        started = true
        log.add("service started")
        val filter = IntentFilter().apply { EVENTS.keys.forEach { addAction(it) } }
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        else ctx.registerReceiver(receiver, filter)
        am.registerAudioDeviceCallback(devices, Handler(Looper.getMainLooper()))
    }

    fun stop() {
        if (!started) return
        started = false
        runCatching { ctx.unregisterReceiver(receiver) }
        runCatching { am.unregisterAudioDeviceCallback(devices) }
        log.add("service stopped")
    }

    private companion object {
        const val EXTRA_STATE = "android.bluetooth.profile.extra.STATE"
        val EVENTS = mapOf(
            BluetoothDevice.ACTION_ACL_CONNECTED to "radio link up",
            BluetoothDevice.ACTION_ACL_DISCONNECTED to "radio link LOST",
            "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED" to "music link",
            "android.bluetooth.a2dp.profile.action.PLAYING_STATE_CHANGED" to "music stream",
            "android.bluetooth.a2dp.profile.action.ACTIVE_DEVICE_CHANGED" to "music output is",
            "android.bluetooth.a2dp.profile.action.CODEC_CONFIG_CHANGED" to "codec set",
            "android.bluetooth.headset.profile.action.CONNECTION_STATE_CHANGED" to "call link",
        )

        /** BluetoothProfile states, then BluetoothA2dp playing states. */
        fun stateName(s: Int) = when (s) {
            0 -> "disconnected"; 1 -> "connecting"; 2 -> "connected"; 3 -> "disconnecting"
            10 -> "playing"; 11 -> "not playing"
            else -> "state $s"
        }
    }
}
