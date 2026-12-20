// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Enregistrements rejoués depuis src/test/resources/points/ (WAV écrits par l'app ou par
 * [ecritLaFixtureSynthetique]). Le commentaire du WAV porte le plan de mesure et l'index de début
 * de lecture. Pour ajouter un enregistrement du téléphone :
 * adb pull /sdcard/Android/data/io.github.mpastilles.justeson/files/points/point-….wav dsp/src/test/resources/points/reel/
 * Le dossier reel/ reste hors du dépôt (enregistrements faits chez Mathias, .gitignore) : sans lui,
 * seuls les enregistrements synthétiques sont rejoués.
 */
class RecordedPointTest {

    /** Scénario de la fixture synthétique : latence 730 ms, dérive +35 ppm, 16 bits. */
    private val fixtureScenario = PointScenario(latencyS = 0.73, driftPpm = 35.0, seed = 11)

    @Test
    fun wavAllerRetourAvecLePlanEnCommentaire() {
        val plan = SweepPlan(sweepDurationS = 3.0, sweepsPerPoint = 3)
        val x = DoubleArray(1_000) { kotlin.math.sin(it * 0.05) * 0.5 }
        val bytes = Wav.encodePcm16Mono(x, 48_000, plan.toComment(12_345))
        val back = Wav.read(bytes)
        assertEquals(48_000, back.sampleRate)
        assertEquals(x.size, back.samples.size)
        for (i in x.indices) assertEquals(x[i], back.samples[i], 1.0 / 32_000)
        val (plan2, start) = assertNotNull(SweepPlan.fromComment(back.comment))
        assertEquals(plan, plan2)
        assertEquals(12_345, start)
        // Le WAV flottant 32 bits du test du micro (sprint 1) se relit aussi.
        val f = java.nio.ByteBuffer.allocate(44 + 8).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        f.put("RIFF".toByteArray()).putInt(36 + 8).put("WAVE".toByteArray()).put("fmt ".toByteArray()).putInt(16)
        f.putShort(3).putShort(1).putInt(48_000).putInt(192_000).putShort(4).putShort(32)
        f.put("data".toByteArray()).putInt(8).putFloat(0.25f).putFloat(-0.5f)
        val fl = Wav.read(f.array())
        assertEquals(listOf(0.25, -0.5), fl.samples.toList())
    }

