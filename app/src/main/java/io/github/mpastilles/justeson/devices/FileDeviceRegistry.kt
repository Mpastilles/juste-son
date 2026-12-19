// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import android.content.Context
import io.github.mpastilles.justeson.R
import io.github.mpastilles.justeson.correction.FileCorrectionStore
import java.io.File

/**
 * Registre des appareils dans un fichier privé (`devices.txt`, format : [DeviceCodec]).
 *
 * - Une seule instance par fichier dans l'app ([of]) ; toutes les méthodes sont synchronisées, donc sûres
 *   depuis le service et l'interface en même temps. Pour enchaîner lecture + écriture sans intercalation :
 *   `synchronized(registry) { … }`.
 * - Écriture atomique (fichier temporaire puis renommage). Fichier illisible → registre vide, sans exception.
 * - Migration du sprint 3 : au premier accès, l'ancien [legacyFile] (`correction.txt`) est lu, rangé dans
 *   le registre (champ `legacy`, voir [RegistryData.legacy]) puis supprimé. Il n'enregistrait pas l'adresse de
 *   l'appareil mesuré, seulement son nom : [claimLegacy] le rattache à la première connexion d'un appareil
 *   Bluetooth portant ce nom (appelée par le moteur et par l'interface avant de déclarer un appareil nouveau).
 */
class FileDeviceRegistry(
    private val file: File,
    private val legacyFile: File? = null,
    private val legacyProfileName: String = "Profil 1",
    private val clock: () -> Long = System::currentTimeMillis,
) : DeviceRegistry {

    private var data: RegistryData? = null

    @Synchronized private fun state(): RegistryData {
        data?.let { return it }
        var d = try {
            if (file.isFile) DeviceCodec.decode(file.readText(Charsets.UTF_8)) else null
        } catch (e: Exception) {
            null
        } ?: RegistryData()
        d = migrate(d)
        data = d
        return d
    }

    private fun migrate(d: RegistryData): RegistryData {
        val lf = legacyFile?.takeIf { it.isFile } ?: return d
        val c = FileCorrectionStore(lf).load()
        if (c == null || d.legacy != null) { lf.delete(); return d } // illisible, ou déjà migrée
        val n = d.copy(legacy = c)
        return try {
            write(n)
            lf.delete()
            n
        } catch (e: Exception) {
            d // on réessaiera au prochain démarrage ; l'ancien fichier reste
        }
    }

    @Synchronized private fun write(d: RegistryData) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(DeviceCodec.encode(d), Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.delete()
            check(tmp.renameTo(file)) { "enregistrement impossible" }
        }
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

    /** Nom de l'appareil auquel la correction du sprint 3 attend d'être rattachée, ou null. */
    @Synchronized fun pendingLegacyName(): String? = state().legacy?.let { it.outputName ?: "" }

    /**
     * Rattache la correction du sprint 3 à [key] si c'est un appareil Bluetooth dont [name] est le nom
     * mesuré et s'il n'a pas encore de profil : crée l'appareil si besoin (catégorie Enceinte), avec un
     * « Profil 1 » actif. Renvoie l'appareil mis à jour, ou null (rien à rattacher).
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
        private var instance: FileDeviceRegistry? = null

        @Synchronized fun of(context: Context): FileDeviceRegistry {
            instance?.let { return it }
            val app = context.applicationContext
            return FileDeviceRegistry(
                File(app.filesDir, "devices.txt"), File(app.filesDir, "correction.txt"),
                app.getString(R.string.profile_default_name, 1),
            ).also { instance = it }
        }
    }
}
