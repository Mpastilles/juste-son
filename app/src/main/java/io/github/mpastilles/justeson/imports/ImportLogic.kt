// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.imports

import io.github.mpastilles.justeson.correction.Correction
import io.github.mpastilles.justeson.devices.DeviceCategory
import io.github.mpastilles.justeson.dsp.HeadphoneTarget
import io.github.mpastilles.justeson.measure.MeasureMode

/** Règles pures de l'écran d'import (sprint 5), testables sur JVM. */
object ImportLogic {
    /** Taille maximale d'un fichier importé (une mesure en texte pèse quelques dizaines de Ko). */
    const val MAX_FILE_BYTES = 2 * 1024 * 1024

    /** Cible par défaut selon la catégorie de l'appareil (D30) : casque → Harman casque, sinon Harman intra. */
    fun defaultTarget(category: DeviceCategory?): HeadphoneTarget = when (category) {
        DeviceCategory.HEADPHONES -> HeadphoneTarget.HARMAN_OVER_EAR_2018
        else -> HeadphoneTarget.HARMAN_IN_EAR_2019
    }

    /** Catégorie d'un appareil sans catégorie, d'après la cible choisie (Écouteurs ou Casque). */
    fun categoryForTarget(target: HeadphoneTarget): DeviceCategory = when (target) {
        HeadphoneTarget.HARMAN_IN_EAR_2019, HeadphoneTarget.HARMAN_IN_EAR_2019_NO_BASS -> DeviceCategory.EARBUDS
        else -> DeviceCategory.HEADPHONES
    }

    /** Catégorie à enregistrer : celle de l'appareil si elle existe, sinon déduite de la cible. */
    fun categoryToSave(current: DeviceCategory?, target: HeadphoneTarget?): DeviceCategory =
        current ?: target?.let { categoryForTarget(it) } ?: DeviceCategory.EARBUDS

    /** Vrai pour les catégories mises en avant dans la liste des appareils. */
    fun isHeadphoneLike(c: DeviceCategory?): Boolean = c == DeviceCategory.EARBUDS || c == DeviceCategory.HEADPHONES

    /** Cibles proposées, la cible par défaut de la catégorie en tête. */
    fun targetsFor(category: DeviceCategory?): List<HeadphoneTarget> {
        val d = defaultTarget(category)
        return listOf(d) + HeadphoneTarget.values().filter { it != d }
    }

    /** Nom de profil par défaut : nom du fichier sans extension (sans dossier), au plus 60 caractères. */
    fun defaultProfileName(fileName: String?, fallback: String): String {
        val base = fileName.orEmpty().substringAfterLast('/').substringAfterLast('\\').trim()
        val dot = base.lastIndexOf('.')
        val stem = (if (dot > 0) base.substring(0, dot) else base).trim()
        return stem.ifEmpty { fallback }.take(60)
    }

    /** Profil importé sans mesure : l'écran du profil masque alors les courbes de mesure et de cible. */
    fun isProfileOnly(c: Correction): Boolean =
        c.mode == MeasureMode.IMPORT && c.measuredDb.all { it == 0.0 } && c.targetDb.all { it == 0.0 }
}

/** Décodage du texte d'un fichier importé : UTF-16 si la marque d'ordre des octets l'indique, sinon UTF-8 (marque retirée). */
fun decodeImportedText(bytes: ByteArray): String {
    val s = when {
        bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        else -> String(bytes, Charsets.UTF_8)
    }
    return s.removePrefix("\uFEFF")
}
