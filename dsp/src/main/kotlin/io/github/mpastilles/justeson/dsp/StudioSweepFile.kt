// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * Plan temporel du fichier de balayage « studio » (V1.1, mesure d'une source externe) : le fichier est joué par
 * une autre machine (PC + carte son), sans aucune liaison avec le téléphone. Tout se déduit de ce plan FIXE :
 *
 *     silence [leadS] │ repère │ silence [afterMarkerS] │ G ×2 (écart [gapS]) │ silence [betweenChannelsS] │
 *     D ×2 (écart [gapS]) │ silence [beforeEndMarkerS] │ repère de fin │ silence [tailS]
 *
 * - Repère (début et fin, identique sur les deux canaux) : balayage exponentiel DESCENDANT de [markerS] s,
 *   [markerHighHz] → [markerLowHz]. Descendant : il ne ressemble à aucun balayage de mesure (montants), la
 *   corrélation ne les confond pas. Bande 200 Hz–8 kHz : reproduite par toute enceinte et captée par tout micro.
 *   Le repère de fin donne la dérive d'horloge sur toute la durée du fichier (≈ 35 s) et prouve que la lecture
 *   est allée jusqu'au bout.
 * - Balayages de mesure : 20 Hz–20 kHz, [sweepDurationS] s, crête [peakDbfs] dBFS, sur un seul canal à la fois
 *   (l'autre est en silence numérique), deux répétitions par canal (contrôle de cohérence, D23).
 * - Les silences entre les blocs servent à mesurer le bruit de fond de chaque canal avant et après ses balayages
 *   (mêmes fenêtres que la V1 : 1 s de bruit, 0,5 s de traîne de la pièce) : chaque canal se lit comme un point V1
 *   ([channelPlan]) et passe par les mêmes contrôles ([PointAnalyzer]).
 *
 * Durée par défaut : 38 s.
 */
data class StudioPlan(
    val sampleRate: Int = 48_000,
    val sweepDurationS: Double = 6.0,
    val peakDbfs: Double = -12.0,
    val leadS: Double = 0.5,
    val markerS: Double = 1.0,
    val markerLowHz: Double = 200.0,
    val markerHighHz: Double = 8_000.0,
    val afterMarkerS: Double = 2.0,
    val gapS: Double = 1.5,
    val betweenChannelsS: Double = 3.0,
    val beforeEndMarkerS: Double = 2.5,
    val tailS: Double = 1.0,
) {
    init {
        require(sweepDurationS in 2.0..15.0 && peakDbfs <= -6.0)
        require(afterMarkerS >= 1.6 && betweenChannelsS >= 2.6 && beforeEndMarkerS >= 2.1 && gapS >= 1.1)
    }

    private fun s(seconds: Double) = (seconds * sampleRate).roundToInt()

    val sweep: ExpSweep get() = ExpSweep(sampleRate = sampleRate, durationS = sweepDurationS, peakDbfs = peakDbfs)

    /** Balayage du repère, MONTANT (le repère joué est ce signal retourné, voir [markerSamples]). */
    val markerSweep: ExpSweep get() = ExpSweep(
        sampleRate = sampleRate, durationS = markerS, startHz = markerLowHz, endHz = markerHighHz,
        fadeS = 0.02, peakDbfs = peakDbfs,
    )

    /** Repère tel qu'il est joué : balayage descendant. */
    fun markerSamples(): DoubleArray = markerSweep.generate().reversedArray()

    val sweepLength: Int get() = s(sweepDurationS)
    val markerLength: Int get() = s(markerS)
    val sweepSpacing: Int get() = sweepLength + s(gapS)

    val markerStart: Int get() = s(leadS)
    val leftStart: Int get() = markerStart + markerLength + s(afterMarkerS)
    val rightStart: Int get() = leftStart + sweepSpacing + sweepLength + s(betweenChannelsS)
    val endMarkerStart: Int get() = rightStart + sweepSpacing + sweepLength + s(beforeEndMarkerS)
    val totalLength: Int get() = endMarkerStart + markerLength + s(tailS)

    /** Début du balayage [k] (0 ou 1) du canal [channel] (0 = gauche, 1 = droite), en échantillons du fichier. */
    fun sweepStart(channel: Int, k: Int): Int {
        require(channel in 0..1 && k in 0..1)
        return (if (channel == 0) leftStart else rightStart) + k * sweepSpacing
    }

    /** Écart nominal (échantillons du fichier) entre le début des balayages gauche et droit. */
    val leftToRight: Int get() = rightStart - leftStart

    /**
     * Plan d'un canal vu comme un point V1 : 1 s de bruit avant, deux balayages, 0,5 s de traîne puis 1 s de
     * bruit après. La « latence » cherchée (0,5 s) n'est que la marge autour de la position prédite.
     */
    fun channelPlan(): SweepPlan = SweepPlan(
        sampleRate = sampleRate, sweepDurationS = sweepDurationS, sweepPeakDbfs = peakDbfs, sweepsPerPoint = 2,
        wakeS = 0.0, noiseS = 1.0, gapS = gapS, decayS = 0.5, noiseAfterS = 1.0, maxLatencyS = 0.5,
    )

    /** Les deux canaux du fichier, en flottants (−1 à 1). */
    fun channels(): Pair<DoubleArray, DoubleArray> {
        val left = DoubleArray(totalLength)
        val right = DoubleArray(totalLength)
        val marker = markerSamples()
        for (m in intArrayOf(markerStart, endMarkerStart)) {
            marker.copyInto(left, m)
            marker.copyInto(right, m)
        }
        val x = sweep.generate()
        for (k in 0..1) {
            x.copyInto(left, sweepStart(0, k))
            x.copyInto(right, sweepStart(1, k))
        }
        return left to right
    }

    val durationS: Double get() = totalLength.toDouble() / sampleRate
}

/** Écriture du fichier de balayage : WAV PCM 24 bits stéréo (gauche puis droite dans chaque trame). */
object StudioSweepFile {

    /** Nom proposé à l'enregistrement. */
    const val FILE_NAME = "juste-son-balayage-studio-48k.wav"

    private fun comment(plan: StudioPlan) =
        "juste-son studio v1; fs=${plan.sampleRate}; sweepS=${plan.sweepDurationS}; peakDbfs=${plan.peakDbfs}"

    /** Fichier complet en mémoire (≈ 11 Mo pour 38 s) : pour les tests. */
    fun encode(plan: StudioPlan = StudioPlan()): ByteArray {
        val out = java.io.ByteArrayOutputStream(plan.totalLength * 6 + 256)
        write(plan, out)
        return out.toByteArray()
    }

    /**
     * Écrit le fichier dans [out] par blocs, sans construire les deux canaux en mémoire (seuls le balayage et le
     * repère sont calculés, ≈ 3 Mo). Échantillons identiques à [StudioPlan.channels].
     */
    fun write(plan: StudioPlan, out: java.io.OutputStream) {
        out.write(header(plan.totalLength, plan.sampleRate, comment(plan)))
        val sweep = plan.sweep.generate()
        val marker = plan.markerSamples()
        val markers = intArrayOf(plan.markerStart, plan.endMarkerStart)
        val frames = 4_096
        val block = ByteArray(frames * 6)
        var i = 0
        while (i < plan.totalLength) {
            val n = minOf(frames, plan.totalLength - i)
            for (j in 0 until n) {
                val t = i + j
                var l = 0.0
                var r = 0.0
                for (m in markers) if (t >= m && t < m + marker.size) { l = marker[t - m]; r = l }
                for (k in 0..1) {
                    val a = plan.sweepStart(0, k)
                    if (t >= a && t < a + sweep.size) l = sweep[t - a]
                    val b = plan.sweepStart(1, k)
                    if (t >= b && t < b + sweep.size) r = sweep[t - b]
                }
                put24(block, j * 6, l)
                put24(block, j * 6 + 3, r)
            }
            out.write(block, 0, n * 6)
            i += n
        }
        out.flush()
    }

    /** WAV PCM 24 bits stéréo ; valeurs hors de −1..1 écrêtées. */
    fun encodePcm24Stereo(left: DoubleArray, right: DoubleArray, sampleRate: Int, comment: String? = null): ByteArray {
        require(left.size == right.size)
        val h = header(left.size, sampleRate, comment)
        val out = ByteArray(h.size + left.size * 6)
        h.copyInto(out)
        for (i in left.indices) {
            put24(out, h.size + i * 6, left[i])
            put24(out, h.size + i * 6 + 3, right[i])
        }
        return out
    }

    /** En-tête RIFF/WAVE : fmt PCM 24 bits stéréo, commentaire ICMT facultatif, en-tête du bloc data. */
    private fun header(frames: Int, sampleRate: Int, comment: String?): ByteArray {
        val text = comment?.toByteArray(Charsets.UTF_8)
        val textLen = if (text == null) 0 else text.size + 1
        val textPadded = textLen + (textLen and 1)
        val listSize = if (text == null) 0 else 4 + 8 + textPadded
        val dataBytes = frames * 6
        val headerSize = 12 + (8 + 16) + (if (text == null) 0 else 8 + listSize) + 8
        val total = headerSize - 8 + dataBytes
        val buf = ByteBuffer.allocate(headerSize).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII)).putInt(total)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII)).putInt(16)
        buf.putShort(1).putShort(2).putInt(sampleRate).putInt(sampleRate * 6).putShort(6).putShort(24)
        if (text != null) {
            buf.put("LIST".toByteArray(Charsets.US_ASCII)).putInt(listSize)
            buf.put("INFO".toByteArray(Charsets.US_ASCII))
            buf.put("ICMT".toByteArray(Charsets.US_ASCII)).putInt(textLen)
            buf.put(text)
            repeat(textPadded - text.size) { buf.put(0) }
        }
        buf.put("data".toByteArray(Charsets.US_ASCII)).putInt(dataBytes)
        return buf.array()
    }

    private fun put24(b: ByteArray, at: Int, v: Double) {
        val q = (v.coerceIn(-1.0, 1.0) * 8_388_607.0).roundToInt()
        b[at] = (q and 0xFF).toByte()
        b[at + 1] = ((q shr 8) and 0xFF).toByte()
        b[at + 2] = ((q shr 16) and 0xFF).toByte()
    }
}
