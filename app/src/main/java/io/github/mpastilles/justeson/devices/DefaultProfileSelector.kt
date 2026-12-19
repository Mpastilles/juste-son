// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

/**
 * Règle de bascule (pure, sans Android) : le profil actif de l'appareil de sortie, s'il est connu,
 * activé et qu'il a un profil actif existant. Sinon null (aucune correction) : jamais le profil
 * d'un autre appareil, même de même nom.
 *
 * `Correction.active` (héritage du sprint 3) est ignoré : seul [KnownDevice.enabled] décide.
 */
object DefaultProfileSelector : ProfileSelector {

    override fun select(output: CurrentOutput?, registry: DeviceRegistry): DeviceProfile? {
        val device = find(output?.key ?: return null, registry) ?: return null
        if (!device.enabled) return null
        return device.activeProfile
    }

    /**
     * Appareil enregistré pour [key]. Bluetooth : adresse comparée sans tenir compte de la casse
     * (le contrat impose les majuscules, mais un fichier ancien ou une saisie peut différer).
     */
    fun find(key: DeviceKey, registry: DeviceRegistry): KnownDevice? {
        runCatching { registry.get(key) }.getOrNull()?.let { return it }
        return runCatching { registry.all() }.getOrDefault(emptyList())
            .firstOrNull { it.key.kind == key.kind && it.key.address.equals(key.address, ignoreCase = true) }
    }

    /** Correction activée par défaut à la découverte : Bluetooth oui, haut-parleur interne et filaire non. */
    fun enabledByDefault(kind: OutputKind): Boolean = when (kind) {
        OutputKind.BLUETOOTH -> true
        OutputKind.BUILTIN_SPEAKER, OutputKind.WIRED -> false
        OutputKind.USB, OutputKind.OTHER -> false
    }

    /** Fiche d'un appareil vu pour la première fois : catégorie à choisir, aucun profil. */
    fun newDevice(output: CurrentOutput, nowMs: Long): KnownDevice = KnownDevice(
        key = output.key,
        name = output.name,
        category = null,
        profiles = emptyList(),
        activeProfileId = null,
        enabled = enabledByDefault(output.key.kind),
        firstSeenMs = nowMs,
    )
}
