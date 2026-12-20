// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import io.github.mpastilles.justeson.correction.Correction
import io.github.mpastilles.justeson.correction.CorrectionCodec
import java.net.URLDecoder
import java.net.URLEncoder

/** Content of the devices file: the devices and, as long as it is not attached, the sprint 3 correction. */
data class RegistryData(
    val devices: List<KnownDevice> = emptyList(),
    /**
     * Single correction from sprint 3, waiting to be attached to the Bluetooth device that carries its
     * [Correction.outputName] (the address was not saved). See `FileDeviceRegistry.claimLegacy`.
     */
    val legacy: Correction? = null,
)

/**
 * In-house text format of the registry, without Android dependency (testable on the JVM). One "key=value" line;
 * any free text is percent-encoded (a correction fits on a single line):
 *
 *     justeson-devices 1
 *     legacy=<sprint 3 correction, if waiting>
 *     device=<KIND|ADDRESS>          ← opens a device; the following lines concern it
 *     name=… / category=… (absent = new device) / active=<profile id> (absent = no correction)
 *     enabled=true|false / first=<ms>
 *     profile=<id>;<name>;<correction>
 *
 * [decode] returns null when the text is not a registry (header). The rest is read tolerantly: an unknown line
 * or field, an inconsistent device or profile is skipped on its own ([decodeChecked] tells whether anything was).
 */
object DeviceCodec {
    private const val HEADER = "justeson-devices 1"

    fun encode(data: RegistryData): String = buildString {
        append(HEADER).append('\n')
        data.legacy?.let { line("legacy", enc(CorrectionCodec.encode(it))) }
        for (d in data.devices) {
            line("device", enc(DeviceLogic.keyString(d.key)))
            line("name", enc(d.name))
            d.category?.let { line("category", it.name) }
            d.activeProfileId?.let { line("active", enc(it)) }
            line("enabled", d.enabled)
            line("first", d.firstSeenMs)
            for (p in d.profiles) line("profile", enc(p.id) + ";" + enc(p.name) + ";" + enc(CorrectionCodec.encode(p.correction)))
        }
    }

    private fun StringBuilder.line(k: String, v: Any) { append(k).append('=').append(v).append('\n') }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun dec(s: String) = URLDecoder.decode(s, "UTF-8")

    fun decode(text: String): RegistryData? = decodeChecked(text)?.data

    /**
     * Result of a tolerant read: [complete] is false when something of the file was not understood
     * (unknown line or field, discarded device or profile, unknown category). Writing [data] back
     * would then lose that part: the caller keeps a copy of the original file first.
     */
    class Decoded(val data: RegistryData, val complete: Boolean)

    /** Tolerant read: skips what it does not understand instead of rejecting the whole file. Null: not a registry. */
    fun decodeChecked(text: String): Decoded? = try {
        parse(text)
    } catch (e: Exception) {
        null
    }

    private val DEVICE_FIELDS = setOf("name", "category", "active", "enabled", "first")

    private class Block(val keyText: String) {
        val fields = HashMap<String, String>()
        val profiles = ArrayList<String>()
    }

    private fun parse(text: String): Decoded? {
        val lines = text.lines().filter { it.isNotBlank() }
        if (lines.firstOrNull()?.trim() != HEADER) return null
        var complete = true
        var legacy: Correction? = null
        val blocks = ArrayList<Block>()
        for (l in lines.drop(1)) {
            val i = l.indexOf('=')
            if (i <= 0) { complete = false; continue }
            val k = l.substring(0, i)
            val v = l.substring(i + 1)
            when (k) {
                "legacy" -> legacy = CorrectionCodec.decode(dec(v)).also { if (it == null) complete = false }
                "device" -> blocks.add(Block(dec(v)))
                else -> {
                    val b = blocks.lastOrNull()
                    when {
                        b == null || (k != "profile" && k !in DEVICE_FIELDS) -> complete = false
                        k == "profile" -> b.profiles.add(v)
                        else -> b.fields[k] = v
                    }
                }
            }
        }
        val devices = ArrayList<KnownDevice>()
        for (b in blocks) {
            val r = try { device(b) } catch (e: Exception) { null }
            if (r == null) { complete = false; continue }
            if (!r.second) complete = false
            if (devices.none { it.key == r.first.key }) devices.add(r.first) else complete = false
        }
        return Decoded(RegistryData(devices, legacy), complete)
    }

    /** The device and whether all of it was understood; null when the device itself is unreadable. */
    private fun device(b: Block): Pair<KnownDevice, Boolean>? {
        var complete = true
        val key = DeviceLogic.parseKey(b.keyText) ?: return null
        val profiles = ArrayList<DeviceProfile>()
        for (p in b.profiles) {
            val parts = p.split(';')
            if (parts.size != 3) { complete = false; continue }
            val c = CorrectionCodec.decode(dec(parts[2]))
            val id = dec(parts[0])
            if (c == null || id.isEmpty() || profiles.any { it.id == id }) { complete = false; continue }
            profiles.add(DeviceProfile(id, dec(parts[1]), c))
        }
        // A category written by a newer version: the device stays, its type will be asked again.
        val category = b.fields["category"]?.let { name ->
            DeviceCategory.values().firstOrNull { it.name == name }.also { if (it == null) complete = false }
        }
        return KnownDevice(
            key = key,
            name = dec(b.fields["name"] ?: return null),
            category = category,
            profiles = profiles,
            activeProfileId = b.fields["active"]?.let { dec(it) },
            enabled = when (b.fields["enabled"]) { "true" -> true; "false" -> false; else -> return null },
            firstSeenMs = (b.fields["first"] ?: return null).toLong(),
        ) to complete
    }
}
