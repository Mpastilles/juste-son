// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

/**
 * Sauvegarde des appareils et profils (sprint 7, demande de Mathias) : export du registre dans un fichier
 * choisi par l'utilisateur, import par fusion. Sans dépendance Android (testable sur JVM).
 *
 * Le fichier est exactement le format du registre ([DeviceCodec]) : une sauvegarde faite par câble
 * (fichier `devices.txt`) s'importe aussi.
 */
object ProfileBackup {
    /** Résultat d'une fusion : nouvel état et ce qui a été ajouté. */
    data class Merge(val devices: List<KnownDevice>, val addedDevices: Int, val addedProfiles: Int)

    fun export(devices: List<KnownDevice>): String = DeviceCodec.encode(RegistryData(devices = devices))

    /** Lit un fichier de sauvegarde ; null s'il est illisible ou ne contient aucun appareil. */
    fun read(text: String): List<KnownDevice>? = DeviceCodec.decode(text)?.devices?.takeIf { it.isNotEmpty() }

    /**
     * Fusion sans rien écraser : un appareil absent est ajouté tel quel ; pour un appareil déjà connu, seuls
     * les profils absents (même identifiant) sont ajoutés, et son profil actif est repris de la sauvegarde
     * s'il n'en avait pas. Nom, type et activation de l'appareil existant sont conservés.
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
