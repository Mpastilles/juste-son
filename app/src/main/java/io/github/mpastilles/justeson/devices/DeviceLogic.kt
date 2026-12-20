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

    /**
     * Nom à donner au haut-parleur interne ou à la sortie filaire quand la langue de l'app a changé : son
     * nom par défaut dans la langue actuelle, si le nom enregistré est un nom par défaut d'une des langues de
     * l'app ([defaults]). Un nom choisi par l'utilisateur est gardé (null).
     */
    fun relabelDefault(name: String, defaults: Collection<String>, localized: String): String? =
        if (name != localized && name in defaults) localized else null

    // --- Adresses Bluetooth masquées -------------------------------------------------------------
    //
    // Sans l'autorisation BLUETOOTH_CONNECT, Android 14+ masque l'adresse (« XX:XX:XX:XX:52:06 » : seuls
    // les deux derniers octets restent). L'app enregistre quand même l'appareil sous cette adresse (mode
    // dégradé : elle est stable pour un appareil). Une fois l'autorisation accordée, Android continue de
    // donner l'adresse masquée au processus de l'app jusqu'à la prochaine reconnexion : on retrouve la vraie
    // parmi les appareils appairés, puis on fusionne l'entrée masquée dans l'appareil réel.

    const val ANONYMIZED_PREFIX = "XX:XX:XX:XX:"

    fun isAnonymized(k: DeviceKey): Boolean =
        k.kind == OutputKind.BLUETOOTH && k.address.startsWith(ANONYMIZED_PREFIX)

    /** Deux derniers octets d'une adresse (« 52:06 »), en majuscules. */
    private fun tail(address: String): String = address.trim().uppercase().takeLast(5)

    /**
     * Vraie adresse d'une adresse masquée, parmi les appareils appairés (adresse, nom) : le seul qui finit par
     * les mêmes deux octets, ou, s'il y en a plusieurs, le seul qui porte aussi le même nom. Sinon null
     * (ambigu ou absent : on garde l'adresse masquée plutôt que de risquer le profil d'un autre appareil).
     */
    fun resolveAnonymized(address: String, name: String, bonded: List<Pair<String, String>>): String? {
        val a = address.trim().uppercase()
        if (!a.startsWith(ANONYMIZED_PREFIX)) return null
        val same = bonded.filter { (addr, _) -> addr.length == a.length && tail(addr) == tail(a) && !addr.uppercase().startsWith("XX") }
        val pick = same.singleOrNull() ?: same.filter { it.second == name }.singleOrNull() ?: return null
        return pick.first.trim().uppercase()
    }

    /** Fusion à appliquer au registre : appareil à enregistrer, entrées masquées à retirer. */
    data class AnonymizedMerge(val save: KnownDevice, val remove: List<DeviceKey>)

    /**
     * Entrées enregistrées sous une adresse masquée qui désignent l'appareil [realKey] (mêmes deux derniers
     * octets et même nom que [outputName] ou que l'appareil réel), fusionnées dans l'appareil réel : ses
     * profils restent, ceux des entrées masquées s'y ajoutent ; s'il n'existe pas encore, la première entrée
     * masquée prend la vraie adresse. null si rien à fusionner.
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
}
