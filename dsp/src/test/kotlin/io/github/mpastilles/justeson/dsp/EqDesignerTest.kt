// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.abs
import kotlin.math.log2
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
            EqFilter(FilterType.PEAKING, 55.0, 7.0, 5.0),   // room mode
            EqFilter(FilterType.PEAKING, 180.0, 4.0, 2.0),
            EqFilter(FilterType.PEAKING, 3_000.0, -3.0, 1.0),
            EqFilter(FilterType.HIGH_SHELF, 9_000.0, 3.0, 0.7),
        )
        val measured = responseOf(speaker)
        val config = EqDesignConfig()
        val result = EqDesigner(config).design(measured, TargetCurves.flat(grid))
        assertConstraints(result, config)
        // Rms deviation after removing the mean deviation (as in the verification): 1.8 dB here (a bit more without this removal).
        assertTrue(result.rmsErrorBeforeDb > 1.5, "erreur avant : ${result.rmsErrorBeforeDb} dB")
        assertTrue(result.rmsErrorAfterDb < 0.6, "erreur après : ${result.rmsErrorAfterDb} dB")
        // The 55 Hz mode is cut, and not just a little.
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
        // Speaker rolling off at 24 dB per octave below 60 Hz.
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
        // Speaker rolling off below 70 Hz, bass a little under the room target up to 250 Hz:
        // the old calculation placed a rising low shelf that also boosted below the cutoff.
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
        // The wide 150 Hz dip is still raised a little, by a wide bell.
        assertTrue(result.profile.filtersResponseDb(150.0) > 1.0, "à 150 Hz : ${result.profile.filtersResponseDb(150.0)}")
        assertTrue(result.profile.filters.filter { it.gainDb > 0 }.all { it.q <= config.maxBoostQ + 1e-9 })
        assertTrue(result.rmsErrorAfterDb < result.rmsErrorBeforeDb)
    }

    @Test
    fun unCreuxDePieceNEstPasUneCoupure() {
        // −14 dB cancellation at 110 Hz, full-range speaker down to 20 Hz: no cutoff detected.
        val measured = responseOf(listOf(EqFilter(FilterType.PEAKING, 110.0, -14.0, 6.0)))
        val result = EqDesigner(EqDesignConfig.uncalibratedInternalMic()).design(measured, TargetCurves.flat(grid))
        assertEquals(null, result.lowCutoffHz)
        assertEquals(40.0, result.evalLowHz, 1e-9)
    }

    @Test
    fun boostLimiteParLeReglage() {
        // Wide −10 dB dip around 400 Hz: the boost must cap at +3 dB.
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
        // Three measurement points, slightly different.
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
        // The 45 Hz mode is cut, and the corrected response meets the target there.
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

    // --- D66: speaker that collapses just below the bottom of the band ---

    /** Flat speaker falling at 60 dB/octave below [f0], 3 dB short in the bass, [offset] dB added below 100 Hz. */
    private fun collapsing(f0: Double, offset: Double) = FrequencyResponse(grid, DoubleArray(grid.size) { i ->
        val f = grid[i]
        (if (f < f0) -60.0 * log2(f0 / f) else 0.0) + (if (f < 100.0) offset - 3.0 else 0.0)
    })

    /** Level at the bottom of the band just above or just below −10 dB: the EQ must not switch from one to the other. */
    @Test
    fun lowCutoffJustBelowTheBandGivesTheSameEq() {
        val target = TargetCurves.room(grid)
        val config = EqDesignConfig.uncalibratedInternalMic().copy(correctionLowHz = 50.0)
        val at50 = grid.indices.minByOrNull { abs(grid[it] - 50.4) }!!
        val curves = listOf(-0.8, 0.8).map { d ->
            // −10 dB at 50.4 Hz, give or take 0.8 dB.
            val base = collapsing(56.0, 0.0)
            val shift = -10.0 + d - base.db[at50]
            EqDesigner(config).design(collapsing(56.0, shift), target)
        }
        assertTrue(curves.all { it.lowCutoffHz != null && it.lowCutoffHz!! in 48.0..52.0 }, "coupures ${curves.map { it.lowCutoffHz }}")
        val (a, b) = curves.map { it.profile.filtersResponseDb(grid) }
        val worst = grid.indices.filter { grid[it] in 20.0..100.0 }.maxOf { abs(a[it] - b[it]) }
        assertTrue(worst < 1.7, "écart entre les deux égaliseurs : $worst dB")
        for (x in listOf(a, b)) assertTrue(x[at50] < 0.5, "renfort à la coupure : ${x[at50]} dB")
    }

    /** A speaker that really goes lower than the band keeps its boost: the ramp starts at its own cutoff. */
    @Test
    fun cutoffFarBelowTheBandChangesNothing() {
        val config = EqDesignConfig.uncalibratedInternalMic().copy(correctionLowHz = 80.0)
        assertEquals(null, EqDesigner(config).detectLowCutoff(collapsing(38.0, 0.0)))
        // A narrow dip under the band is a room dip, not a cutoff.
        val dip = FrequencyResponse(grid, DoubleArray(grid.size) { if (grid[it] in 60.0..70.0) -15.0 else 0.0 })
        assertEquals(null, EqDesigner(config).detectLowCutoff(dip))
        // Not searched below the data of an imported file.
        assertEquals(null, EqDesigner(config.copy(dataLowHz = 80.0)).detectLowCutoff(collapsing(78.0, 0.0)))
    }

    // --- D46: held flat outside the corrected (reliable) band ---

    private fun bandDesign(measured: (Double) -> Double): EqDesignResult {
        val m = FrequencyResponse(grid, DoubleArray(grid.size) { measured(grid[it]) })
        return EqDesigner(EqDesignConfig(correctionLowHz = 99.0, correctionHighHz = 5_000.0)).design(m, TargetCurves.room(grid))
    }

    @Test
    fun correctionStaysFlatOutsideTheReliableBand() {
        // Bass 4 dB short below 250 Hz, reliable band 99 Hz–5 kHz (example of D42). Before D46 the bells placed
        // near 100 Hz spilled +2.8 dB at 80 Hz and +1.3 dB at 60 Hz, and the high shelf −1.5 dB up to 20 kHz.
        val r = bandDesign { f -> if (f < 250.0) -4.0 else 0.0 }
        val at = r.profile.filtersResponseDb(doubleArrayOf(40.0, 60.0, 80.0, 150.0, 10_000.0, 16_000.0))
        assertTrue(abs(at[0]) < 0.3 && abs(at[1]) < 0.6, "40/60 Hz: ${at[0]} ${at[1]}\n${r.profile.toEqualizerApo()}")
        assertTrue(at[2] < 1.6, "80 Hz: ${at[2]} (only the slope of a filter at the band edge)")
        assertTrue(at[3] > 4.0, "150 Hz still corrected: ${at[3]}")
        assertTrue(abs(at[4]) < 0.3 && abs(at[5]) < 0.3, "treble: ${at[4]} ${at[5]}")
        assertTrue(r.rmsErrorAfterDb < 1.0, "in-band deviation ${r.rmsErrorAfterDb}")
    }

    @Test
    fun lowCutoffIsOnlySearchedInsideTheBand() {
        // Noise below the 99 Hz band edge, dropping under −10 dB at 20 Hz: it used to give a « cutoff » at 20 Hz.
        val noisy = bandDesign { f -> if (f < 99.0) -4.0 + 8.0 * kotlin.math.sin(kotlin.math.log2(f) * 23.0) else if (f < 250.0) -4.0 else 0.0 }
        assertEquals(null, noisy.lowCutoffHz)
        // A real cutoff inside the band is still found.
        val rolled = bandDesign { f -> if (f < 130.0) -15.0 else 0.0 }
        assertTrue(rolled.lowCutoffHz != null && rolled.lowCutoffHz!! in 120.0..135.0, "cutoff ${rolled.lowCutoffHz}")
    }
}
