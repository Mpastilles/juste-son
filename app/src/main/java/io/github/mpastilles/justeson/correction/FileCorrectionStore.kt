// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.correction

import android.content.Context
import io.github.mpastilles.justeson.AppError
import io.github.mpastilles.justeson.AtomicFiles
import java.io.File

/** Saving of the correction in a private file of the app. A corrupted file is ignored (load → null). */
class FileCorrectionStore(private val file: File) : CorrectionStore {

    override fun load(): Correction? {
        if (!file.isFile) return null
        return try { CorrectionCodec.decode(file.readText(Charsets.UTF_8)) } catch (e: Exception) { null }
    }

    /** Atomic writing ([AtomicFiles.replace]): never a half-written file. */
    override fun save(correction: Correction) {
        if (!AtomicFiles.replace(file, CorrectionCodec.encode(correction))) throw AppError(AppError.Reason.SAVE_FAILED)
    }

    override fun clear() {
        file.delete()
    }

    companion object {
        fun of(context: Context) = FileCorrectionStore(File(context.filesDir, "correction.txt"))
    }
}
