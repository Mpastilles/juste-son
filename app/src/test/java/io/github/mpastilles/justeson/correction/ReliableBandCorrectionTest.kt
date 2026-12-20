// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.correction

import io.github.mpastilles.justeson.dsp.LogGrid
import io.github.mpastilles.justeson.measure.DefaultRoomAnalyzer
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.PointResult
import io.github.mpastilles.justeson.measure.RoomResult
import io.github.mpastilles.justeson.measure.TargetKind
import io.github.mpastilles.justeson.measure.WeightedPoint
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * La correction ne s'applique que là où la mesure est fiable (RSB ≥ 20 dB sur tous les points), y compris après
 * enregistrement, relecture et changement de cible.
 */
class ReliableBandCorrectionTest {

    private val grid = LogGrid.create()
    private fun idx(f: Double) = grid.indexOfFirst { it >= f }

    /** Enceinte plate à ±1 dB (pas de coupure basse détectée), bosse à 2 kHz. */
    private fun speaker(seed: Int): DoubleArray = DoubleArray(grid.size) { i ->
        val f = grid[i]
        3.0 * exp(-0.5 * (log2(f / 2_000.0) / 0.3).let { it * it }) + sin(seed + 5.0 * ln(f))
    }

    /** Même enceinte, mais sous 70 Hz la mesure est noyée dans le bruit : niveau surestimé de 12 dB. */
    private fun noisyBass(seed: Int): DoubleArray = speaker(seed).also { db ->
        for (i in grid.indices) if (grid[i] < 70.0) db[i] += 12.0
    }

    private fun point(db: DoubleArray, lo: Double = Double.NaN, hi: Double = Double.NaN, calibrated: Boolean = false) =
        WeightedPoint("P", PointResult(true, emptyList(), "", grid, db, 40.0, -10.0, 0.2, 100.0, 0.0,
            micCalibrated = calibrated, reliableLowHz = lo, reliableHighHz = hi), 1.0)

    private fun analyse(points: List<WeightedPoint>, target: TargetKind = TargetKind.FLAT): RoomResult =
        DefaultRoomAnalyzer().analyse(points, target, MeasureMode.ROOM)

    /** Trois points dont un a du bruit sous 70 Hz ; sa bande fiable commence à 80 Hz. */
    private fun noisyPoints(withBands: Boolean) = listOf(
        if (withBands) point(noisyBass(0), 80.0, 20_000.0) else point(noisyBass(0)),
        if (withBands) point(speaker(1), 25.0, 20_000.0) else point(speaker(1)),
        if (withBands) point(speaker(2), 28.0, 20_000.0) else point(speaker(2)),
    )

    private fun correction(r: RoomResult, target: TargetKind = TargetKind.FLAT) =
        FilterConversion.correctionOf(r, MeasureMode.ROOM, target, 3, "Enceinte", 42L)

    @Test
    fun laCorrectionNAgitPasSousLaBandeFiable() {
        val before = analyse(noisyPoints(withBands = false))
        val after = analyse(noisyPoints(withBands = true))
        // Ancien comportement (bandes inconnues) : le bruit passe pour une bosse et l'EQ la coupe.
        assertTrue("coupe attendue sans bande fiable : ${before.correctionDb[idx(50.0)]}", before.correctionDb[idx(50.0)] < -3.0)
        // Avec les bandes fiables : bande corrigée à partir de 80 Hz, presque rien en dessous.
        assertEquals(80.0, after.reliableLowHz, 0.0)
        assertEquals(5_000.0, after.reliableHighHz, 0.0)
        assertTrue(after.reliableBandRestricted)
        assertFalse(after.reliableBandFallback)
        assertTrue(after.correctionLowHz >= 80.0)
        for (f in listOf(40.0, 50.0, 60.0)) {
            assertTrue("correction à $f Hz : ${after.correctionDb[idx(f)]}", abs(after.correctionDb[idx(f)]) < 2.0)
        }
    }

    @Test
    fun bandesQuiCouvrentLaBaseDonnentLeMemeCalcul() {
        val unknown = analyse(listOf(point(speaker(0)), point(speaker(1))), TargetKind.ROOM)
        val covering = analyse(listOf(point(speaker(0), 20.0, 20_000.0), point(speaker(1), 30.0, 16_000.0)), TargetKind.ROOM)
        assertFalse(covering.reliableBandRestricted)
        assertEquals(unknown.filters, covering.filters)
        assertEquals(unknown.preampDb, covering.preampDb, 0.0)
        assertEquals(unknown.correctionLowHz, covering.correctionLowHz, 0.0)
        assertEquals(unknown.correctionHighHz, covering.correctionHighHz, 0.0)
    }

    @Test
    fun codecNouvelleCorrectionAllerRetour() {
        val c = correction(analyse(noisyPoints(withBands = true)))
        assertEquals(80.0, c.reliableLowHz!!, 0.0)
        assertEquals(5_000.0, c.reliableHighHz!!, 0.0)
        assertEquals(false, c.micCalibrated)
        val d = CorrectionCodec.decode(CorrectionCodec.encode(c))!!
        assertEquals(c.reliableLowHz, d.reliableLowHz)
        assertEquals(c.reliableHighHz, d.reliableHighHz)
        assertEquals(false, d.micCalibrated)
    }

