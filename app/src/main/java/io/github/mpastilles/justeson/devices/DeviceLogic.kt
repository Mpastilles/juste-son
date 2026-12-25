// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import android.bluetooth.BluetoothClass
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.TargetKind
import java.util.UUID

/** Pure rules of the devices (identity, sorting, names, default target), testable on the JVM. */
object DeviceLogic {
    const val BUILTIN_ADDRESS = "builtin"
    const val WIRED_ADDRESS = "wired"

    /** Key as text "KIND|ADDRESS" (extra `device_key`): same format as the engine ([OutputWatcher.encodeKey]). */
    fun keyString(k: DeviceKey): String = OutputWatcher.encodeKey(k)

    fun parseKey(s: String?): DeviceKey? = OutputWatcher.decodeKey(s)

    /**
     * Identity of an output: that of the engine ([OutputWatcher.keyFor], so that the interface and the service
     * talk about the same keys), except that a Bluetooth device without a readable address gives null (never the name alone)
     * and so does the unknown type (−1).
     */
    fun keyOf(audioType: Int, address: String?): DeviceKey? {
        if (audioType == -1) return null
        val k = OutputWatcher.keyFor(audioType, address)
        return if (k.kind == OutputKind.BLUETOOTH && k.address.isEmpty()) null else k
    }

    /** Default target of a new measurement according to the category. */
    fun defaultTarget(category: DeviceCategory?): TargetKind = when (category) {
        DeviceCategory.CAR -> TargetKind.CAR
        DeviceCategory.EARBUDS, DeviceCategory.HEADPHONES -> TargetKind.FLAT
        DeviceCategory.SPEAKER, DeviceCategory.OTHER, null -> TargetKind.ROOM
    }

    /** Place of a measurement given by the device type (D77); null: the type says nothing, the person chooses. */
    fun measureMode(category: DeviceCategory?): MeasureMode? = when (category) {
        DeviceCategory.SPEAKER -> MeasureMode.ROOM
        DeviceCategory.CAR -> MeasureMode.CAR
        else -> null
    }

    /**
     * Device type proposed from the class a Bluetooth device declares ([BluetoothClass.Device], D45), to be
     * confirmed by the user. Bluetooth does not tell headphones from earbuds: "headphones" for both. Hands-free
     * (car radio or headset) and the other classes: null, nothing is proposed.
     */
    fun declaredCategory(btDeviceClass: Int?): DeviceCategory? = when (btDeviceClass) {
        BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER,
        BluetoothClass.Device.AUDIO_VIDEO_PORTABLE_AUDIO,
        BluetoothClass.Device.AUDIO_VIDEO_HIFI_AUDIO -> DeviceCategory.SPEAKER
        BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO -> DeviceCategory.CAR
        BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES,
        BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET -> DeviceCategory.HEADPHONES
        else -> null
    }

    /** Category offered for a device created by applying a measurement made with this target. */
    fun categoryForTarget(target: TargetKind): DeviceCategory = when (target) {
        TargetKind.ROOM -> DeviceCategory.SPEAKER
        TargetKind.CAR -> DeviceCategory.CAR
        TargetKind.FLAT -> DeviceCategory.OTHER
        TargetKind.HARMAN_IN_EAR_2019, TargetKind.HARMAN_IN_EAR_2019_NO_BASS -> DeviceCategory.EARBUDS
        TargetKind.HARMAN_OVER_EAR_2018, TargetKind.HARMAN_OVER_EAR_2018_NO_BASS, TargetKind.DIFFUSE_FIELD -> DeviceCategory.HEADPHONES
    }

    /**
     * Device type fixed by the recording (sprint 7, Mathias's request): as soon as a device has a
     * profile, its type follows from the way this profile was obtained (active profile, otherwise the first) and
     * is no longer editable. Null if the device has no profile (free type).
     *
     * A ready-made profile imported without a measurement (ParametricEQ, [ImportLogic.isProfileOnly]) says
     * nothing about the device (its FLAT target is a convention): it is skipped, so importing one on a speaker
     * no longer turns it into earbuds. Only such profiles: free type.
     */
    fun lockedCategory(d: KnownDevice): DeviceCategory? {
        fun informative(p: DeviceProfile) = !io.github.mpastilles.justeson.imports.ImportLogic.isProfileOnly(p.correction)
        val c = (d.activeProfile?.takeIf { informative(it) } ?: d.profiles.firstOrNull { informative(it) })?.correction ?: return null
        val cur = d.category
        return when (c.mode) {
            MeasureMode.CAR -> DeviceCategory.CAR
            MeasureMode.ROOM -> if (cur == DeviceCategory.SPEAKER || cur == DeviceCategory.OTHER) cur else DeviceCategory.SPEAKER
            MeasureMode.IMPORT -> if (cur == DeviceCategory.EARBUDS || cur == DeviceCategory.HEADPHONES) cur else when (categoryForTarget(c.target)) {
                DeviceCategory.HEADPHONES -> DeviceCategory.HEADPHONES
                else -> DeviceCategory.EARBUDS
            }
        }
    }

    /** New devices (without category) first, most recent first; then the others by name. */
    fun sortForList(devices: List<KnownDevice>): List<KnownDevice> =
        devices.filter { it.category == null }.sortedByDescending { it.firstSeenMs } +
            devices.filter { it.category != null }.sortedBy { it.name.lowercase() }

