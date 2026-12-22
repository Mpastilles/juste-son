// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.imports

import io.github.mpastilles.justeson.correction.Correction
import io.github.mpastilles.justeson.devices.DeviceCategory
import io.github.mpastilles.justeson.devices.OutputKind
import io.github.mpastilles.justeson.dsp.HeadphoneTarget
import io.github.mpastilles.justeson.measure.MeasureMode

/** Pure rules of the import screen (sprint 5), testable on the JVM. */
object ImportLogic {
    /** Maximum size of an imported file (a measurement as text weighs a few tens of KB). */
    const val MAX_FILE_BYTES = 2 * 1024 * 1024

    /**
     * Maximum size of a profile backup: about 47 KB per profile (curves included), so ≈ 350 profiles. The
     * 2 MiB of [MAX_FILE_BYTES] refused a backup the app had made itself beyond ≈ 44 profiles (ProfileBackupTest).
     */
    const val MAX_BACKUP_BYTES = 16 * 1024 * 1024

    /** Default target according to the device category (D30): headphones → Harman over-ear, otherwise Harman in-ear. */
    fun defaultTarget(category: DeviceCategory?): HeadphoneTarget = when (category) {
        DeviceCategory.HEADPHONES -> HeadphoneTarget.HARMAN_OVER_EAR_2018
        else -> HeadphoneTarget.HARMAN_IN_EAR_2019
    }

    /** Category of a device without a category, from the chosen target (Earbuds or Headphones). */
    fun categoryForTarget(target: HeadphoneTarget): DeviceCategory = when (target) {
        HeadphoneTarget.HARMAN_IN_EAR_2019, HeadphoneTarget.HARMAN_IN_EAR_2019_NO_BASS -> DeviceCategory.EARBUDS
        else -> DeviceCategory.HEADPHONES
    }

    /** Category to save: that of the device if it exists, otherwise deduced from the target. */
    fun categoryToSave(current: DeviceCategory?, target: HeadphoneTarget?): DeviceCategory =
        current ?: target?.let { categoryForTarget(it) } ?: DeviceCategory.EARBUDS

    /** True for the categories highlighted in the device list. */
    fun isHeadphoneLike(c: DeviceCategory?): Boolean = c == DeviceCategory.EARBUDS || c == DeviceCategory.HEADPHONES

    /**
     * True if the current output can be the headphones to correct: not the phone speaker, and a type that is either
     * headphones or not chosen yet. Otherwise the import screen asks to connect them.
     */
    fun headphonesConnected(output: OutputKind?, category: DeviceCategory?): Boolean =
        output != null && output != OutputKind.BUILTIN_SPEAKER && (category == null || isHeadphoneLike(category))

    /** Offered targets, the category's default target first. */
    fun targetsFor(category: DeviceCategory?): List<HeadphoneTarget> {
        val d = defaultTarget(category)
        return listOf(d) + HeadphoneTarget.values().filter { it != d }
    }

    /** Default profile name: file name without extension (without folder), at most 60 characters. */
    fun defaultProfileName(fileName: String?, fallback: String): String {
        val base = fileName.orEmpty().substringAfterLast('/').substringAfterLast('\\').trim()
        val dot = base.lastIndexOf('.')
        val stem = (if (dot > 0) base.substring(0, dot) else base).trim()
        return stem.ifEmpty { fallback }.take(60)
    }

    /** Profile imported without a measurement: the profile screen then hides the measurement and target curves. */
    fun isProfileOnly(c: Correction): Boolean =
        c.mode == MeasureMode.IMPORT && c.measuredDb.all { it == 0.0 } && c.targetDb.all { it == 0.0 }
}

/** Decoding of an imported file's text: UTF-16 if the byte order mark says so, otherwise UTF-8 (mark removed). */
fun decodeImportedText(bytes: ByteArray): String {
    val s = when {
        bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        else -> String(bytes, Charsets.UTF_8)
    }
    return s.removePrefix("\uFEFF")
}
