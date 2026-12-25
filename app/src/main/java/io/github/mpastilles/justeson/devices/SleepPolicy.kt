// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

/**
 * When the switching service may stop, and which Bluetooth connections must wake it (D74). Pure, testable.
 *
 * The session 0 effect lives and dies with the app's process: the service must run while a correction applies, and
 * only then. Android wakes a stopped app for a Bluetooth connection, not for a wired or USB one, nor when the sound
 * moves between outputs that are already connected: in these cases the service stays.
 */
object SleepPolicy {
    /** What a broadcast received while the service is stopped says. */
    enum class Link {
        /** Radio link (ACL): any Bluetooth device, watches included; comes before the music link. */
        RADIO,
        /** Music link (A2DP or LE Audio): this device plays sound. */
        MUSIC,
    }

    private fun corrected(d: KnownDevice) = d.enabled && d.activeProfile != null

    /**
     * True if nothing needs the service: no device with an active correction is connected, and all those that have one
     * will wake the app when they connect. [connected] = every connected output, not only the one that plays.
     * [bluetoothAllowed] = Bluetooth permission granted; without it no connection broadcast is received.
     */
    fun canSleep(devices: List<KnownDevice>, connected: Collection<DeviceKey>, bluetoothAllowed: Boolean): Boolean {
        if (!bluetoothAllowed) return false
        return devices.filter { corrected(it) }.none { d ->
            // A masked address cannot be compared with the connected ones for sure: the service stays.
            d.key.kind != OutputKind.BLUETOOTH || DeviceLogic.isAnonymized(d.key) || connected.any { same(it, d.key) }
        }
    }

    /**
     * True if this connection needs the service: a corrected device (as soon as its radio link is up, to be ready before
     * the music), or a device that plays sound and is unknown (to save and announce it). [legacyPending]: a correction
     * still waits for its device (sprint 3), which may be any one that plays sound.
     */
    fun shouldWake(address: String?, link: Link, devices: List<KnownDevice>, legacyPending: Boolean): Boolean {
        if (address.isNullOrBlank()) return link == Link.MUSIC
        val known = devices.firstOrNull { same(it.key, DeviceKey(OutputKind.BLUETOOTH, address.trim())) }
        if (known != null && corrected(known)) return true
        return link == Link.MUSIC && (known == null || legacyPending)
    }

    private fun same(a: DeviceKey, b: DeviceKey) = a.kind == b.kind && a.address.equals(b.address, ignoreCase = true)
}
