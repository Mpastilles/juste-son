// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

/**
 * "Undo" after deleting a profile or forgetting a device (D58), instead of a confirmation dialog.
 *
 * The deletion is written at once (nothing is lost if the app stops); the device as it was just before is kept in
 * memory for a few seconds, and [merge] puts back what was deleted without undoing anything done since.
 */
object UndoDelete {
    /** How long "Undo" is offered after a deletion made on a screen that then closes. */
    const val WINDOW_MS = 10_000L

    /** [wholeDevice]: the device was forgotten (not only one of its profiles deleted). */
    class Pending(val before: KnownDevice, val wholeDevice: Boolean, val message: String, val atMs: Long)

    private var pending: Pending? = null

    /** Remembers [before] (the device just before the deletion) with the [message] to show. */
    @Synchronized fun offer(before: KnownDevice, wholeDevice: Boolean, message: String, nowMs: Long) {
        pending = Pending(before, wholeDevice, message, nowMs)
    }

    /** The pending deletion of [key] if still recent, removed from the hub (it is offered once). */
    @Synchronized fun take(key: DeviceKey?, nowMs: Long): Pending? {
        val p = pending ?: return null
        if (nowMs - p.atMs > WINDOW_MS) { pending = null; return null }
        if (key != null && p.before.key != key) return null
        pending = null
        return p
    }

    /**
     * Pure rule: the device after undoing a deletion. [current] = the device now (null if it is no longer known),
     * [before] = the device just before the deletion.
     *
     * - Every profile of [before] comes back at its place (its current version if it still exists); profiles added
     *   since are kept after them.
     * - Profile deleted ([wholeDevice] false): name, type, switch and active profile are the current ones (the active
     *   profile comes back only if none was chosen since).
     * - Device forgotten ([wholeDevice] true): the app may already have re-created it blank (it is the current
     *   output): its settings before are put back.
     */
    fun merge(current: KnownDevice?, before: KnownDevice, wholeDevice: Boolean): KnownDevice {
        if (current == null) return before
        val now = current.profiles.associateBy { it.id }
        val beforeIds = before.profiles.map { it.id }.toSet()
        val profiles = before.profiles.map { now[it.id] ?: it } + current.profiles.filter { it.id !in beforeIds }
        return if (wholeDevice) before.copy(profiles = profiles, activeProfileId = before.activeProfileId ?: current.activeProfileId)
        else current.copy(profiles = profiles, activeProfileId = current.activeProfileId ?: before.activeProfileId)
    }

    /** Applies [merge] to [registry]. */
    fun restore(registry: DeviceRegistry, before: KnownDevice, wholeDevice: Boolean) {
        synchronized(registry) { registry.save(merge(registry.get(before.key), before, wholeDevice)) }
    }
}
