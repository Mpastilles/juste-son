// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.mpastilles.justeson.eq.ConnectionLog
import io.github.mpastilles.justeson.eq.EqEngine
import io.github.mpastilles.justeson.eq.EqService

/**
 * Wakes the switching service when a Bluetooth device that concerns it connects (D74).
 *
 * Android delivers these Bluetooth broadcasts to receivers declared in the manifest (exemption from the implicit
 * broadcast restrictions), and allows a foreground start from the background on receiving a broadcast that requires
 * BLUETOOTH_CONNECT. Without this permission nothing is received, and the service does not sleep ([SleepPolicy]).
 */
class BluetoothWakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val link = when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> SleepPolicy.Link.RADIO
            ACTION_A2DP, ACTION_LE_AUDIO ->
                if (intent.getIntExtra(EXTRA_STATE, -1) == STATE_CONNECTED) SleepPolicy.Link.MUSIC else return
            else -> return
        }
        // Running: it sees the connection by itself (OutputWatcher).
        if (EqService.running || EqService.isPaused(context)) return
        @Suppress("DEPRECATION")
        val address = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)?.address
        val reg = FileDeviceRegistry.of(context)
        val wake = SleepPolicy.shouldWake(address, link, reg.all(), reg.pendingLegacyName() != null)
        val alias = ConnectionLog.shared.alias(address)
        Log.i(EqEngine.TAG, "connexion Bluetooth $alias ($link), service arrêté : ${if (wake) "réveil" else "rien à corriger"}")
        if (!wake) return
        ConnectionLog.shared.add("woken by $alias ($link)")
        EqService.start(context)
    }

    private companion object {
        const val ACTION_A2DP = "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED"
        const val ACTION_LE_AUDIO = "android.bluetooth.action.LE_AUDIO_CONNECTION_STATE_CHANGED"
        const val EXTRA_STATE = "android.bluetooth.profile.extra.STATE"
        const val STATE_CONNECTED = 2
    }
}
