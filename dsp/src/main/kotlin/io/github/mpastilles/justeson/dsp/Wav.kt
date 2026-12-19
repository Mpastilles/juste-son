// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/** Contenu d'un fichier WAV : premier canal en flottants (−1 à 1), fréquence et commentaire (ICMT). */
class WavData(val samples: DoubleArray, val sampleRate: Int, val comment: String? = null)

/**
 * Lecture et écriture de fichiers WAV, en Kotlin pur.
 * Lecture : PCM 8, 16, 24 et 32 bits, flottant 32 et 64 bits, WAVE_FORMAT_EXTENSIBLE ; seul le
 * premier canal est gardé. Écriture : PCM 16 bits mono, avec un commentaire optionnel dans un bloc
 * LIST/INFO/ICMT (lisible par Audacity, ffprobe…), qui porte le plan de mesure.
 */
object Wav {

    fun read(bytes: ByteArray): WavData {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(bytes.size >= 12 && tag(bytes, 0) == "RIFF" && tag(bytes, 8) == "WAVE") { "fichier WAV invalide" }
        var pos = 12
        var format = -1
        var channels = 0
        var sampleRate = 0
        var bits = 0
        var dataOffset = -1
        var dataSize = 0
        var comment: String? = null
        while (pos + 8 <= bytes.size) {
            val id = tag(bytes, pos)
            val size = buf.getInt(pos + 4).toLong().and(0xFFFFFFFFL).coerceAtMost((bytes.size - pos - 8).toLong()).toInt()
            val body = pos + 8
            when (id) {
                "fmt " -> {
                    format = buf.getShort(body).toInt() and 0xFFFF
                    channels = buf.getShort(body + 2).toInt()
                    sampleRate = buf.getInt(body + 4)
                    bits = buf.getShort(body + 14).toInt()
                    if (format == 0xFFFE && size >= 26) format = buf.getShort(body + 24).toInt() and 0xFFFF
                }
                "data" -> { dataOffset = body; dataSize = size }
                "LIST" -> if (size >= 4 && tag(bytes, body) == "INFO") {
                    var p = body + 4
                    while (p + 8 <= body + size) {
                        val sub = tag(bytes, p)
                        val len = buf.getInt(p + 4)
                        if (len < 0 || p + 8 + len > bytes.size) break
                        if (sub == "ICMT") comment = String(bytes, p + 8, len, Charsets.UTF_8).trimEnd('\u0000')
                        p += 8 + len + (len and 1)
                    }
                }
            }
            pos = body + size + (size and 1)
        }
        require(format >= 0 && dataOffset >= 0 && channels > 0 && sampleRate > 0) { "WAV sans bloc fmt ou data" }
        val frameBytes = channels * (bits / 8)
        require(frameBytes > 0) { "format WAV non pris en charge ($bits bits)" }
        val frames = dataSize / frameBytes
        val out = DoubleArray(frames)
        for (i in 0 until frames) {
            val o = dataOffset + i * frameBytes
            out[i] = when {
                format == 1 && bits == 8 -> ((bytes[o].toInt() and 0xFF) - 128) / 128.0
                format == 1 && bits == 16 -> buf.getShort(o) / 32_768.0
                format == 1 && bits == 24 -> {
                    val v = (bytes[o].toInt() and 0xFF) or ((bytes[o + 1].toInt() and 0xFF) shl 8) or (bytes[o + 2].toInt() shl 16)
                    v / 8_388_608.0
                }
                format == 1 && bits == 32 -> buf.getInt(o) / 2_147_483_648.0
                format == 3 && bits == 32 -> buf.getFloat(o).toDouble()
                format == 3 && bits == 64 -> buf.getDouble(o)
                else -> throw IllegalArgumentException("format WAV non pris en charge (code $format, $bits bits)")
            }
        }
        return WavData(out, sampleRate, comment)
    }

    /** WAV PCM 16 bits mono ; les valeurs hors de −1..1 sont écrêtées. */
    fun encodePcm16Mono(samples: DoubleArray, sampleRate: Int, comment: String? = null): ByteArray {
        val text = comment?.toByteArray(Charsets.UTF_8)
        val textLen = if (text == null) 0 else text.size + 1 // zéro final
        val textPadded = textLen + (textLen and 1)
        val listSize = if (text == null) 0 else 4 + 8 + textPadded
        val dataBytes = samples.size * 2
        val total = 4 + (8 + 16) + (if (text == null) 0 else 8 + listSize) + 8 + dataBytes
        val buf = ByteBuffer.allocate(8 + total).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII)).putInt(total)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII)).putInt(16)
        buf.putShort(1).putShort(1).putInt(sampleRate).putInt(sampleRate * 2).putShort(2).putShort(16)
        if (text != null) {
            buf.put("LIST".toByteArray(Charsets.US_ASCII)).putInt(listSize)
            buf.put("INFO".toByteArray(Charsets.US_ASCII))
            buf.put("ICMT".toByteArray(Charsets.US_ASCII)).putInt(textLen)
            buf.put(text)
            repeat(textPadded - text.size) { buf.put(0) }
        }
        buf.put("data".toByteArray(Charsets.US_ASCII)).putInt(dataBytes)
        for (s in samples) buf.putShort((s.coerceIn(-1.0, 1.0) * 32_767.0).roundToInt().toShort())
        return buf.array()
    }

    private fun tag(b: ByteArray, at: Int) = String(b, at, 4, Charsets.US_ASCII)
}