    @Test
    fun enregistrementsRejouesTraversentToutLaChaine() {
        val dir = javaClass.getResource("/points")?.let { File(it.toURI()) }
        // Enregistrements synthétiques à la racine, enregistrements du téléphone dans reel/.
        val files = listOfNotNull(dir, dir?.let { File(it, "reel") }).flatMap { d ->
            d.listFiles { f -> f.name.endsWith(".wav") }?.sortedBy { it.name }.orEmpty()
        }
        assertTrue(files.any { it.name == FIXTURE }, "fixture $FIXTURE absente de src/test/resources/points")
        val analyses = mutableMapOf<String, PointAnalysis>()
        for (file in files) {
            val wav = Wav.read(file.readBytes())
            val (plan, playStart) = SweepPlan.fromComment(wav.comment) ?: (SweepPlan() to 0)
            val a = PointAnalyzer(plan).analyse(wav.samples, playStart)
            println("${file.name} (${wav.samples.size} échantillons) : ${a.summary()}")
            println("  RSB par fréquence (Hz:dB) : ${a.snrSummary()}")
            println("  écarts entre sweeps sur 100 Hz–5 kHz : ${diag(a)}")
            checkReal(file.name, a)
            analyses[file.name] = a
            if (a.ok) {
                val s = Smoothing.forDisplay(FrequencyResponse(a.freqs, a.levelDb))
                println("  courbe 1/6 oct : " + listOf(50.0, 100.0, 200.0, 500.0, 1_000.0, 2_000.0, 5_000.0, 10_000.0)
                    .joinToString { "${it.toInt()} Hz ${"%.1f".format(s.valueAt(it))}" })
            }
            if (file.name == FIXTURE) {
                assertTrue(a.ok, a.message)
                assertEquals(35.0, a.clockDriftPpm, 1.0)
                assertEquals(730.0, a.latencyMs, 5.0)
                val truth = FrequencyResponse(a.freqs, DoubleArray(a.freqs.size) { fixtureScenario.trueDb(a.freqs[it]) }).normalized()
                var worst = 0.0
                for (i in a.freqs.indices) if (a.freqs[i] in 40.0..16_000.0) worst = maxOf(worst, abs(a.levelDb[i] - truth.db[i]))
                assertTrue(worst < 0.5, "écart $worst dB")
            }
        }
        // Répétabilité (critère de validation du sprint 2, validé par Mathias le 19/12/2026) : deux mesures
        // successives au même point, téléphone posé sur un support et non touché, 28 s d'intervalle.
        // Courbes normalisées au 1/6 d'octave sur 100 Hz–5 kHz : rms 0,31 dB, au pire 1,05 dB à 446 Hz.
        // (135012 a été refusé pour écart entre ses deux sweeps, mais sa courbe moyenne reste proche.)
        // À titre de comparaison, deux mesures téléphone en main (135325 / 135351) : rms 1,9 dB, au pire 6,3 dB.
        val r1 = analyses["point-20261219-135012.wav"]
        val r2 = analyses["point-20261219-135040.wav"]
        if (r1 != null && r2 != null) {
            val s1 = Smoothing.forDisplay(FrequencyResponse(r1.freqs, r1.levelDb)).normalized()
            val s2 = Smoothing.forDisplay(FrequencyResponse(r2.freqs, r2.levelDb)).normalized()
            var worst = 0.0
            var sq = 0.0
            var n = 0
            for (i in r1.freqs.indices) if (r1.freqs[i] in 100.0..5_000.0) {
                val d = abs(s1.db[i] - s2.db[i])
                worst = maxOf(worst, d); sq += d * d; n++
            }
            val rms = kotlin.math.sqrt(sq / n)
            println("répétabilité sur support 135012 / 135040 : rms %.2f dB, au pire %.2f dB".format(java.util.Locale.ROOT, rms, worst))
            assertTrue(rms < 0.5, "répétabilité rms $rms dB")
            assertTrue(worst < 1.3, "répétabilité au pire $worst dB")
        }
    }

    /** Plus grand écart entre les deux premiers sweeps sur 100 Hz–5 kHz à plusieurs résolutions (journaux). */
    private fun diag(a: PointAnalysis): String {
        if (a.sweepResponses.size < 2) return "?"
        fun worst(smooth: (FrequencyResponse) -> FrequencyResponse): String {
            val (s0, s1) = a.sweepResponses.take(2).map(smooth)
            var w = 0.0
            var at = 0.0
            for (i in a.freqs.indices) if (a.freqs[i] in 100.0..5_000.0) {
                val d = abs(s0.db[i] - s1.db[i])
                if (d > w) { w = d; at = a.freqs[i] }
            }
            return "%.2f dB à %.0f Hz".format(java.util.Locale.ROOT, w, at)
        }
        return "1/6 oct ${worst { Smoothing.forDisplay(it) }}, 1/3 oct ${worst { Smoothing.fractionalOctave(it, 3.0) }}, " +
            "correction (1/12 puis 1/3) ${worst { Smoothing.forCorrection(it) }}"
    }

