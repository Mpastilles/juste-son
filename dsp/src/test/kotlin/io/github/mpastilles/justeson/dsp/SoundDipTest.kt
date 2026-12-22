// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Narrow dips of the sound crossed by the reliable band, and not corrected (D54). */
class SoundDipTest {

    private val grid = LogGrid.create()
    private fun first(f: Double) = grid.first { it >= f }

    /** Margin of 30 dB, 10 dB below 45 Hz and in each of [dips]. */
    private fun margin(vararg dips: Pair<Double, Double>) = DoubleArray(grid.size) { i ->
        val f = grid[i]
        if (f < 45.0 || dips.any { f >= it.first && f <= it.second }) 10.0 else 30.0
    }

    private val flatNoise = DoubleArray(grid.size)

    @Test
    fun `un creux etroit du son est enjambe`() {
        val b = ReliableBand.pointBand(grid, margin(88.0 to 100.0), flatNoise, 20.0)
        assertEquals(first(45.0), b.lowHz, 0.0)
        assertEquals(1, b.gaps.size)
        assertEquals(first(88.0), b.gaps[0].first, 0.0)
        assertTrue(b.gaps[0].second <= 100.0 && b.gaps[0].second > 98.0)
    }

    @Test
    fun `un creux ou le bruit monte arrete la bande comme avant`() {
        val noise = DoubleArray(grid.size) { if (grid[it] in 88.0..100.0) 6.0 else 0.0 }
        val b = ReliableBand.pointBand(grid, margin(88.0 to 100.0), noise, 20.0)
        assertTrue(b.lowHz > 100.0 && b.lowHz < 102.0, "bande arrêtée au creux : ${b.lowHz}")
        assertTrue(b.gaps.isEmpty())
    }

    @Test
    fun `un creux de 0,4 octave est enjambe`() {
        // Widths seen on the refused real recordings (0.375 to 0.396 octave between the reliable frequencies), D65.
        val b = ReliableBand.pointBand(grid, margin(87.0 to 112.0), flatNoise, 20.0)
        assertEquals(first(45.0), b.lowHz, 0.0)
        assertEquals(1, b.gaps.size)
    }

    @Test
    fun `mesures reelles refusees pour un creux de 0,4 octave`() {
        // Recordings outside the repository (points/reel): skipped without them. Refused before D65.
        for (name in listOf("point-20261221-194947", "point-20261221-195043")) {
            val f = javaClass.getResource("/points/reel/$name.wav")?.let { File(it.toURI()) } ?: continue
            val wav = Wav.read(f.readBytes())
            val (plan, start) = SweepPlan.fromComment(wav.comment)!!
            val a = PointAnalyzer(plan).analyse(wav.samples, start)
            assertTrue(a.ok && a.reliableGapsHz.isNotEmpty(), "$name : ${a.summary()}")
        }
    }

    @Test
    fun `un creux trop large ou sans bruit connu arrete la bande`() {
        // 80–110 Hz: about 0.46 octave between the reliable frequencies on each side.
        val wide = ReliableBand.pointBand(grid, margin(80.0 to 110.0), flatNoise, 20.0)
        assertTrue(wide.lowHz > 110.0 && wide.gaps.isEmpty())
        val unknown = ReliableBand.pointBand(grid, margin(88.0 to 100.0), null, 20.0)
        assertTrue(unknown.lowHz > 100.0 && unknown.gaps.isEmpty())
    }

    @Test
    fun `au plus deux creux enjambes de chaque cote`() {
        val b = ReliableBand.pointBand(grid, margin(300.0 to 330.0, 150.0 to 165.0, 70.0 to 76.0), flatNoise, 20.0)
        assertEquals(2, b.gaps.size)
        assertTrue(b.lowHz > 76.0 && b.lowHz < 79.0, "arrêtée au 3e creux : ${b.lowHz}")
    }

    @Test
    fun `1 kHz peu fiable donne une bande inconnue`() {
        val b = ReliableBand.pointBand(grid, DoubleArray(grid.size) { 10.0 }, flatNoise, 20.0)
        assertTrue(b.lowHz.isNaN() && b.highHz.isNaN() && b.gaps.isEmpty())
    }

    @Test
    fun `les creux des points sont reunis et limites a la bande retenue`() {
        val r = ReliableBand.intersect(
            40.0, 5_000.0, listOf(45.0 to 5_000.0, 47.0 to 5_000.0),
            gaps = listOf(88.0 to 100.0, 95.0 to 110.0, 30.0 to 44.0, 4_000.0 to 4_400.0),
        )
        assertEquals(listOf(88.0 to 110.0, 4_000.0 to 4_400.0), r.gaps)
        val c = ReliableBand.apply(EqDesignConfig.uncalibratedInternalMic(), r)
        assertEquals(r.gaps, c.excludedHz)
        assertEquals(47.0, c.correctionLowHz, 0.0)
        // A gap alone, base band not restricted: the gaps still reach the EQ.
        val free = ReliableBand.intersect(40.0, 5_000.0, listOf(40.0 to 5_000.0), gaps = listOf(88.0 to 100.0))
        assertEquals(listOf(88.0 to 100.0), ReliableBand.apply(EqDesignConfig.uncalibratedInternalMic(), free).excludedHz)
    }