    /** "Profile N" with N = highest number already taken + 1. [prefix] = "Profil" (or "Profile"). */
    fun nextProfileName(existing: List<String>, prefix: String): String {
        val re = Regex("^" + Regex.escape(prefix) + " (\\d+)$")
        val max = existing.mapNotNull { re.find(it.trim())?.groupValues?.get(1)?.toIntOrNull() }.maxOrNull() ?: 0
        return "$prefix ${max + 1}"
    }

    fun newProfileId(): String = UUID.randomUUID().toString().substring(0, 8)

    /**
     * Name to give to the built-in speaker or the wired output when the app's language has changed: its
     * default name in the current language, if the saved name is a default name in one of the app's
     * languages ([defaults]). A name chosen by the user is kept (null).
     */
    fun relabelDefault(name: String, defaults: Collection<String>, localized: String): String? =
        if (name != localized && name in defaults) localized else null

    // --- Masked Bluetooth addresses ----------------------------------------------------------------
    //
    // Without the BLUETOOTH_CONNECT permission, Android 14+ masks the address ("XX:XX:XX:XX:52:06": only
    // the last two bytes remain). The app still saves the device under this address (degraded
    // mode: it is stable for a device). Once the permission is granted, Android keeps giving
    // the masked address to the app's process until the next reconnection: the real one is found
    // among the paired devices, then the masked entry is merged into the real device.

    const val ANONYMIZED_PREFIX = "XX:XX:XX:XX:"

    fun isAnonymized(k: DeviceKey): Boolean =
        k.kind == OutputKind.BLUETOOTH && k.address.startsWith(ANONYMIZED_PREFIX)

    /** Last two bytes of an address ("52:06"), in upper case. */
    private fun tail(address: String): String = address.trim().uppercase().takeLast(5)

    /**
     * Real address of a masked address, among the paired devices (address, name): the only one ending with
     * the same two bytes, or, if there are several, the only one that also has the same name. Otherwise null
     * (ambiguous or absent: the masked address is kept rather than risking another device's profile).
     */
    fun resolveAnonymized(address: String, name: String, bonded: List<Pair<String, String>>): String? {
        val a = address.trim().uppercase()
        if (!a.startsWith(ANONYMIZED_PREFIX)) return null
        val same = bonded.filter { (addr, _) -> addr.length == a.length && tail(addr) == tail(a) && !addr.uppercase().startsWith("XX") }
        val pick = same.singleOrNull() ?: same.filter { it.second == name }.singleOrNull() ?: return null
        return pick.first.trim().uppercase()
    }

    /** Merge to apply to the registry: device to save, masked entries to remove. */
    data class AnonymizedMerge(val save: KnownDevice, val remove: List<DeviceKey>)

    /**
     * Entries saved under a masked address that designate the device [realKey] (same last two
     * bytes and same name as [outputName] or as the real device), merged into the real device: its
     * profiles stay, those of the masked entries are added; if it does not exist yet, the first masked
     * entry takes the real address. null if there is nothing to merge.
     */
    fun mergeAnonymized(realKey: DeviceKey, outputName: String, devices: List<KnownDevice>): AnonymizedMerge? {
        if (realKey.kind != OutputKind.BLUETOOTH || isAnonymized(realKey) || realKey.address.length < 5) return null
        val real = devices.firstOrNull { it.key == realKey }
        val names = setOfNotNull(outputName, real?.name)
        val anon = devices.filter { isAnonymized(it.key) && tail(it.key.address) == tail(realKey.address) && it.name in names }
        if (anon.isEmpty()) return null
        var base = real ?: anon.first().copy(key = realKey)
        for (d in if (real == null) anon.drop(1) else anon) {
            val ids = base.profiles.map { it.id }.toSet()
            base = base.copy(
                profiles = base.profiles + d.profiles.filter { it.id !in ids },
                activeProfileId = base.activeProfileId ?: d.activeProfileId,
                category = base.category ?: d.category,
                firstSeenMs = minOf(base.firstSeenMs, d.firstSeenMs),
            )
        }
        return AnonymizedMerge(base, anon.map { it.key })
    }

    /** Result of [discover]: number of masked entries merged, and whether the device has just been saved. */
    data class Discovery(val merged: Int, val isNew: Boolean)

    /**
     * Discovery of the current output, shared by the engine and the "Refresh" button of the device list:
     * masked-address entries merged into the real device, pending sprint 3 correction attached, then an unknown
     * device saved as new (category to choose, enabled by default for Bluetooth only).
     */
    fun discover(output: CurrentOutput, reg: DeviceRegistry, nowMs: Long): Discovery = synchronized(reg) {
        val merge = mergeAnonymized(output.key, output.name, reg.all())
        merge?.let { m ->
            m.remove.forEach { reg.remove(it) }
            reg.save(m.save)
        }
        (reg as? FileDeviceRegistry)?.claimLegacy(output.key, output.name)
        val isNew = DefaultProfileSelector.find(output.key, reg) == null
        if (isNew) reg.save(DefaultProfileSelector.newDevice(output, nowMs))
        Discovery(merge?.remove?.size ?: 0, isNew)
    }
}
