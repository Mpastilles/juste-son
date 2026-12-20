// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

/**
 * Backup of devices and profiles (sprint 7, Mathias's request): export of the registry to a file
 * chosen by the user, import by merging. Without Android dependency (testable on the JVM).
 *
 * The file is exactly the registry format ([DeviceCodec]): a backup made by cable
 * (`devices.txt` file) can be imported too.
 */
object ProfileBackup {
    /** Result of a merge: new state and what was added. */
    data class Merge(val devices: List<KnownDevice>, val addedDevices: Int, val addedProfiles: Int)

    fun export(devices: List<KnownDevice>): String = DeviceCodec.encode(RegistryData(devices = devices))

    /** Reads a backup file; null if it is unreadable or contains no device. */
    fun read(text: String): List<KnownDevice>? = DeviceCodec.decode(text)?.devices?.takeIf { it.isNotEmpty() }

    /**
     * Merge without overwriting anything: a missing device is added as is; for an already known device, only
     * the missing profiles (same identifier) are added, and its active profile is taken from the backup
     * if it had none. Name, type and enabling of the existing device are kept.
     */
    fun merge(current: List<KnownDevice>, backup: List<KnownDevice>): Merge {
        val out = current.toMutableList()
        var addedDevices = 0
        var addedProfiles = 0
        for (b in backup) {
            val i = out.indexOfFirst { it.key == b.key }
            if (i < 0) {
                out += b
                addedDevices++
                addedProfiles += b.profiles.size
                continue
            }
            val cur = out[i]
            val known = cur.profiles.map { it.id }.toSet()
            val extra = b.profiles.filter { it.id !in known }
            if (extra.isEmpty()) continue
            addedProfiles += extra.size
            val active = cur.activeProfileId ?: b.activeProfileId?.takeIf { id -> extra.any { it.id == id } }
            out[i] = cur.copy(profiles = cur.profiles + extra, activeProfileId = active)
        }
        return Merge(out, addedDevices, addedProfiles)
    }
}
