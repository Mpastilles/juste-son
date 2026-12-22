// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import android.content.Context
import android.util.Log
import io.github.mpastilles.justeson.AppError
import io.github.mpastilles.justeson.AtomicFiles
import io.github.mpastilles.justeson.R
import io.github.mpastilles.justeson.correction.FileCorrectionStore
import java.io.File

/**
 * Device registry in a private file (`devices.txt`, format: [DeviceCodec]).
 *
 * - A single instance per file in the app ([of]); all methods are synchronized, hence safe
 *   from the service and the interface at the same time. To chain read + write without interleaving:
 *   `synchronized(registry) { … }`.
 * - Atomic writing ([AtomicFiles.replace]). Tolerant reading ([DeviceCodec.decodeChecked]): what is not
 *   understood is skipped, an unreadable file gives an empty registry, without exception. In both cases the
 *   original file is first copied to `devices.txt.kept-<ms>`, so that the next save never destroys it; the
 *   [MAX_KEPT] most recent copies are kept. An empty file has nothing to copy: it is only reported.
 * - Sprint 3 migration: on first access, the old [legacyFile] (`correction.txt`) is read, stored in
 *   the registry (`legacy` field, see [RegistryData.legacy]) then deleted. It did not save the address of
 *   the measured device, only its name: [claimLegacy] attaches it on the first connection of a
 *   Bluetooth device with that name (called by the engine and by the interface before declaring a device new).
 */
class FileDeviceRegistry(
    private val file: File,
    private val legacyFile: File? = null,
    private val legacyProfileName: String = "Profil 1",
    private val clock: () -> Long = System::currentTimeMillis,
    /** Told about a file found empty or not fully readable (logged by the app, see [of]). */
    private val onIncident: (String) -> Unit = {},
) : DeviceRegistry {

    private var data: RegistryData? = null

    @Synchronized private fun state(): RegistryData {
        data?.let { return it }
        var d = try {
            if (file.isFile) {
                val r = DeviceCodec.decodeChecked(file.readText(Charsets.UTF_8))
                // Not everything understood (file from a newer version, damaged): the next save would
                // overwrite it, so the original is kept aside first, never deleted.
                if (r == null || !r.complete) keepOriginal()
                r?.data
            } else null
        } catch (e: Exception) {
            keepOriginal()
            null
        } ?: RegistryData()
        d = migrate(d)
        data = d
        return d
    }

    /** Copy of the file as it is, next to it (`devices.txt.kept-<ms>`); a failed copy is not fatal. */
    private fun keepOriginal() {
        try {
            if (!file.isFile) return
            if (file.length() == 0L) {
                onIncident("${file.name} is empty: devices and profiles lost, starting from an empty registry")
                return
            }
            onIncident("${file.name} not fully readable, keeping a copy of the original")
            val copies = keptCopies()
            // The same damaged file is read again at each start until the next save: one copy is enough.
            if (copies.firstOrNull()?.readBytes()?.contentEquals(file.readBytes()) == true) return
            file.copyTo(File(file.parentFile, keptPrefix + clock()), overwrite = false)
            // Purge among the older ones only, never the copy just made (even if the clock went back).
            copies.drop(MAX_KEPT - 1).forEach { it.delete() }
        } catch (e: Exception) {
            // nothing more can be done; the registry stays usable
        }
    }

    private val keptPrefix get() = file.name + ".kept-"

    /** Copies already kept aside, most recent first. */
    private fun keptCopies(): List<File> =
        file.parentFile?.listFiles().orEmpty()
            .filter { it.name.startsWith(keptPrefix) && it.name.removePrefix(keptPrefix).toLongOrNull() != null }
            .sortedByDescending { it.name.removePrefix(keptPrefix).toLong() }

    private fun migrate(d: RegistryData): RegistryData {
        val lf = legacyFile?.takeIf { it.isFile } ?: return d
        val c = FileCorrectionStore(lf).load()
        if (c == null || d.legacy != null) { lf.delete(); return d } // unreadable, or already migrated
        val n = d.copy(legacy = c)
        return try {
            write(n)
            lf.delete()
            n
        } catch (e: Exception) {
            d // will retry at the next start; the old file stays
        }
    }

    @Synchronized private fun write(d: RegistryData) {
        if (!AtomicFiles.replace(file, DeviceCodec.encode(d))) throw AppError(AppError.Reason.SAVE_FAILED)
    }

    @Synchronized private fun commit(n: RegistryData) {
        write(n)
        data = n
    }

    @Synchronized override fun all(): List<KnownDevice> = state().devices

    @Synchronized override fun get(key: DeviceKey): KnownDevice? = state().devices.firstOrNull { it.key == key }

    @Synchronized override fun save(device: KnownDevice) {
        val s = state()
        val i = s.devices.indexOfFirst { it.key == device.key }
        val list = if (i < 0) s.devices + device else s.devices.toMutableList().also { it[i] = device }
        commit(s.copy(devices = list))
    }

    @Synchronized override fun remove(key: DeviceKey) {
        val s = state()
        if (s.devices.any { it.key == key }) commit(s.copy(devices = s.devices.filter { it.key != key }))
    }

    /** Name of the device to which the sprint 3 correction is waiting to be attached, or null. */
    @Synchronized fun pendingLegacyName(): String? = state().legacy?.let { it.outputName ?: "" }

    /**
     * Attaches the sprint 3 correction to [key] if it is a Bluetooth device whose [name] is the measured
     * name and if it has no profile yet: creates the device if needed (Speaker category), with an active
     * "Profile 1". Returns the updated device, or null (nothing to attach).
     */
    @Synchronized fun claimLegacy(key: DeviceKey, name: String): KnownDevice? {
        val s = state()
        val legacy = s.legacy ?: return null
        if (key.kind != OutputKind.BLUETOOTH) return null
        val measured = legacy.outputName?.trim().orEmpty()
        if (measured.isEmpty() || measured != name.trim()) return null
        val existing = s.devices.firstOrNull { it.key == key }
        if (existing != null && existing.profiles.isNotEmpty()) return null
        val profile = DeviceProfile(DeviceLogic.newProfileId(), legacyProfileName, legacy.copy(active = true))
        val dev = (existing ?: KnownDevice(key, name, null, emptyList(), null, true, clock())).copy(
            category = existing?.category ?: DeviceCategory.SPEAKER,
            profiles = listOf(profile),
            activeProfileId = profile.id,
            enabled = legacy.active,
        )
        val list = if (existing == null) s.devices + dev else s.devices.map { if (it.key == key) dev else it }
        commit(RegistryData(list, legacy = null))
        return dev
    }

    companion object {
        /** Number of copies kept aside: enough for several distinct incidents, without growing forever. */
        const val MAX_KEPT = 5

        private const val TAG = "JusteSon/Devices"

        private var instance: FileDeviceRegistry? = null

        @Synchronized fun of(context: Context): FileDeviceRegistry {
            instance?.let { return it }
            val app = context.applicationContext
            return FileDeviceRegistry(
                File(app.filesDir, "devices.txt"), File(app.filesDir, "correction.txt"),
                app.getString(R.string.profile_default_name, 1),
                onIncident = { Log.w(TAG, it) },
            ).also { instance = it }
        }
    }
}