    @Test
    fun `l'egaliseur reste a plat dans un creux et corrige autour`() {
        // Peak of +6 dB at 60 Hz, cancellation of −15 dB at 95 Hz.
        val measured = FrequencyResponse(grid, DoubleArray(grid.size) { i ->
            val f = grid[i]
            6.0 * gauss(f, 60.0, 0.15) - 15.0 * gauss(f, 95.0, 0.06)
        })
        val flat = FrequencyResponse(grid, DoubleArray(grid.size))
        val config = EqDesignConfig.uncalibratedInternalMic().copy(
            correctionLowHz = 45.0, detectLowCutoff = false, excludedHz = listOf(85.0 to 106.0),
        )
        val d = EqDesigner(config).design(measured, flat)
        val response = d.profile.filtersResponseDb(grid)
        val inDip = grid.indices.filter { grid[it] in 85.0..106.0 }
        assertTrue(inDip.all { response[it] < 1.0 }, "aucune remontée dans le creux : ${inDip.maxOf { response[it] }} dB")
        assertTrue(d.profile.filters.none { it.type == FilterType.PEAKING && it.freqHz in 85.0..106.0 })
        val at60 = response[grid.indices.minByOrNull { abs(grid[it] - 60.0) }!!]
        assertTrue(at60 < -3.0, "le pic de 60 Hz reste corrigé : $at60 dB")
    }

    private fun gauss(f: Double, f0: Double, octaves: Double): Double {
        val x = kotlin.math.log2(f / f0) / octaves
        return kotlin.math.exp(-x * x)
    }

    @Test
    fun `mesure reelle du 21-12 point Derriere`() {
        // Recording outside the repository (points/reel): skipped without it. Cancellation near 95 Hz at this seat.
        val f = javaClass.getResource("/points/reel/point-20261221-195238.wav")?.let { File(it.toURI()) } ?: return
        val wav = Wav.read(f.readBytes())
        val (plan, start) = SweepPlan.fromComment(wav.comment)!!
        val a = PointAnalyzer(plan).analyse(wav.samples, start)
        println("point Derrière : ${a.summary()}")
        assertTrue(a.ok)
        assertTrue(a.reliableLowHz < 60.0 && a.reliableGapsHz.isNotEmpty(), "creux enjambé : ${a.reliableLowHz} ${a.reliableGapsHz}")
    }

    @Test
    fun `seance reelle du 21-12 bande de la piece`() {
        // Accepted points of the session (points/reel, outside the repository): skipped without them.
        val dir = javaClass.getResource("/points/reel")?.let { File(it.toURI()) } ?: return
        val analyses = dir.listFiles { f -> f.name.startsWith("point-20261221") }.orEmpty().sortedBy { it.name }.map { f ->
            val wav = Wav.read(f.readBytes())
            val (plan, start) = SweepPlan.fromComment(wav.comment)!!
            PointAnalyzer(plan).analyse(wav.samples, start)
        }.filter { it.ok }
        if (analyses.isEmpty()) return
        val base = EqDesignConfig.uncalibratedInternalMic()
        val band = ReliableBand.intersect(
            base.correctionLowHz, base.correctionHighHz, analyses.map { it.reliableLowHz to it.reliableHighHz },
            gaps = analyses.flatMap { it.reliableGapsHz },
        )
        val r = RoomAnalysis.analyse(analyses.map { FrequencyResponse(it.freqs, it.levelDb) }, List(analyses.size) { 1.0 },
            TargetCurve.ROOM, ReliableBand.apply(base, band))
        val filters = r.profile.filters.joinToString { "${it.type} ${it.freqHz.toInt()} Hz ${"%.1f".format(it.gainDb)} dB" }
        println("séance 21/12 : ${analyses.size} points, bande ${band.lowHz.toInt()}–${band.highHz.toInt()} Hz, creux ${band.gaps}, " +
            "coupure ${r.design.lowCutoffHz}, corrigé ${r.design.evalLowHz.toInt()} Hz ; filtres : $filters")
        assertTrue(band.lowHz < 60.0 && band.gaps.isNotEmpty())
        // Nothing raised in the dips.
        val response = r.profile.filtersResponseDb(r.freqs)
        for ((a, b) in band.gaps) assertTrue(r.freqs.indices.filter { r.freqs[it] in a..b }.all { response[it] < 1.0 })
    }
}