    /**
     * Mesures réelles (sprint 2) : Ulefone Armor X31 Pro, VOICE_RECOGNITION, Bose Solo en A2DP,
     * pièce d'habitation, sweep joué à −24 dBFS. Toutes montrent la même cadence irrégulière du lien
     * Bluetooth (≈ +2 700 ppm en moyenne entre les sweeps, aigu du second sweep ≈ 5 ms plus tôt que
     * celui du premier) ; la réponse n'en souffre pas.
     * - 184028 : capté trop bas (−36 dBFS), RSB 13 dB : à refaire.
     * - 184119, 184158, 184410 : bons (écart dans la bande corrigée ≤ 0,9 dB).
     * - 192039 (centre) et 192204 (gauche) : bons ; au 1/6 d'octave, 0,8 dB vers 5 kHz et 3,2 dB vers
     *   13 kHz (hors bande corrigée) les faisaient refuser à tort.
     * - 192130 (gauche) : refusé à juste titre. Au tiers d'octave (résolution de la correction), les
     *   deux sweeps diffèrent de 2,2 dB vers 4,8 kHz avec un RSB de 35 dB (le bruit n'explique que
     *   0,03 dB) et le bruit de fond n'a pas bougé : l'acoustique a changé entre les deux sweeps
     *   (mouvement du téléphone ou d'une personne).
     * Le verdict n'est vérifié que si l'écart est à plus de 0,15 dB de son seuil (sinon il dépend
     * des réglages fins) ; les autres seuils sont larges pour la même raison.
     */
    private fun checkReal(name: String, a: PointAnalysis) {
        val expectedOk = when (name) {
            "point-20261218-184028.wav", "point-20261218-192130.wav" -> false
            "point-20261218-184119.wav", "point-20261218-184158.wav", "point-20261218-184410.wav",
            "point-20261218-192039.wav", "point-20261218-192204.wav" -> true
            else -> return
        }
        assertTrue(a.latencyMs in 200.0..1_000.0, "$name : latence ${a.latencyMs} ms")
        assertTrue(a.clockDriftPpm in 2_000.0..3_500.0, "$name : cadence ${a.clockDriftPpm} ppm")
        assertTrue(a.warpMs.single() in -8.0..-2.0, "$name : déformation ${a.warpMs.single()} ms")
        // Verdict net seulement : à moins de 0,15 dB du seuil, il n'est pas vérifié.
        val clearCut = abs(a.sweepMismatchMarginDb) >= 0.15
        if (expectedOk) {
            assertTrue(PointProblem.LOW_SNR !in a.problems, "$name : ${a.summary()}")
            assertTrue(PointProblem.CLIPPING !in a.problems && PointProblem.GAIN_MOVED !in a.problems, "$name : ${a.summary()}")
            if (clearCut) assertTrue(a.ok, "$name : ${a.summary()}")
            assertTrue(a.snrDb > 21.0, "$name : RSB ${a.snrDb} dB")
            assertTrue(a.sweepMismatchDb < 1.2, "$name : écart ${a.sweepMismatchDb} dB")
            assertTrue(a.reliableLowHz < 60.0 && a.reliableHighHz > 16_000.0, "$name : bande fiable ${a.reliableLowHz}–${a.reliableHighHz} Hz")
            // Hors bande corrigée : jamais bloquant, même au-delà de la tolérance des aigus (192204 : 3,2 dB).
            assertTrue(a.mismatchAboveDb < 5.0, "$name : écart au-dessus de la bande corrigée ${a.mismatchAboveDb} dB")
        } else if (name == "point-20261218-184028.wav") {
            assertTrue(PointProblem.LOW_SNR in a.problems, "$name : ${a.summary()}")
            assertTrue(a.snrDb < 17.0, "$name : RSB ${a.snrDb} dB")
            assertTrue(a.sweepMismatchDb < 3.0, "$name : écart ${a.sweepMismatchDb} dB")
        } else {
            // 192130 : seul l'écart entre sweeps le fait refuser, nettement (marge ≈ +1,2 dB).
            assertTrue(PointProblem.LOW_SNR !in a.problems, "$name : ${a.summary()}")
            if (clearCut) assertEquals(listOf(PointProblem.SWEEPS_MISMATCH), a.problems, "$name : ${a.summary()}")
            assertTrue(a.sweepMismatchDb in 1.5..3.0 && a.mismatchAtHz in 3_000.0..5_000.0, "$name : ${a.summary()}")
            assertTrue(a.message.contains("immobile"), a.message)
        }
    }

    /**
     * Régénère la fixture synthétique (16 bits mono 48 kHz, < 2 Mo) :
     * JUSTESON_WRITE_FIXTURE=1 ./gradlew :dsp:test --tests '*RecordedPointTest*'
     */
    @Test
    fun ecritLaFixtureSynthetique() {
        if (System.getenv("JUSTESON_WRITE_FIXTURE") != "1") return
        val sc = fixtureScenario
        val bytes = Wav.encodePcm16Mono(sc.record(), sc.fs, sc.plan.toComment(sc.playStartIndex))
        val out = File("src/test/resources/points/$FIXTURE")
        out.parentFile.mkdirs()
        out.writeBytes(bytes)
        println("fixture écrite : ${out.absolutePath} (${bytes.size} octets)")
    }

    private companion object {
        const val FIXTURE = "point-synthetique.wav"
    }
}
