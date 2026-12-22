// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import java.io.File
import java.io.FileOutputStream

/**
 * Atomic replacement of a small private file, in plain java.io (testable on the JVM, unlike
 * `android.util.AtomicFile`): a power cut leaves either the old content or the new one.
 */
object AtomicFiles {

    /** Temporary file used by [replace]. Never read back: a leftover is simply overwritten by the next save. */
    fun tempOf(file: File) = File(file.parentFile, file.name + ".tmp")

    /**
     * Writes [text] (UTF-8) to a temporary file, forces it to the disk, then renames it to [file]. Without the
     * sync, the rename could reach the disk before the data and leave an empty file after a power cut.
     *
     * Returns false if the rename failed. A write or sync error (disk full…) is thrown, [file] being untouched.
     */
    fun replace(file: File, text: String): Boolean {
        val tmp = tempOf(file)
        try {
            FileOutputStream(tmp).use {
                it.write(text.toByteArray(Charsets.UTF_8))
                it.fd.sync()
            }
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
        if (tmp.renameTo(file)) return true
        file.delete()
        return tmp.renameTo(file)
    }
}
