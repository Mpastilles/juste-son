// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Fichier de balayage studio et analyse d'un enregistrement sans liaison (sprint 8). */
class StudioAnalyzerTest {
    private val plan = StudioPlan()
    private val fs = plan.sampleRate

    @Test
    fun fichierWavStereo24BitsConformeAuPlan() {
        val bytes = StudioSweepFile.encode(plan)
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
        assertEquals(bytes.size - 8, b.getInt(4))
        assertEquals("WAVE", String(bytes, 8, 4, Charsets.US_ASCII))
        assertEquals(1, b.getShort(20).toInt()) // PCM
        assertEquals(2, b.getShort(22).toInt()) // stéréo
        assertEquals(48_000, b.getInt(24))
        assertEquals(24, b.getShort(34).toInt())
        assertTrue(plan.durationS < 60.0, "durée ${plan.durationS} s")
        println("fichier studio : ${plan.durationS} s, ${bytes.size} octets")
        // Données : relues trame par trame, identiques au plan (quantification 24 bits près).
        var p = 12
        var data = -1
        while (p + 8 <= bytes.size) {
            val id = String(bytes, p, 4, Charsets.US_ASCII)
            val size = b.getInt(p + 4)
            if (id == "data") { data = p + 8; assertEquals(plan.totalLength * 6, size); break }
            p += 8 + size + (size and 1)
        }
        assertTrue(data > 0)
        fun s24(o: Int): Double {
            val v = (bytes[o].toInt() and 0xFF) or ((bytes[o + 1].toInt() and 0xFF) shl 8) or (bytes[o + 2].toInt() shl 16)
            return v / 8_388_607.0
        }
        val (l, r) = plan.channels()
        var peak = 0.0
        for (i in 0 until plan.totalLength step 7) {
            assertEquals(l[i], s24(data + i * 6), 2e-7)
            assertEquals(r[i], s24(data + i * 6 + 3), 2e-7)
            peak = maxOf(peak, abs(l[i]), abs(r[i]))
        }
        assertEquals(-12.0, 20 * log10(peak), 0.1)
        // Un canal à la fois pendant les balayages : la droite est muette pendant ceux de gauche, et inversement.
        for (k in 0..1) {
            val a = plan.sweepStart(0, k)
            val c = plan.sweepStart(1, k)
            assertTrue((a until a + plan.sweepLength).all { r[it] == 0.0 })
            assertTrue((c until c + plan.sweepLength).all { l[it] == 0.0 })
        }
    }

    @Test
    fun repereDetecteSansFausseAlerte() {
        val det = StudioMarkerDetector(plan)
        val rnd = kotlin.random.Random(3)
        val noise = DoubleArray(det.windowLength) { 1e-3 * PointScenario.gaussian(rnd) }
        assertNull(det.scan(noise, 0), "bruit seul")
        // Un balayage de mesure (montant) n'est pas pris pour le repère.
        val sweep = plan.sweep.generate()
        val withSweep = noise.copyOf()
        for (i in 0 until minOf(sweep.size, withSweep.size - 1000)) withSweep[i + 1000] += 0.3 * sweep[i]
        val fake = det.scan(withSweep, 0)
        println("balayage montant seul : ${fake?.prominenceDb}")
        assertNull(fake, "balayage montant pris pour le repère")
        // Le repère faible (RSB large bande ≈ 10 dB, bien moins que ce que demande la mesure) est trouvé à sa place.
        val marker = plan.markerSamples()
        val x = noise.copyOf()
        for (i in marker.indices) x[20_000 + i] += 0.02 * marker[i]
        val hit = assertNotNull(det.scan(x, 0))
        println("repère faible : ${hit.prominenceDb} dB à ${hit.index}")
        assertTrue(abs(hit.index - 20_000) <= 2, "index ${hit.index}")
    }

    private fun maxError(a: PointAnalysis, sp: SimSpeaker, lo: Double = 40.0, hi: Double = 5_000.0): Pair<Double, Double> {
        val truth = FrequencyResponse(a.freqs, DoubleArray(a.freqs.size) { sp.trueDb(a.freqs[it], fs) }).normalized()
        var worst = 0.0
        var at = 0.0
        for (i in a.freqs.indices) {
            if (a.freqs[i] < lo || a.freqs[i] > hi) continue
            val d = abs(a.levelDb[i] - truth.db[i])
            if (d > worst) { worst = d; at = a.freqs[i] }
        }
        return worst to at
    }

    private fun run(sc: StudioScenario): StudioPointAnalysis {
        val rec = sc.record()
        val hit = assertNotNull(sc.detectLikeTheApp(rec), "repère non trouvé")
        return StudioAnalyzer(sc.plan).analyse(rec, hit.index)
    }

