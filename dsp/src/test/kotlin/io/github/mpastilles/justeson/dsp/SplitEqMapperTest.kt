// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** D82: correction for phones that keep a 10 ms block at most. */
class SplitEqMapperTest {
    private val rate = 48_000
    private val fft = DynamicsProcessingMapper.fftSizeAt(rate, 10f)
    private val split = SplitEqMapper(rate, fft, classic = true)
    private fun pk(f: Double, g: Double, q: Double) = EqFilter(FilterType.PEAKING, f, g, q)

    /** Cuts of a room: narrow and wide ones in the bass, and some above. */
    private val room = EqProfile(
        0.0,
        listOf(pk(62.0, -6.0, 9.0), pk(86.0, -10.0, 8.0), pk(150.0, -6.0, 1.5), pk(230.0, -7.0, 3.0), pk(900.0, 2.0, 1.5), pk(2_500.0, -3.0, 1.5)),
    )

    /** Rms deviation from the profile, level offset removed. */
    private fun error(m: AndroidEqMapper, p: EqProfile, lo: Double, hi: Double): Double {
        val f = LogGrid.create(lo, hi, 24)
        val d = m.realizedDb(m.map(p), f).zip(p.filtersResponseDb(f)) { a, b -> a - b }
        val mean = d.average()
        return sqrt(d.sumOf { (it - mean).pow(2) } / d.size)
    }

    /** Everything that is not the tone itself at the output, relative to the tone at the input (dB). */
    private fun falseTonesDb(s: DpEqSettings, f: Double): Double {
        val w = 2 * PI * f / rate
        val y = DpSimulator(rate, fft, s).process(DoubleArray(120 * fft) { cos(w * it) })
        val span = 20 * fft until 100 * fft
        var cc = 0.0; var ss = 0.0; var cs = 0.0; var yc = 0.0; var ys = 0.0
        for (t in span) { val c = cos(w * t); val q = sin(w * t); cc += c * c; ss += q * q; cs += c * q; yc += y[t] * c; ys += y[t] * q }
        val det = cc * ss - cs * cs
        val a = (yc * ss - ys * cs) / det
        val b = (ys * cc - yc * cs) / det
        return 10 * log10(max(span.sumOf { t -> (y[t] - a * cos(w * t) - b * sin(w * t)).pow(2) } / span.count() / 0.5, 1e-15))
    }

    /**
     * Not compared with the short block alone, which can come closer on steady tones when the cuts of the bass are wide:
     * it is ruled out by its false tones ([pasDeFauxSonsDansLeGrave]), not by its accuracy.
     */
    @Test fun nettementMieuxQueSansCorrection() {
        val none = room.withIntensity(0.0)
        val flat = split.map(none)
        assertTrue(flat.classicDb.all { it == 0 } && flat.bands.all { abs(it.gainDb) < 0.01 }, "profil neutre : $flat")
        val f = LogGrid.create(40.0, 5_000.0, 24)
        val want = room.filtersResponseDb(f).let { r -> val m = r.average(); sqrt(r.sumOf { (it - m).pow(2) } / r.size) }
        val got = error(split, room, 40.0, 5_000.0)
        assertTrue(got < 0.8 * want, "sans correction $want dB, partagée $got dB")
    }

    @Test fun precisAuDessusDeLOctaveDeTransition() = assertTrue(error(split, room, 900.0, 5_000.0) < 0.3)

    /** The reason of the split: a 10 ms block with different gains in the bass makes tones that are heard. */
    @Test fun pasDeFauxSonsDansLeGrave() {
        val s = split.map(room)
        val short = DynamicsProcessingMapper(rate, fft).map(room)
        for (f in doubleArrayOf(30.0, 60.0, 120.0, 200.0, 300.0, 420.0, 600.0)) {
            val d = falseTonesDb(s, f)
            assertTrue(d < -50.0, "$f Hz : $d dB")
        }
        assertTrue(doubleArrayOf(30.0, 60.0, 120.0, 200.0).maxOf { falseTonesDb(short, it) } > -45.0)
    }

    /** A boost of the classic equalizer makes Android lower the whole volume. */
    @Test fun lEgaliseurClassiqueNeFaitQueBaisser() {
        for (p in listOf(room, EqProfile(0.0, listOf(pk(60.0, 8.0, 1.0))), EqProfile(0.0, listOf(pk(200.0, -30.0, 0.7))))) {
            val s = split.map(p)
            assertEquals(5, s.classicDb.size)
            assertTrue(s.classicDb.all { it in ClassicEq.MIN_DB..0 }, "$s")
            assertEquals(32, s.bands.size)
            assertTrue(s.bands.zipWithNext().all { (a, b) -> a.cutoffHz < b.cutoffHz })
            assertTrue(s.bands.first().cutoffHz in 380f..440f, "une seule bande dans le grave : ${s.bands.first()}")
            assertTrue(split.realizedDb(s, LogGrid.create(20.0, 20_000.0, 200)).max() <= 0.01, "écrêtage : $s")
        }
    }

    @Test fun sansEgaliseurClassique() {
        val s = SplitEqMapper(rate, fft, classic = false).map(room)
        assertTrue(s.classicDb.isEmpty())
        assertTrue(s.bands.first().gainDb < 0f)
    }

    @Test fun autresFrequencesDEchantillonnage() {
        for (r in intArrayOf(44_100, 88_200, 96_000, 192_000)) {
            val m = SplitEqMapper(r, DynamicsProcessingMapper.fftSizeAt(r, 10f), classic = true)
            val s = m.map(room)
            assertEquals(r / 2f, s.bands.last().cutoffHz)
            assertTrue(error(m, room, 900.0, 5_000.0) < 0.4, "$r Hz")
        }
    }

    /** The peaking filter against the very formulas of LVEQNB_CalcCoef: 1 + G × bandpass, narrowed by D. */
    @Test fun modeleConformeAuCodeAosp() {
        for (band in 0..1) for (db in intArrayOf(-1, -6, -15)) for (f in doubleArrayOf(30.0, 60.0, 150.0, 230.0, 600.0)) {
            val t0 = 2 * PI * ClassicEq.CENTRES_HZ[band] / rate
            val g = 10.0.pow(db / 20.0) - 1
            val d = 1 / (1 + g)
            val b2 = -(2 * 0.96 - d * t0) / (2 * 0.96 + d * t0)
            val b1 = (1 - b2) * cos(t0)
            val a0 = (1 + b2) / 2
            val w = 2 * PI * f / rate
            // Bandpass a0 (1 − z⁻²) / (1 − b1 z⁻¹ − b2 z⁻²), plus the direct sound.
            val dr = 1 - b1 * cos(w) - b2 * cos(2 * w); val di = b1 * sin(w) + b2 * sin(2 * w)
            val nr = dr + g * a0 * (1 - cos(2 * w)); val ni = di + g * a0 * sin(2 * w)
            val aosp = 20 * log10(hypot(nr, ni) / hypot(dr, di))
            assertEquals(aosp, ClassicEq.bandDb(band, db, f, rate), 0.05, "bande $band, $db dB, $f Hz")
        }
    }
}
