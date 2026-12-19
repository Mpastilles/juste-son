// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.TargetKind
import java.util.UUID

/** Règles pures des appareils (identité, tri, noms, cible par défaut), testables sur JVM. */
object DeviceLogic {
    const val BUILTIN_ADDRESS = "builtin"
    const val WIRED_ADDRESS = "wired"

    /** Clé en texte « KIND|ADRESSE » (extra `device_key`) : même format que le moteur ([OutputWatcher.encodeKey]). */
    fun keyString(k: DeviceKey): String = OutputWatcher.encodeKey(k)

    fun parseKey(s: String?): DeviceKey? = OutputWatcher.decodeKey(s)

    /**
     * Identité d'une sortie : celle du moteur ([OutputWatcher.keyFor], pour que l'interface et le service
     * parlent des mêmes clés), sauf qu'un appareil Bluetooth sans adresse lisible donne null (jamais le nom seul)
     * et le type inconnu (−1) aussi.
     */
    fun keyOf(audioType: Int, address: String?): DeviceKey? {
        if (audioType == -1) return null
        val k = OutputWatcher.keyFor(audioType, address)
        return if (k.kind == OutputKind.BLUETOOTH && k.address.isEmpty()) null else k
    }

    /** Cible par défaut d'une nouvelle mesure selon la catégorie. */
    fun defaultTarget(category: DeviceCategory?): TargetKind = when (category) {
        DeviceCategory.CAR -> TargetKind.CAR
        DeviceCategory.EARBUDS, DeviceCategory.HEADPHONES -> TargetKind.FLAT
        DeviceCategory.SPEAKER, DeviceCategory.OTHER, null -> TargetKind.ROOM
    }

    /** Catégorie proposée pour un appareil créé en appliquant une mesure faite avec cette cible. */
    fun categoryForTarget(target: TargetKind): DeviceCategory = when (target) {
        TargetKind.ROOM -> DeviceCategory.SPEAKER
        TargetKind.CAR -> DeviceCategory.CAR
        TargetKind.FLAT -> DeviceCategory.OTHER
        TargetKind.HARMAN_IN_EAR_2019, TargetKind.HARMAN_IN_EAR_2019_NO_BASS -> DeviceCategory.EARBUDS
        TargetKind.HARMAN_OVER_EAR_2018, TargetKind.HARMAN_OVER_EAR_2018_NO_BASS, TargetKind.DIFFUSE_FIELD -> DeviceCategory.HEADPHONES
    }

    /**
     * Type d’appareil fixé par l’enregistrement (sprint 7, demande de Mathias) : dès qu’un appareil a un
     * profil, son type découle de la façon dont ce profil a été obtenu (profil actif, sinon le premier) et
     * n’est plus modifiable. Null si l’appareil n’a pas de profil (type libre).
     */
    fun lockedCategory(d: KnownDevice): DeviceCategory? {
        val c = (d.activeProfile ?: d.profiles.firstOrNull())?.correction ?: return null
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

    /** Appareils nouveaux (sans catégorie) en tête, les plus récents d'abord ; puis les autres par nom. */
    fun sortForList(devices: List<KnownDevice>): List<KnownDevice> =
        devices.filter { it.category == null }.sortedByDescending { it.firstSeenMs } +
            devices.filter { it.category != null }.sortedBy { it.name.lowercase() }

    /** « Profil N » avec N = plus grand numéro déjà pris + 1. [prefix] = « Profil » (ou « Profile »). */
    fun nextProfileName(existing: List<String>, prefix: String): String {
        val re = Regex("^" + Regex.escape(prefix) + " (\\d+)$")
        val max = existing.mapNotNull { re.find(it.trim())?.groupValues?.get(1)?.toIntOrNull() }.maxOrNull() ?: 0
        return "$prefix ${max + 1}"
    }

    fun newProfileId(): String = UUID.randomUUID().toString().substring(0, 8)
}
