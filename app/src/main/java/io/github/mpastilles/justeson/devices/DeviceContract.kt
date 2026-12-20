// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import io.github.mpastilles.justeson.correction.Correction
import io.github.mpastilles.justeson.dsp.DpEqSettings

/*
 * Sprint 4 contract (one profile per device, automatic switching), shared between the interface and
 * the engine. Replaces the single correction of sprint 3 (`CorrectionStore`), to be migrated.
 */

/** Category chosen by the user; it sets the default target and the icon. */
enum class DeviceCategory { SPEAKER, CAR, EARBUDS, HEADPHONES, OTHER }

/** Nature of the audio output. */
enum class OutputKind { BLUETOOTH, BUILTIN_SPEAKER, WIRED, USB, OTHER }

/**
 * Identity of an output: never the name alone (two speakers of the same model have the same name).
 * Bluetooth: hardware address in upper case. Built-in speaker: "builtin". Wired: "wired".
 */
data class DeviceKey(val kind: OutputKind, val address: String)

/** A profile of a device ("Living room", "Bedroom"…): a complete correction. */
data class DeviceProfile(val id: String, val name: String, val correction: Correction)

/** A device known to the app. */
data class KnownDevice(
    val key: DeviceKey,
    /** Displayed name (Bluetooth name by default, editable). */
    val name: String,
    /** null as long as the user has not chosen it ("new" device). */
    val category: DeviceCategory?,
    val profiles: List<DeviceProfile>,
    /** Profile applied on connection; null = no correction (bypass). */
    val activeProfileId: String?,
    /** Correction of this device enabled. Built-in speaker and wired: false by default. */
    val enabled: Boolean,
    val firstSeenMs: Long,
) {
    val activeProfile: DeviceProfile? get() = profiles.firstOrNull { it.id == activeProfileId }
}

/** Saving of the devices and their profiles (private file). */
interface DeviceRegistry {
    fun all(): List<KnownDevice>
    fun get(key: DeviceKey): KnownDevice?
    fun save(device: KnownDevice)
    fun remove(key: DeviceKey)
}

/** Current audio output (that of the music). */
data class CurrentOutput(
    val key: DeviceKey,
    val name: String,
    /** Rate of this output's mixer (44,100 over A2DP on the test phone). */
    val sampleRateHz: Int,
)

/**
 * Switching rule, pure and testable: which settings to apply for the current output.
 * Unknown device, or without an active profile, or disabled → null (no correction, never the
 * profile of another device).
 */
interface ProfileSelector {
    fun select(output: CurrentOutput?, registry: DeviceRegistry): DeviceProfile?
}

/** Addition to the correction player (engine): transition from one setting to another without clicks. */
interface CrossfadePlayer {
    /** Moves from the current correction to [settings] (null = neutral) in about [durationMs]. */
    fun crossfadeTo(settings: DpEqSettings?, durationMs: Int = 200)
}
