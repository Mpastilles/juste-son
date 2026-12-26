// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DynamicsProcessingMapperTest {
    private val mapper = DynamicsProcessingMapper()
    private val grid = LogGrid.create()
    private fun pk(f: Double, g: Double, q: Double) = EqFilter(FilterType.PEAKING, f, g, q)

    /** Profile actually computed by [EqDesigner] for a simulated room (narrow modes in the bass). */
    private val roomProfile: EqProfile by lazy {
        val speaker = listOf(
            pk(45.0, 9.0, 6.0), pk(58.0, -8.0, 9.0), pk(87.0, 7.0, 8.0), pk(130.0, 5.0, 5.0),
            pk(190.0, -6.0, 7.0), pk(260.0, 4.0, 4.0), pk(900.0, 3.0, 1.0), pk(3_000.0, -3.0, 1.0),
        )
        val measured = FrequencyResponse(grid, DoubleArray(grid.size) { i -> speaker.sumOf { it.magnitudeDb(grid[i], 48_000) } })
        EqDesigner(EqDesignConfig.uncalibratedInternalMic()).design(measured, TargetCurves.room(grid)).profile
    }

    private fun assertWellFormed(s: DpEqSettings) {
        assertEquals(mapper.bandCount, s.bands.size, "nombre de bandes fixe (mise à jour en place)")
        assertTrue(s.bands.zipWithNext().all { (a, b) -> a.cutoffHz < b.cutoffHz }, "coupures croissantes")
        assertEquals(24_000f, s.bands.last().cutoffHz, "la dernière bande doit aller jusqu'à fs/2")
        assertTrue(s.inputGainDb <= 0f)
        assertTrue(s.bands.all { it.gainDb.isFinite() } && s.inputGainDb.isFinite())
    }

    /** Maximum of the realized response (input gain included), on a very fine grid. */
    private fun realizedMax(s: DpEqSettings): Double {
        val fine = LogGrid.create(20.0, 20_000.0, 400)
        return mapper.realizedDb(s, fine).max()
    }

    @Test fun modeleConformeALaSimulationDuTraitementAosp() {
        val s = mapper.map(roomProfile)
        val sim = DpSimulator(48_000, mapper.fftSize, s)
        for (f in doubleArrayOf(41.0, 45.0, 58.0, 87.0, 130.0, 260.0, 1_000.0, 4_000.0)) {
            val model = mapper.realizedDb(s, doubleArrayOf(f))[0]
            val measured = sim.sineGainDb(f)
            assertTrue(abs(model - measured) < 0.05, "à $f Hz : modèle $model dB, simulation $measured dB")
        }
    }

    @Test fun erreurDeModeleSousUnDemiDecibelPourUnProfilDePiece() {
        val s = mapper.map(roomProfile)
        assertWellFormed(s)
        val err = mapper.fitErrorDb(roomProfile, s)
        assertTrue(err < 0.5, "erreur rms 40 Hz–5 kHz : $err dB")
        // 0.1 with 64 bands; 32 since D79 (0.17 here): fewer steps above 300 Hz, the bass is unchanged.
        assertTrue(mapper.fitErrorDb(roomProfile, s, 300.0, 5_000.0) < 0.2)
    }

    @Test fun margeAntiEcretage() {
        val boost = EqProfile(0.0, listOf(pk(120.0, 6.0, 2.0), pk(2_000.0, 4.0, 1.0)))
        val s = mapper.map(boost)
        assertWellFormed(s)
        assertTrue(s.inputGainDb <= -5.9f, "gain d'entrée ${s.inputGainDb}")
        assertTrue(realizedMax(s) <= 0.0 + 1e-6, "la réponse réalisée dépasse 0 dB : ${realizedMax(s)}")
        assertTrue(realizedMax(mapper.map(roomProfile)) <= 1e-6)
    }

    @Test fun intensiteZeroMoitieEtPleine() {
        val zero = mapper.map(roomProfile, 0.0)
        assertWellFormed(zero)
        assertTrue(zero.bands.all { it.gainDb == 0f } && zero.inputGainDb == 0f)

        val half = mapper.map(roomProfile, 0.5)
        assertWellFormed(half)
        val halfProfile = roomProfile.withIntensity(0.5)
        assertTrue(mapper.fitErrorDb(halfProfile, half) < 0.3)
        assertTrue(half.inputGainDb >= roomProfile.preampDb.toFloat() * 0.5f - 0.6f)
        assertTrue(half.inputGainDb <= halfProfile.preampDb.toFloat())

        val full = mapper.map(roomProfile, 1.0)
        assertEquals(mapper.map(roomProfile), full)
        // The correction at 50 % is halfway (in dB) to the full correction.
        val f = doubleArrayOf(87.0, 900.0)
        val rFull = mapper.realizedDb(full.copy(inputGainDb = 0f), f)
        val rHalf = mapper.realizedDb(half.copy(inputGainDb = 0f), f)
        for (i in f.indices) assertTrue(abs(rHalf[i] - rFull[i] / 2) < 0.6, "à ${f[i]} Hz : ${rHalf[i]} contre ${rFull[i]}")
    }

    @Test fun profilVideDonneDesReglagesNeutres() {
        val s = mapper.map(EqProfile(0.0, emptyList()))
        assertWellFormed(s)
        assertTrue(s.bands.all { it.gainDb == 0f } && s.inputGainDb == 0f)
        val r = mapper.realizedDb(s, grid)
        assertTrue(r.all { abs(it) < 1e-6 })
    }

    @Test fun filtresExtremesPlusOuMoinsDouzeDecibels() {
        val extreme = EqProfile(-12.0, listOf(pk(40.0, 12.0, 10.0), pk(55.0, -12.0, 10.0), pk(80.0, 12.0, 10.0), pk(3_000.0, -12.0, 10.0)))
        val s = mapper.map(extreme)
        assertWellFormed(s)
        assertTrue(realizedMax(s) <= 1e-6)
        // In the bass, the resolution (5.9 Hz per bin) limits the precision; above, almost exact
        // (0.1 dB with 64 bands, 0.12 with the 32 of D79).
        assertTrue(mapper.fitErrorDb(extreme, s) < 1.0)
        assertTrue(mapper.fitErrorDb(extreme, s, 300.0, 5_000.0) < 0.2)
    }

    /** D79: a phone seen in the field keeps no more than 32 bands. */
    @Test fun pasPlusDeTrenteDeuxBandes() {
        assertTrue(mapper.bandCount <= 32)
        for (rate in intArrayOf(44_100, 48_000, 96_000)) assertTrue(DynamicsProcessingMapper.forOutput(rate).bandCount <= 32)
    }

    @Test fun qEleveDansLeGrave() {
        val notch = EqProfile(0.0, listOf(pk(50.0, -10.0, 10.0)))
        val s = mapper.map(notch)
        val r = mapper.realizedDb(s.copy(inputGainDb = 0f), doubleArrayOf(40.0, 50.0, 70.0, 200.0))
        // Resolution limit: a Q 10 dip at 50 Hz (5 Hz wide) is narrower than a bin (5.9 Hz):
        // it is realized at about −7 dB instead of −10.
        assertTrue(r[1] < -6.0, "creux de 50 Hz insuffisant : ${r[1]} dB")
        assertTrue(abs(r[3]) < 0.1 && r[0] > -2.0 && r[2] > -2.0, "creux trop large : ${r.toList()}")
    }

    @Test fun profilEditeSeRetraduit() {
        val edited = roomProfile.copy(filters = roomProfile.filters.map { if (it.freqHz in 800.0..1_000.0) it.copy(gainDb = -6.0) else it } +
            EqFilter(FilterType.HIGH_SHELF, 4_000.0, 3.0, 0.7))
        val before = mapper.map(roomProfile)
        val after = mapper.map(edited)
        assertWellFormed(after)
        assertTrue(mapper.fitErrorDb(edited, after) < 0.5)
        val f = doubleArrayOf(945.0, 4_500.0)
        val d = mapper.realizedDb(after.copy(inputGainDb = 0f), f).zip(mapper.realizedDb(before.copy(inputGainDb = 0f), f)) { a, b -> a - b }
        val want = edited.filtersResponseDb(f).zip(roomProfile.filtersResponseDb(f)) { a, b -> a - b }
        for (i in f.indices) assertTrue(abs(d[i] - want[i]) < 0.3, "à ${f[i]} Hz : ${d[i]} au lieu de ${want[i]}")
    }

    @Test fun bandesNonCouvertesEtGainDEntreeSelonAosp() {
        // Last band at 1 kHz: beyond it, AOSP leaves the factor 1 (without the input gain).
        val s = DpEqSettings(-6f, listOf(DpBand(500f, 0f), DpBand(1_000f, 3f)))
        val r = mapper.realizedDb(s, doubleArrayOf(200.0, 750.0, 5_000.0))
        assertEquals(-6.0, r[0], 0.01)
        assertEquals(-3.0, r[1], 0.01)
        assertEquals(0.0, r[2], 0.01)
    }

    @Test fun exportApoDuProfilEditeEtAttenue() {
        val p = EqProfile(-3.0, listOf(EqFilter(FilterType.LOW_SHELF, 105.0, 4.0, 0.7), pk(1_234.5, -6.0, 1.41)))
        assertEquals(
            "Preamp: -1.5 dB\nFilter 1: ON LSC Fc 105 Hz Gain 2.0 dB Q 0.70\nFilter 2: ON PK Fc 1235 Hz Gain -3.0 dB Q 1.41\n",
            p.withIntensity(0.5).toEqualizerApo(),
        )
    }

    @Test fun tailleDeFftSelonLaFrequenceDuMelangeur() {
        assertEquals(8_192, DynamicsProcessingMapper.fftSizeAt(44_100))
        assertEquals(8_192, DynamicsProcessingMapper.fftSizeAt(48_000))
        assertEquals(16_384, DynamicsProcessingMapper.fftSizeAt(96_000))
        assertEquals(16_384, DynamicsProcessingMapper.fftSizeAt(192_000))
    }

    /** LDAC earbuds: mixer at 96 kHz, 16384-point FFT, last band up to 48 kHz. */
    @Test fun traductionA96kHzConformeALaSimulation() {
        val m = DynamicsProcessingMapper.forOutput(96_000)
        assertEquals(16_384, m.fftSize)
        val s = m.map(roomProfile)
        assertEquals(m.bandCount, s.bands.size)
        assertEquals(48_000f, s.bands.last().cutoffHz)
        assertTrue(s.bands.zipWithNext().all { (a, b) -> a.cutoffHz < b.cutoffHz })
        assertTrue(s.inputGainDb <= 0f)
        val err = m.fitErrorDb(roomProfile, s)
        assertTrue(err < 0.5, "erreur rms 40 Hz–5 kHz à 96 kHz : $err dB")
        val sim = DpSimulator(96_000, m.fftSize, s)
        for (f in doubleArrayOf(45.0, 87.0, 130.0, 1_000.0)) {
            val model = m.realizedDb(s, doubleArrayOf(f))[0]
            val measured = sim.sineGainDb(f)
            assertTrue(abs(model - measured) < 0.05, "96 kHz, $f Hz : modèle $model dB, simulation $measured dB")
        }
    }

    @Test fun dureeDeBlocDonneLaBonneTailleDeFft() {
        for (fs in intArrayOf(44_100, 48_000)) {
            val block = (DynamicsProcessingMapper.frameDurationMsFor(8_192) * fs / 1000f).toInt()
            assertTrue(block in 4_097..8_192, "fs=$fs : $block échantillons")
        }
    }
}