    /**
     * Critère du sprint : fichier joué avec un délai inconnu, horloge du PC décalée de 0, ±50, ±100 ppm, enceintes
     * différentes (réponse, niveau, distance, échos), bruit : réponses à moins de 0,5 dB sur 40 Hz–5 kHz, délai D − G
     * à ±0,1 ms, niveau G − D retrouvé.
     */
    @Test
    fun chaineCompleteAvecDeriveDHorloge() {
        for (ppm in listOf(0.0, 50.0, -50.0, 100.0, -100.0)) {
            val sc = StudioScenario(driftPpm = ppm, listenBeforeS = 2.5 + abs(ppm) / 100.0)
            val a = run(sc)
            println("dérive $ppm ppm : ${a.summary()}")
            assertTrue(a.ok, "points refusés : ${a.issues} G=${a.left?.problems} D=${a.right?.problems}")
            assertTrue(a.endMarkerFound && a.driftFromMarkers)
            assertEquals(ppm, a.driftPpm, 0.2)
            val (el, atl) = maxError(a.left!!, sc.left)
            val (er, atr) = maxError(a.right!!, sc.right)
            println("  erreur G $el dB à $atl Hz, D $er dB à $atr Hz, délai ${a.delayMs} ms, niveau ${a.levelDiffDb} dB")
            assertTrue(el < 0.5, "gauche : $el dB à $atl Hz")
            assertTrue(er < 0.5, "droite : $er dB à $atr Hz")
            assertEquals(0.35, a.delayMs, 0.1)
            assertFalse(a.polarityInverted)
            // Niveau : les deux réponses diffèrent aussi par leurs creux et bosses (900 Hz commun) : ≈ 1 dB attendu.
            val trueDiff = FrequencyResponse(a.left!!.freqs, DoubleArray(a.left!!.freqs.size) { sc.left.trueDb(a.left!!.freqs[it], fs) }).meanDb(500.0, 2_000.0) -
                FrequencyResponse(a.left!!.freqs, DoubleArray(a.left!!.freqs.size) { sc.right.trueDb(a.left!!.freqs[it], fs) }).meanDb(500.0, 2_000.0)
            assertEquals(trueDiff, a.levelDiffDb, 0.2)
        }
    }

    @Test
    fun delaiNegatifEtGrandEcart() {
        // Gauche plus loin de 12 cm (0,35 ms) puis droite plus loin de 34 cm (1 ms).
        for (extra in listOf(-0.00035, 0.001)) {
            val sc = StudioScenario(
                driftPpm = 37.0,
                right = StudioScenario.defaultRight(fs).let { SimSpeaker(it.system, it.echoes, it.gain, 0.005 + extra) },
            )
            val a = run(sc)
            println("écart ${extra * 1000} ms : délai mesuré ${a.delayMs} ms")
            assertTrue(a.ok)
            assertEquals(extra * 1000, a.delayMs, 0.1)
        }
    }

    @Test
    fun polariteInverseeDetectee() {
        val r = StudioScenario.defaultRight(fs)
        val sc = StudioScenario(driftPpm = -20.0, right = SimSpeaker(r.system, r.echoes, r.gain, r.delayS, inverted = true))
        val a = run(sc)
        println("polarité : ${a.summary()}")
        assertTrue(a.polarityInverted, "polarité inversée non vue (c = ${a.polarityCorrelation})")
        assertEquals(0.35, a.delayMs, 0.1)
    }

    @Test
    fun canalMuetEtLectureInterrompue() {
        val r = StudioScenario.defaultRight(fs)
        val muet = run(StudioScenario(right = SimSpeaker(r.system, r.echoes, 1e-6, r.delayS)))
        println("droite muette : ${muet.issues}")
        assertEquals(listOf(StudioIssue.RIGHT_SILENT), muet.issues)
        assertFalse(muet.ok)

        val coupe = StudioScenario(stopAtS = plan.rightStart.toDouble() / fs + 2.0)
        val i = run(coupe)
        println("lecture interrompue : ${i.issues}")
        assertTrue(StudioIssue.INTERRUPTED in i.issues)
        assertFalse(i.endMarkerFound)
    }

    @Test
    fun rienDetecteSansFichier() {
        val sc = StudioScenario(left = SimSpeaker(emptyList(), emptyList(), 1e-9, 0.0), right = SimSpeaker(emptyList(), emptyList(), 1e-9, 0.0))
        assertNull(sc.detectLikeTheApp(sc.record()))
    }

    @Test
    fun forteReverberationEtBruit() {
        // Pièce plus réverbérante (échos jusqu'à 40 ms) et bruit de ventilateur de PC plus fort.
        val l = StudioScenario.defaultLeft(fs)
        val r = StudioScenario.defaultRight(fs)
        val echoes = listOf(0.0019 to 0.35, 0.0073 to -0.2, 0.017 to 0.25, 0.031 to -0.18, 0.043 to 0.12)
        val sc = StudioScenario(
            driftPpm = 80.0,
            left = SimSpeaker(l.system, echoes, l.gain, l.delayS),
            right = SimSpeaker(r.system, echoes.map { (d, g) -> d * 1.13 to g }, r.gain, r.delayS),
            whiteNoiseRms = 1.5e-4, rumbleRms = 1e-3,
        )
        val a = run(sc)
        println("réverbération : ${a.summary()}")
        assertTrue(a.ok, "${a.left?.message} ${a.right?.message}")
        assertTrue(maxError(a.left!!, sc.left).first < 0.5)
        assertTrue(maxError(a.right!!, sc.right).first < 0.5)
        assertEquals(0.35, a.delayMs, 0.1)
    }
}
