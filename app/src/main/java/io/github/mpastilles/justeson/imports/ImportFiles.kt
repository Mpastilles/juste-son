// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.imports

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns

/** Choix et lecture d'un fichier par le sélecteur de documents d'Android. */
object ImportFiles {
    fun pickIntent(): Intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
        .setType("*/*")
        .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/*", "application/octet-stream", "*/*"))

    fun displayName(context: Context, uri: Uri): String {
        val fromProvider = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        return fromProvider ?: uri.lastPathSegment.orEmpty()
    }

    /** Contenu du fichier, ou null s'il dépasse [ImportLogic.MAX_FILE_BYTES]. Lève une exception si illisible. */
    fun readLimited(context: Context, uri: Uri): ByteArray? {
        val max = ImportLogic.MAX_FILE_BYTES
        context.contentResolver.openInputStream(uri)!!.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > max) return null
            }
            return out.toByteArray()
        }
    }
}
