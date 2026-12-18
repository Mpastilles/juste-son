// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.audio

import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Écriture d'un WAV mono en flottant 32 bits (format 3), pour l'analyse hors ligne. */
internal object WavFile {
    fun writeFloatMono(file: File, samples: DoubleArray, sampleRate: Int) {
        val dataBytes = samples.size * 4
        val buf = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII)).putInt(36 + dataBytes)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII)).putInt(16)
        buf.putShort(3).putShort(1).putInt(sampleRate).putInt(sampleRate * 4).putShort(4).putShort(32)
        buf.put("data".toByteArray(Charsets.US_ASCII)).putInt(dataBytes)
        for (s in samples) buf.putFloat(s.toFloat())
        FileOutputStream(file).use { it.write(buf.array()) }
    }
}