    @Test
    fun codecAncienneCorrectionSansLesNouveauxChampsSeRelit() {
        val c = correction(analyse(noisyPoints(withBands = true)))
        // Fichier d'avant le sprint 7 : aucune des trois lignes.
        val old = CorrectionCodec.encode(c).lines()
            .filterNot { it.startsWith("reliableLow=") || it.startsWith("reliableHigh=") || it.startsWith("micCalibrated=") }
            .joinToString("\n")
        val d = CorrectionCodec.decode(old)
        assertNotNull(d)
        assertNull(d!!.reliableLowHz)
        assertNull(d.reliableHighHz)
        assertNull(d.micCalibrated)
        assertEquals(c.profile, d.profile)
        // Pas de restriction : le recalcul reprend la bande de base, comme avant.
        val r = CorrectionRetarget.retarget(d, TargetKind.ROOM) as CorrectionRetarget.Result
        assertEquals(40.0, CorrectionRetarget.roomConfig(d).correctionLowHz, 0.0)
        assertTrue(r.correction.correctionLowHz >= 40.0)
        // Bande incohérente : ignorée, pas de plantage.
        val bad = CorrectionCodec.encode(c).replace("reliableLow=80.0", "reliableLow=9000.0")
        assertNull(CorrectionCodec.decode(bad)!!.reliableLowHz)
    }

    @Test
    fun changerDeCibleGardeLaBandeFiable() {
        val c = CorrectionCodec.decode(CorrectionCodec.encode(correction(analyse(noisyPoints(withBands = true)))))!!
        for (t in listOf(TargetKind.ROOM, TargetKind.CAR, TargetKind.FLAT)) {
            val n = (CorrectionRetarget.retarget(c, t) as CorrectionRetarget.Result).correction
            assertEquals(80.0, n.reliableLowHz!!, 0.0)
            assertEquals(5_000.0, n.reliableHighHz!!, 0.0)
            assertTrue("$t : bande ${n.correctionLowHz}", n.correctionLowHz >= 80.0)
            val fr = n.profile.filtersResponseDb(grid)
            assertTrue("$t : ${fr[idx(50.0)]} dB à 50 Hz", abs(fr[idx(50.0)]) < 2.5)
        }
        // Même cible : même profil qu'au calcul d'origine.
        val same = (CorrectionRetarget.retarget(c, TargetKind.FLAT) as CorrectionRetarget.Result).correction
        assertEquals(c.profile, same.profile)
        assertEquals(c.correctionLowHz, same.correctionLowHz, 0.0)
    }

    @Test
    fun micCalibreAvecBandeFiableCourteResteCalibre() {
        // Micro calibré, aigu noyé dans le bruit au-dessus de 4 kHz : la bande enregistrée s'arrête à 4 kHz,
        // ce qui ferait croire à l'ancienne heuristique (haut ≤ 5 kHz) à un micro non calibré (bas 40 Hz).
        val pts = listOf(point(speaker(0), 22.0, 4_000.0, true), point(speaker(1), 21.0, 18_000.0, true))
        val r = analyse(pts)
        assertTrue(r.micCalibrated)
        assertEquals(22.0, r.reliableLowHz, 0.0)
        assertEquals(4_000.0, r.reliableHighHz, 0.0)
        val c = CorrectionCodec.decode(CorrectionCodec.encode(correction(r)))!!
        assertEquals(true, c.micCalibrated)
        val cfg = CorrectionRetarget.roomConfig(c)
        assertEquals(22.0, cfg.correctionLowHz, 0.0)
        assertEquals(4_000.0, cfg.correctionHighHz, 0.0)
        val n = (CorrectionRetarget.retarget(c, TargetKind.FLAT) as CorrectionRetarget.Result).correction
        assertEquals(c.correctionLowHz, n.correctionLowHz, 0.0)
        assertEquals(4_000.0, n.correctionHighHz, 0.0)
        assertEquals(true, n.micCalibrated)
    }

    /** Calibration partielle (fichier 100 Hz–5 kHz → 40 Hz–5 kHz) : bande limitée, mais pas présentée comme bruit. */
    @Test fun partialCalibrationLimitsBandWithoutNoiseWarning() {
        fun cal(seed: Int) = point(speaker(seed), 40.0, 5_000.0, calibrated = true).let {
            it.copy(result = it.result.copy(calibrationLowHz = 40.0, calibrationHighHz = 5_000.0))
        }
        val r = analyse(listOf(cal(1), cal(2), cal(3)))
        assertTrue(r.correctionHighHz <= 5_000.0)
        assertFalse(r.reliableBandRestricted)
    }

    /** Bruit au-dessus de la bande de base (bande fiable qui s'arrête à 3 kHz) : avertissement montré. */
    @Test fun noiseBelowBaseHighShowsWarning() {
        val r = analyse(listOf(point(speaker(1), 40.0, 3_000.0), point(speaker(2), 40.0, 3_000.0)))
        assertEquals(3_000.0, r.correctionHighHz, 1.0)
        assertTrue(r.reliableBandRestricted)
    }
}
