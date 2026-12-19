// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import io.github.mpastilles.justeson.correction.Correction
import io.github.mpastilles.justeson.correction.CorrectionCodec
import java.net.URLDecoder
import java.net.URLEncoder

/** Contenu du fichier des appareils : les appareils et, tant qu'elle n'est pas rattachée, la correction du sprint 3. */
data class RegistryData(
    val devices: List<KnownDevice> = emptyList(),
    /**
     * Correction unique du sprint 3, en attente d'être rattachée à l'appareil Bluetooth qui porte son
     * [Correction.outputName] (l'adresse n'était pas enregistrée). Voir `FileDeviceRegistry.claimLegacy`.
     */
    val legacy: Correction? = null,
)

/**
 * Format texte maison du registre, sans dépendance Android (testable sur JVM). Une ligne « clé=valeur » ;
 * tout texte libre est encodé en pourcentage (une correction tient sur une seule ligne) :
 *
 *     justeson-devices 1
 *     legacy=<correction du sprint 3, si en attente>
 *     device=<KIND|ADRESSE>          ← ouvre un appareil ; les lignes suivantes le concernent
 *     name=… / category=… (absente = nouvel appareil) / active=<id du profil> (absente = aucune correction)
 *     enabled=true|false / first=<ms>
 *     profile=<id>;<nom>;<correction>
 *
 * [decode] renvoie null pour un fichier illisible. Un appareil ou un profil incohérent est écarté seul.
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
