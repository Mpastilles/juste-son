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
import io.github.mpastilles.justeson.devices.DefaultProfileSelector
import io.github.mpastilles.justeson.devices.DeviceCategory
import io.github.mpastilles.justeson.devices.DeviceLogic
import io.github.mpastilles.justeson.devices.FileDeviceRegistry

/** Refusal to play a test sound on headphones or earbuds (US-03), or on the phone's own loudspeaker (D56). */
object OutputGuard {
    enum class Decision {
        /** Compatible output (speaker, loudspeaker…). */
        ALLOWED,
        /**
         * The phone's own loudspeaker (D56): its microphone, a few centimetres away in the same body, cannot measure
         * what reaches the ear, and moving the phone moves both. Nothing is played.
         */
        BLOCKED_PHONE_SPEAKER,
        /** Headphones / earbuds: nothing is played. */
        BLOCKED_HEADPHONES,
        /** Bluetooth A2DP whose class cannot be checked (permission refused, unknown device): allowed with a warning. */
        ALLOWED_UNVERIFIED,
        /**
         * Bluetooth device declared "hands-free": many car radios declare it, some headsets too (D45).
         * Allowed with a warning, unless the user has set it as earbuds or headphones.
         */
        ALLOWED_HANDSFREE,
        /**
         * Bluetooth device declared as headphones, but set by the user as a speaker or a car (D73): a Bluetooth receiver
         * plugged into a speaker may declare itself so. Allowed with a warning.
         */
        ALLOWED_USER_CHOICE,
    }

    private val HEADSET_TYPES = setOf(
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_HEARING_AID,
    )

    // Hands-free is no longer here (D45): a car radio (MEDIA-NAV on the test phone) declares it.
    private val HEADSET_CLASSES = setOf(
        BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES,
        BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET,
    )

    fun isHeadsetType(type: Int): Boolean = type in HEADSET_TYPES

    /** Loudspeaker or earpiece of the phone itself (D56). */
    fun isPhoneSpeakerType(type: Int): Boolean = type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER ||
        type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE || type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE

    fun isHeadsetClass(deviceClass: Int): Boolean = deviceClass in HEADSET_CLASSES

    /** Device type chosen by the user that forbids any test sound. */
    fun isHeadsetCategory(category: DeviceCategory?): Boolean =
        category == DeviceCategory.EARBUDS || category == DeviceCategory.HEADPHONES

    /** Declared as headphones, but the user says it is a speaker or a car (D73): the user is right, after a confirmation. */
    fun overridesHeadsetClass(btDeviceClass: Int?, category: DeviceCategory?): Boolean =
        btDeviceClass != null && isHeadsetClass(btDeviceClass) &&
            (category == DeviceCategory.SPEAKER || category == DeviceCategory.CAR)

    /**
     * Pure function. [type] = AudioDeviceInfo.TYPE_*, [btDeviceClass] = BluetoothClass.Device.* or null if unknown,
     * [category] = device type chosen by the user (null if not chosen). For a Bluetooth A2DP device the chosen type
     * wins over the declared class (D73); "other" or no choice leaves declared headphones blocked. The output types
     * that Android itself reports as headsets (wired, USB, BLE, hearing aid) always stay blocked.
     */
    fun decide(type: Int, btDeviceClass: Int?, category: DeviceCategory? = null): Decision = when {
        isHeadsetType(type) -> Decision.BLOCKED_HEADPHONES
        isHeadsetCategory(category) -> Decision.BLOCKED_HEADPHONES
        isPhoneSpeakerType(type) -> Decision.BLOCKED_PHONE_SPEAKER
        type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ->
            when {
                btDeviceClass == null -> Decision.ALLOWED_UNVERIFIED
                overridesHeadsetClass(btDeviceClass, category) -> Decision.ALLOWED_USER_CHOICE
                isHeadsetClass(btDeviceClass) -> Decision.BLOCKED_HEADPHONES
                btDeviceClass == BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE -> Decision.ALLOWED_HANDSFREE
                else -> Decision.ALLOWED
            }
        else -> Decision.ALLOWED
    }

    /** Current media output, described for the interface. */
    data class OutputInfo(
        val name: String,
        val type: Int,
        val typeLabelRes: Int,
        val decision: Decision,
        val btPermissionMissing: Boolean,
        /** Address of the output (Bluetooth: hardware address; otherwise empty or system-specific). */
        val address: String = "",
    ) {
        val label: String get() = name

        /** No test sound may be played on this output (headphones, or the phone's own loudspeaker). */
        val blocked: Boolean get() = decision == Decision.BLOCKED_HEADPHONES || decision == Decision.BLOCKED_PHONE_SPEAKER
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

    /** Class declared by the Bluetooth device ([BluetoothClass.Device]), null if unreadable (permission, masked address…). */
    // The permission is checked on the first line (hasBluetoothPermission), which lint cannot follow;
    // a SecurityException is caught anyway.
    @android.annotation.SuppressLint("MissingPermission")
    fun bluetoothClass(context: Context, address: String): Int? {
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
        // Masked Bluetooth address (« XX:… », just after the permission is granted): resolved as the engine does,
        // otherwise neither the declared class nor the type chosen by the user would be found.
        val key = DeviceLogic.keyOf(raw.type, raw.address)?.let {
            runCatching { io.github.mpastilles.justeson.devices.OutputWatcher.resolveAnonymized(context, it, raw.name) }.getOrDefault(it)
        }
        val address = key?.address ?: raw.address
        val btClass = if (raw.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) bluetoothClass(context, address) else null
        // Type chosen by the user for this device (D45): earbuds or headphones forbid the test sound.
        val category = key?.let { k ->
            runCatching { DefaultProfileSelector.find(k, FileDeviceRegistry.of(context))?.category }.getOrNull()
        }
        val decision = decide(raw.type, btClass, category)
        val permMissing = raw.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP && !hasBluetoothPermission(context)
        val name = raw.name.ifBlank { context.getString(labelRes(raw.type)) }
        return OutputInfo(name, raw.type, labelRes(raw.type), decision, permMissing, address)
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
