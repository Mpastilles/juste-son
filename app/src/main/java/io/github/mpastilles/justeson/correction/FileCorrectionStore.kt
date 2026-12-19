// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.correction

import android.content.Context
import java.io.File

/** Enregistrement de la correction dans un fichier privé de l'app. Un fichier corrompu est ignoré (load → null). */
class FileCorrectionStore(private val file: File) : CorrectionStore {

    override fun load(): Correction? {
        if (!file.isFile) return null
        return try { CorrectionCodec.decode(file.readText(Charsets.UTF_8)) } catch (e: Exception) { null }
    }

    /** Écrit d'abord dans un fichier temporaire puis le renomme : jamais de fichier à moitié écrit. */
    override fun save(correction: Correction) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(CorrectionCodec.encode(correction), Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.delete()
            check(tmp.renameTo(file)) { "enregistrement impossible" }
        }
    }

    override fun clear() {
        file.delete()
    }

    companion object {
        fun of(context: Context) = FileCorrectionStore(File(context.filesDir, "correction.txt"))
    }
}
