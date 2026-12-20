// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.correction

import android.content.Context
import java.io.File

/** Saving of the correction in a private file of the app. A corrupted file is ignored (load → null). */
class FileCorrectionStore(private val file: File) : CorrectionStore {

    override fun load(): Correction? {
        if (!file.isFile) return null
        return try { CorrectionCodec.decode(file.readText(Charsets.UTF_8)) } catch (e: Exception) { null }
    }

    /** Writes to a temporary file first then renames it: never a half-written file. */
    override fun save(correction: Correction) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(CorrectionCodec.encode(correction), Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.delete()
            if (!tmp.renameTo(file)) throw io.github.mpastilles.justeson.AppError(io.github.mpastilles.justeson.AppError.Reason.SAVE_FAILED)
        }
    }

    override fun clear() {
        file.delete()
    }

    companion object {
        fun of(context: Context) = FileCorrectionStore(File(context.filesDir, "correction.txt"))
    }
}
