// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import io.github.mpastilles.justeson.correction.Correction
import io.github.mpastilles.justeson.dsp.DpEqSettings

/*
 * Contrat du sprint 4 (un profil par appareil, bascule automatique), partagé entre l'interface et
 * le moteur. Remplace la correction unique du sprint 3 (`CorrectionStore`), à migrer.
 */

/** Catégorie choisie par l'utilisateur ; elle fixe la cible par défaut et l'icône. */
/** STUDIO (V1.1) : appareil virtuel « Écoute studio » (paire d’enceintes jouée par un PC), voir [OutputKind.STUDIO]. */
enum class DeviceCategory { SPEAKER, CAR, EARBUDS, HEADPHONES, OTHER, STUDIO }

/** Nature de la sortie audio. */
/**
 * STUDIO (V1.1) : sortie VIRTUELLE d’une écoute studio, jamais produite par la lecture des sorties du téléphone
 * ([OutputWatcher]) : un appareil de ce type ne peut pas être sélectionné par la bascule automatique.
 */
enum class OutputKind { BLUETOOTH, BUILTIN_SPEAKER, WIRED, USB, OTHER, STUDIO }

/**
 * Identité d'une sortie : jamais le nom seul (deux enceintes du même modèle portent le même nom).
 * Bluetooth : adresse matérielle en majuscules. Haut-parleur interne : « builtin ». Filaire : « wired ».
 */
data class DeviceKey(val kind: OutputKind, val address: String)

/** Un profil d'un appareil (« Salon », « Chambre »…) : une correction complète. */
data class DeviceProfile(val id: String, val name: String, val correction: Correction)

/** Un appareil connu de l'app. */
data class KnownDevice(
    val key: DeviceKey,
    /** Nom affiché (nom Bluetooth par défaut, modifiable). */
    val name: String,
    /** null tant que l'utilisateur ne l'a pas choisie (appareil « nouveau »). */
    val category: DeviceCategory?,
    val profiles: List<DeviceProfile>,
    /** Profil appliqué à la connexion ; null = aucune correction (contournement). */
    val activeProfileId: String?,
    /** Correction de cet appareil activée. Haut-parleur interne et filaire : false par défaut. */
    val enabled: Boolean,
    val firstSeenMs: Long,
) {
    val activeProfile: DeviceProfile? get() = profiles.firstOrNull { it.id == activeProfileId }
}

/** Enregistrement des appareils et de leurs profils (fichier privé). */
interface DeviceRegistry {
    fun all(): List<KnownDevice>
    fun get(key: DeviceKey): KnownDevice?
    fun save(device: KnownDevice)
    fun remove(key: DeviceKey)
}

/** Sortie audio courante (celle de la musique). */
data class CurrentOutput(
    val key: DeviceKey,
    val name: String,
    /** Fréquence du mélangeur de cette sortie (44 100 en A2DP sur le téléphone de test). */
    val sampleRateHz: Int,
)

/**
 * Règle de bascule, pure et testable : quels réglages appliquer pour la sortie courante.
 * Appareil inconnu ou sans profil actif ou désactivé → null (aucune correction, jamais le
 * profil d'un autre appareil).
 */
interface ProfileSelector {
    fun select(output: CurrentOutput?, registry: DeviceRegistry): DeviceProfile?
}

/** Ajout au lecteur de correction (moteur) : passage d'un réglage à l'autre sans clic. */
interface CrossfadePlayer {
    /** Passe de la correction actuelle à [settings] (null = neutre) en [durationMs] environ. */
    fun crossfadeTo(settings: DpEqSettings?, durationMs: Int = 200)
}
