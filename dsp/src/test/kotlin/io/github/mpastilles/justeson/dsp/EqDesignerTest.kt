// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EqDesignerTest {
    private val fs = 48_000
    private val grid = LogGrid.create()

    private fun responseOf(filters: List<EqFilter>, extra: (Double) -> Double = { 0.0 }) =
        FrequencyResponse(grid, DoubleArray(grid.size) { i -> filters.sumOf { it.magnitudeDb(grid[i], fs) } + extra(grid[i]) })

    private fun assertConstraints(result: EqDesignResult, config: EqDesignConfig) {
        val p = result.profile
        assertTrue(p.filters.count { it.type == FilterType.PEAKING } <= config.maxPeakingFilters)
        for (f in p.filters) {
            assertTrue(f.gainDb in config.maxCutDb..config.maxBoostDb, "gain hors bornes : $f")
            if (f.type == FilterType.PEAKING) {
                assertTrue(f.q in config.minQ..config.maxQAt(f.freqHz) + 1e-9, "Q hors bornes : $f")
            }
        }
        val maxGain = p.filtersResponseDb(grid).max()
        assertTrue(p.preampDb <= 0.0 && p.preampDb <= -maxGain + 1e-9, "préampli ${p.preampDb} pour un boost de $maxGain")
    }

    @Test
    fun corrigeUneEnceinteSimuleeVersUneCiblePlate() {
        val speaker = listOf(
            EqFilter(FilterType.PEAKING, 55.0, 7.0, 5.0),   // mode de pièce
            EqFilter(FilterType.PEAKING, 180.0, 4.0, 2.0),
            EqFilter(FilterType.PEAKING, 3_000.0, -3.0, 1.0),
            EqFilter(FilterType.HIGH_SHELF, 9_000.0, 3.0, 0.7),
        )
        val measured = responseOf(speaker)
        val config = EqDesignConfig()
        val result = EqDesigner(config).design(measured, TargetCurves.flat(grid))
        assertConstraints(result, config)
        // Écart rms après retrait de l'écart moyen (comme la vérification) : 1,8 dB ici (un peu plus sans ce retrait).
        assertTrue(result.rmsErrorBeforeDb > 1.5, "erreur avant : ${result.rmsErrorBeforeDb} dB")
        assertTrue(result.rmsErrorAfterDb < 0.6, "erreur après : ${result.rmsErrorAfterDb} dB")
        // Le mode de 55 Hz est coupé, et pas qu'un peu.
        assertTrue(result.profile.filtersResponseDb(55.0) < -5.0)
    }

    @Test
    fun neBoostePasUnCreuxEtroit() {
        val measured = responseOf(listOf(EqFilter(FilterType.PEAKING, 1_000.0, -15.0, 8.0)))
        val result = EqDesigner().design(measured, TargetCurves.flat(grid))
        val atDip = result.profile.filtersResponseDb(1_000.0)
        assertTrue(atDip < 2.0, "boost au creux : $atDip dB")
    }

    @Test
    fun neBoostePasSousLaCoupureBasse() {
        // Enceinte qui chute de 24 dB par octave sous 60 Hz.
        val measured = responseOf(emptyList()) { f -> if (f < 60.0) -24.0 * kotlin.math.log2(60.0 / f) else 0.0 }
        val result = EqDesigner().design(measured, TargetCurves.flat(grid))
        val cutoff = result.lowCutoffHz
        assertTrue(cutoff != null && cutoff in 40.0..60.0, "coupure : $cutoff")
        for (f in listOf(20.0, 30.0, 40.0)) {
            assertTrue(result.profile.filtersResponseDb(f) < 1.0, "boost à $f Hz : ${result.profile.filtersResponseDb(f)}")
        }
    }

    @Test
    fun aucuneAmplificationSousLaCoupureMemeAvecUnGraveEnDessousDeLaCible() {
        // Enceinte qui chute sous 70 Hz, grave un peu en dessous de la cible pièce jusqu'à 250 Hz :
        // l'ancien calcul posait un plateau grave qui montait et amplifiait aussi sous la coupure.
        val measured = responseOf(listOf(EqFilter(FilterType.PEAKING, 150.0, -4.0, 0.8))) { f ->
            if (f < 70.0) -24.0 * kotlin.math.log2(70.0 / f) else 0.0
        }
        val config = EqDesignConfig.uncalibratedInternalMic()
        val result = EqDesigner(config).design(measured, TargetCurves.room(grid))
        val cutoff = result.lowCutoffHz
        assertTrue(cutoff != null && cutoff in 50.0..70.0, "coupure : $cutoff")
        assertEquals(cutoff, result.evalLowHz, 1e-9)
        for (f in grid) if (f <= cutoff) {
            assertTrue(result.profile.filtersResponseDb(f) <= 0.05, "boost à $f Hz : ${result.profile.filtersResponseDb(f)}")
        }
        assertTrue(result.profile.filters.none { it.gainDb > 0 && it.type == FilterType.LOW_SHELF })
        // Le creux large de 150 Hz est quand même un peu remonté, par une cloche large.
        assertTrue(result.profile.filtersResponseDb(150.0) > 1.0, "à 150 Hz : ${result.profile.filtersResponseDb(150.0)}")
        assertTrue(result.profile.filters.filter { it.gainDb > 0 }.all { it.q <= config.maxBoostQ + 1e-9 })
        assertTrue(result.rmsErrorAfterDb < result.rmsErrorBeforeDb)
    }

    @Test
    fun unCreuxDePieceNEstPasUneCoupure() {
        // Annulation de −14 dB à 110 Hz, enceinte pleine jusqu'à 20 Hz : pas de coupure détectée.
        val measured = responseOf(listOf(EqFilter(FilterType.PEAKING, 110.0, -14.0, 6.0)))
        val result = EqDesigner(EqDesignConfig.uncalibratedInternalMic()).design(measured, TargetCurves.flat(grid))
        assertEquals(null, result.lowCutoffHz)
        assertEquals(40.0, result.evalLowHz, 1e-9)
    }

    @Test
    fun boostLimiteParLeReglage() {
        // Large creux de −10 dB autour de 400 Hz : le boost doit plafonner à +3 dB.
        val measured = responseOf(listOf(EqFilter(FilterType.PEAKING, 400.0, -10.0, 0.7)))
        val config = EqDesignConfig(maxBoostDb = 3.0)
        val result = EqDesigner(config).design(measured, TargetCurves.flat(grid))
        assertConstraints(result, config)
        assertTrue(result.profile.filtersResponseDb(grid).max() <= 3.3)
    }

    @Test
    fun ignoreLesZonesOuLesPointsDivergent() {
        val measured = responseOf(listOf(EqFilter(FilterType.PEAKING, 2_000.0, 8.0, 1.0)))
        val std = DoubleArray(grid.size) { 8.0 }
        val result = EqDesigner().design(measured, TargetCurves.flat(grid), std)
        assertTrue(result.profile.filtersResponseDb(2_000.0) > -3.0)
    }

    @Test
    fun micInterneNonCalibreLimiteLaBande() {
        val measured = responseOf(listOf(EqFilter(FilterType.PEAKING, 10_000.0, 8.0, 2.0)))
        val config = EqDesignConfig.uncalibratedInternalMic()
        val result = EqDesigner(config).design(measured, TargetCurves.flat(grid))
        assertTrue(result.profile.filters.all { it.freqHz in 40.0..5_000.0 })
        assertTrue(abs(result.profile.filtersResponseDb(10_000.0)) < 2.0)
    }

    @Test
    fun chaineCompleteSweepVersCorrection() {
        val sweep = ExpSweep(durationS = 3.0)
        val x = sweep.generate()
        val room = listOf(
            EqFilter(FilterType.PEAKING, 45.0, 9.0, 6.0),
            EqFilter(FilterType.PEAKING, 120.0, -5.0, 3.0),
            EqFilter(FilterType.PEAKING, 800.0, 3.0, 1.5),
        )
        // Trois points de mesure, légèrement différents.
        val points = (0 until 3).map { k ->
            val variant = room + EqFilter(FilterType.PEAKING, 300.0 + 50 * k, 1.0 - k, 2.0)
            val rec = TestSignals.simulateRecording(x, variant, fs, latencySamples = 5_000 + 1_000 * k, noiseRms = 3e-4, seed = k)
            FrequencyResponse.fromImpulse(Deconvolution.impulseResponse(rec, sweep, x), grid)
        }
        val avg = SpatialAverage.average(points, listOf(2.0, 1.0, 1.0))
        val smoothed = Smoothing.forCorrection(avg.mean)
        val target = TargetCurves.room(grid)
        val result = EqDesigner().design(smoothed, target, avg.stdDevDb)
        assertTrue(result.rmsErrorAfterDb < 1.0, "erreur après : ${result.rmsErrorAfterDb} dB")
        // Le mode de 45 Hz est coupé, et la réponse corrigée y rejoint la cible.
        val eqAt45 = result.profile.filtersResponseDb(45.0)
        val corrected = smoothed.normalized().valueAt(45.0) + eqAt45
        val gap = corrected - target.normalized().valueAt(45.0)
        assertTrue(eqAt45 < -2.0, "EQ à 45 Hz : $eqAt45 dB")
        assertTrue(abs(gap) < 1.5, "écart à la cible à 45 Hz : $gap dB")
    }

    @Test
    fun intensiteEtExportApo() {
        val profile = EqProfile(
            preampDb = -6.2,
            filters = listOf(
                EqFilter(FilterType.LOW_SHELF, 105.0, 5.0, 0.7),
                EqFilter(FilterType.PEAKING, 105.0, -3.4, 0.7),
            ),
        )
        assertEquals(
            "Preamp: -6.2 dB\n" +
                "Filter 1: ON LSC Fc 105 Hz Gain 5.0 dB Q 0.70\n" +
                "Filter 2: ON PK Fc 105 Hz Gain -3.4 dB Q 0.70\n",
            profile.toEqualizerApo(),
        )
        val half = profile.withIntensity(0.5)
        assertEquals(-3.1, half.preampDb, 1e-9)
        assertEquals(-1.7, half.filters[1].gainDb, 1e-9)
        assertEquals("Preamp: 0.0 dB\n", EqProfile(-0.0, emptyList()).toEqualizerApo())
    }
}
