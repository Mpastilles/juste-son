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
 * [decode] returns null for an unreadable file. An inconsistent device or profile is discarded on its own.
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

    fun decode(text: String): RegistryData? = try {
        parse(text)
    } catch (e: Exception) {
        null
    }

    private class Block(val keyText: String) {
        val fields = HashMap<String, String>()
        val profiles = ArrayList<String>()
    }

    private fun parse(text: String): RegistryData? {
        val lines = text.lines().filter { it.isNotBlank() }
        if (lines.firstOrNull()?.trim() != HEADER) return null
        var legacy: Correction? = null
        val blocks = ArrayList<Block>()
        for (l in lines.drop(1)) {
            val i = l.indexOf('=')
            if (i <= 0) return null
            val k = l.substring(0, i)
            val v = l.substring(i + 1)
            when (k) {
                "legacy" -> legacy = CorrectionCodec.decode(dec(v))
                "device" -> blocks.add(Block(dec(v)))
                "profile" -> (blocks.lastOrNull() ?: return null).profiles.add(v)
                else -> (blocks.lastOrNull() ?: return null).fields[k] = v
            }
        }
        val devices = ArrayList<KnownDevice>()
        for (b in blocks) {
            val d = try { device(b) } catch (e: Exception) { null } ?: continue
            if (devices.none { it.key == d.key }) devices.add(d)
        }
        return RegistryData(devices, legacy)
    }

    private fun device(b: Block): KnownDevice? {
        val key = DeviceLogic.parseKey(b.keyText) ?: return null
        val profiles = ArrayList<DeviceProfile>()
        for (p in b.profiles) {
            val parts = p.split(';')
            if (parts.size != 3) continue
            val c = CorrectionCodec.decode(dec(parts[2])) ?: continue
            val id = dec(parts[0])
            if (id.isEmpty() || profiles.any { it.id == id }) continue
            profiles.add(DeviceProfile(id, dec(parts[1]), c))
        }
        return KnownDevice(
            key = key,
            name = dec(b.fields["name"] ?: return null),
            category = b.fields["category"]?.let { DeviceCategory.valueOf(it) },
            profiles = profiles,
            activeProfileId = b.fields["active"]?.let { dec(it) },
            enabled = when (b.fields["enabled"]) { "true" -> true; "false" -> false; else -> return null },
            firstSeenMs = (b.fields["first"] ?: return null).toLong(),
        )
    }
}
