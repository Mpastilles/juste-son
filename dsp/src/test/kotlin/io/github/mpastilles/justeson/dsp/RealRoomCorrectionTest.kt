// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * First complete real measurement (sprint 3, 19/12/2026): Bose Solo, living room, phone on a stand,
 * 7 points in room mode, all accepted. Replayed end to end as in the app
 * (PointAnalyzer → RoomAnalysis, room target, DefaultRoomAnalyzer settings).
 */
class RealRoomCorrectionTest {

    /** Order of MeasurePlan (7 points, room): Centre (main seat, weight 2) then the others. */
    private val files = listOf(
        "point-20261219-150614.wav" to 2.0, // centre
        "point-20261219-150658.wav" to 1.0, // left
        "point-20261219-150733.wav" to 1.0, // right
        "point-20261219-150812.wav" to 1.0, // front
        "point-20261219-150844.wav" to 1.0, // back
        "point-20261219-150952.wav" to 1.0, // higher
        "point-20261219-151031.wav" to 1.0, // lower
    )

    private fun f1(v: Double) = String.format(Locale.ROOT, "%.1f", v)

    @Test
    fun mesureReelleBoseSoloSeptPoints() {
        // Recordings made at Mathias's home: outside the public repository (privacy), present only on his PC.
        val found = javaClass.getResource("/points/reel")?.let { File(it.toURI()) }
        org.junit.jupiter.api.Assumptions.assumeTrue(
            found != null && files.all { File(found, it.first).isFile },
            "enregistrements réels absents (hors du dépôt) : test ignoré",
        )
        val dir = found!!
        val points = files.map { (name, _) ->
            val wav = Wav.read(File(dir, name).readBytes())
            val (plan, start) = SweepPlan.fromComment(wav.comment) ?: (SweepPlan() to 0)
            val a = PointAnalyzer(plan).analyse(wav.samples, start)
            assertTrue(a.ok, "$name : ${a.summary()}")
            FrequencyResponse(a.freqs, a.levelDb)
        }
        // App settings (DefaultRoomAnalyzer): uncalibrated built-in microphone, 40 Hz–5 kHz.
        val r = RoomAnalysis.analyse(points, files.map { it.second }, TargetCurve.ROOM)
        val d = r.design
        val p = d.profile
        val freqs = r.freqs
        println("coupure basse : ${f1(d.lowCutoffHz ?: 0.0)} Hz, bande utile ${f1(d.evalLowHz)}–${f1(d.evalHighHz)} Hz")
        println("rms ${f1(d.rmsErrorBeforeDb)} → ${f1(d.rmsErrorAfterDb)} dB")
        print(p.toEqualizerApo())
        println("f : moyenne 1/6 | calcul | cible | correction | prévu")
        for (f in listOf(20.0, 30.0, 40.0, 45.0, 50.0, 60.0, 80.0, 100.0, 130.0, 150.0, 165.0, 175.0, 190.0, 220.0, 300.0, 500.0, 1_000.0, 2_000.0, 5_000.0)) {
            val i = freqs.indexOfFirst { it >= f }
            println("${f.toInt()} Hz : ${f1(r.averageDb[i])} | ${f1(r.averageForCorrectionDb[i])} | ${f1(r.targetDb[i])} | ${f1(r.correctionDb[i])} | ${f1(r.predictedDb[i])}")
        }
        // Floor: deviation that would remain if the aimed correction (after the rules) were reached.
        val idx = freqs.indices.filter { freqs[it] in d.evalLowHz..d.evalHighHz && d.weights[it] >= 1.0 }
        val res = idx.map { r.targetDb[it] - r.averageForCorrectionDb[it] - d.desiredDb[it] }
        val floor = res.average().let { m -> sqrt(res.sumOf { (it - m) * (it - m) } / res.size) }
        println("plancher : ${f1(floor)} dB")

        // Speaker cutoff ≈ 50 Hz (−10 dB below the 500 Hz–2 kHz reference).
        val cutoff = assertNotNull(d.lowCutoffHz)
        assertTrue(cutoff in 45.0..55.0, "coupure $cutoff")
        // 1. Error evaluated on the useful band [cutoff, 5 kHz] and clearly reduced. Old calculation:
        //    7.9 → 6.4 dB, dominated by 40–50 Hz (up to 40 dB of deviation below the cutoff, uncorrectable).
        assertEquals(cutoff, d.evalLowHz, 1e-9)
        assertEquals(5_000.0, d.evalHighHz, 1e-9)
        assertTrue(d.rmsErrorBeforeDb in 4.0..6.0, "rms avant ${d.rmsErrorBeforeDb}")
        assertTrue(d.rmsErrorAfterDb < 0.6 * d.rmsErrorBeforeDb && d.rmsErrorAfterDb < 3.0, "rms ${d.rmsErrorBeforeDb} → ${d.rmsErrorAfterDb}")
        assertTrue(d.rmsErrorAfterDb < floor + 1.0, "rms après ${d.rmsErrorAfterDb}, plancher $floor")
        // 2. No boost below the cutoff (filters alone, without the preamp), nor a rising low shelf.
        for (f in freqs) if (f <= cutoff) {
            val g = p.filtersResponseDb(f)
            assertTrue(g <= 0.05, "amplification de ${f1(g)} dB à ${f1(f)} Hz, sous la coupure")
        }
        assertTrue(p.filters.none { it.type == FilterType.LOW_SHELF && it.gainDb > 0 })
        // 3. No narrow or strong boost, no filters fighting each other, no duplicates.
        val config = r.config
        for (f in p.filters) {
            assertTrue(f.gainDb in config.maxCutDb..config.maxBoostDb, "$f")
            if (f.type == FilterType.PEAKING && f.gainDb > 0) {
                assertTrue(f.q <= config.maxBoostQ + 1e-9, "amplification étroite : $f")
                assertTrue(f.freqHz >= 2 * cutoff, "amplification près de la coupure : $f")
            }
        }
        for (a in p.filters) for (b in p.filters) {
            if (a === b) continue
            val octaves = abs(log2(a.freqHz / b.freqHz))
            if (a.gainDb * b.gainDb < 0) assertTrue(octaves > 0.5, "filtres opposés trop proches : $a / $b")
            else if (a.type == b.type) assertTrue(octaves > 1.0 / 24, "filtres en double : $a / $b")
        }
        assertTrue(p.filters.count { it.type == FilterType.PEAKING } <= 10)
        assertTrue(p.filters.count { it.type != FilterType.PEAKING } <= 2)
        // The modes measured around 130–150 and 175–200 Hz (+12 to +14 dB) are cut.
        for (f in listOf(132.0, 145.0, 178.0, 198.0)) assertTrue(p.filtersResponseDb(f) < -6.0, "à $f Hz : ${p.filtersResponseDb(f)}")
        // Moderate overall boost, consistent preamp.
        val maxGain = p.filtersResponseDb(freqs).max()
        assertTrue(maxGain <= 3.0, "boost maximal $maxGain dB")
        assertTrue(p.preampDb <= -maxGain + 1e-9 && p.preampDb >= -maxGain - 0.1, "max $maxGain, préampli ${p.preampDb}")

        // DynamicsProcessing translation (44.1 kHz, as on the Bose over A2DP) still accurate.
        val mapper = DynamicsProcessingMapper(sampleRate = 44_100)
        val s = mapper.map(p)
        val fit = mapper.fitErrorDb(p, s)
        println("DynamicsProcessing 44,1 kHz : erreur ${String.format(Locale.ROOT, "%.2f", fit)} dB, gain d'entrée ${s.inputGainDb} dB")
        assertTrue(fit < 0.5, "erreur DynamicsProcessing $fit dB")
    }
}
