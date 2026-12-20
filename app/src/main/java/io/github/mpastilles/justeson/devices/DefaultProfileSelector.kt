// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

/**
 * Switching rule (pure, without Android): the active profile of the output device, if it is known,
 * enabled and has an existing active profile. Otherwise null (no correction): never the profile
 * of another device, even with the same name.
 *
 * `Correction.active` (legacy from sprint 3) is ignored: only [KnownDevice.enabled] decides.
 */
object DefaultProfileSelector : ProfileSelector {

    override fun select(output: CurrentOutput?, registry: DeviceRegistry): DeviceProfile? {
        val device = find(output?.key ?: return null, registry) ?: return null
        if (!device.enabled) return null
        return device.activeProfile
    }

    /**
     * Device saved for [key]. Bluetooth: address compared case-insensitively
     * (the contract requires upper case, but an old file or an entry may differ).
     */
    fun find(key: DeviceKey, registry: DeviceRegistry): KnownDevice? {
        runCatching { registry.get(key) }.getOrNull()?.let { return it }
        return runCatching { registry.all() }.getOrDefault(emptyList())
            .firstOrNull { it.key.kind == key.kind && it.key.address.equals(key.address, ignoreCase = true) }
    }

    /** Correction enabled by default on discovery: Bluetooth yes, built-in speaker and wired no. */
    fun enabledByDefault(kind: OutputKind): Boolean = when (kind) {
        OutputKind.BLUETOOTH -> true
        OutputKind.BUILTIN_SPEAKER, OutputKind.WIRED -> false
        OutputKind.USB, OutputKind.OTHER -> false
    }

    /** Record of a device seen for the first time: category to choose, no profile. */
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
