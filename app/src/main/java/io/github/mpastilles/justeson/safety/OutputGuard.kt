// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.safety

import android.Manifest
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import io.github.mpastilles.justeson.R

/** Refus de jouer un son de test sur un casque ou des écouteurs (US-03). */
object OutputGuard {
    enum class Decision {
        /** Sortie compatible (haut-parleur, enceinte…). */
        ALLOWED,
        /** Casque / écouteurs : on ne joue pas. */
        BLOCKED_HEADPHONES,
        /** Bluetooth A2DP dont on ne peut pas vérifier la classe (permission refusée, appareil inconnu) : on laisse passer avec un avertissement. */
        ALLOWED_UNVERIFIED,
    }

    private val HEADSET_TYPES = setOf(
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_HEARING_AID,
    )

    private val HEADSET_CLASSES = setOf(
        BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES,
        BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET,
        BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE,
    )

    fun isHeadsetType(type: Int): Boolean = type in HEADSET_TYPES

    fun isHeadsetClass(deviceClass: Int): Boolean = deviceClass in HEADSET_CLASSES

    /**
     * Fonction pure. [type] = AudioDeviceInfo.TYPE_*, [btDeviceClass] = BluetoothClass.Device.* ou null si inconnue.
     */
    fun decide(type: Int, btDeviceClass: Int?): Decision = when {
        isHeadsetType(type) -> Decision.BLOCKED_HEADPHONES
        type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ->
            when {
                btDeviceClass == null -> Decision.ALLOWED_UNVERIFIED
                isHeadsetClass(btDeviceClass) -> Decision.BLOCKED_HEADPHONES
                else -> Decision.ALLOWED
            }
        else -> Decision.ALLOWED
    }

    /** Sortie média courante, décrite pour l'interface. */
    data class OutputInfo(
        val name: String,
        val type: Int,
        val typeLabelRes: Int,
        val decision: Decision,
        val btPermissionMissing: Boolean,
        /** Adresse de la sortie (Bluetooth : adresse matérielle ; sinon vide ou propre au système). */
        val address: String = "",
    ) {
        val label: String get() = name
    }

    private class Raw(val type: Int, val address: String, val name: String)

    private val PRIORITY = listOf(
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER,
        AudioDeviceInfo.TYPE_BLE_BROADCAST, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_ACCESSORY, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_HEARING_AID, AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_LINE_ANALOG,
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
    )

    private fun currentRaw(am: AudioManager): Raw? {
        if (Build.VERSION.SDK_INT >= 33) {
            val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
            val d = am.getAudioDevicesForAttributes(attrs).firstOrNull()
            if (d != null) {
                val n = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type == d.type && it.address == d.address }
                return Raw(d.type, d.address, n?.productName?.toString() ?: "")
            }
        }
        val devices = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        for (t in PRIORITY) {
            val d = devices.firstOrNull { it.type == t } ?: continue
            return Raw(d.type, d.address, d.productName?.toString() ?: "")
        }
        val d = devices.firstOrNull() ?: return null
        return Raw(d.type, d.address, d.productName?.toString() ?: "")
    }

    fun hasBluetoothPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < 31 ||
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun bluetoothClass(context: Context, address: String): Int? {
        if (!hasBluetoothPermission(context) || address.isEmpty()) return null
        return try {
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return null
            adapter.getRemoteDevice(address).bluetoothClass?.deviceClass
        } catch (_: Exception) {
            null
        }
    }

    fun current(context: Context): OutputInfo {
        val am = context.getSystemService(AudioManager::class.java)
        val raw = am?.let { currentRaw(it) }
            ?: return OutputInfo("?", -1, R.string.out_type_unknown, Decision.ALLOWED, false)
        val btClass = if (raw.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) bluetoothClass(context, raw.address) else null
        val decision = decide(raw.type, btClass)
        val permMissing = raw.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP && !hasBluetoothPermission(context)
        val name = raw.name.ifBlank { context.getString(labelRes(raw.type)) }
        return OutputInfo(name, raw.type, labelRes(raw.type), decision, permMissing, raw.address)
    }

    private fun labelRes(type: Int): Int = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> R.string.out_type_speaker
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> R.string.out_type_bluetooth
        AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_BLE_BROADCAST -> R.string.out_type_ble
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> R.string.out_type_wired
        AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY -> R.string.out_type_usb
        else -> R.string.out_type_other
    }
}
