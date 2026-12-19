// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.correction

import io.github.mpastilles.justeson.dsp.EqFilter
import io.github.mpastilles.justeson.dsp.EqProfile
import io.github.mpastilles.justeson.dsp.FilterType
import io.github.mpastilles.justeson.measure.FilterInfo
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.TargetKind
import java.io.File
import kotlin.math.abs
import org.junit.Assert
import org.junit.Test

class CorrectionTest {
    private fun assertEquals(a: Any?, b: Any?) = Assert.assertEquals(a, b)
    private fun assertEquals(a: Double, b: Double, d: Double = 0.0) = Assert.assertEquals(a, b, d)
    private fun assertTrue(c: Boolean, msg: String = "") = Assert.assertTrue(msg, c)
    private fun assertFalse(c: Boolean) = Assert.assertFalse(c)
    private fun assertNull(v: Any?) = Assert.assertNull(v)
    private fun <T : Any> assertNotNull(v: T?): T { Assert.assertNotNull(v); return v!! }

    private val filters = listOf(
        EqFilter(FilterType.PEAKING, 110.0, -5.0, 1.4),
        EqFilter(FilterType.PEAKING, 3000.0, 2.5, 2.0),
        EqFilter(FilterType.LOW_SHELF, 80.0, 3.0, 0.7),
    )

    private fun sample(output: String? = "Enceinte Bose\nsalon = 1") = Correction(
        profile = FilterEditing.profileOf(filters),
        intensity = 0.65, active = false, target = TargetKind.FLAT, mode = MeasureMode.CAR,
        freqsHz = doubleArrayOf(20.0, 100.5, 1000.0, 20000.0),
        measuredDb = doubleArrayOf(-3.25, 1.0 / 3.0, 0.0, -12.0),
        targetDb = doubleArrayOf(0.0, 0.0, 0.0, -1e-9),
        correctionLowHz = 40.0, correctionHighHz = 5000.0, rmsErrorBeforeDb = 4.2,
        edited = true, outputName = output, createdAtMs = 1_766_000_000_000L,
        originalProfile = EqProfile(-2.0, filters.take(2)), pointCount = 6,
    )

    private fun assertSame(a: Correction, b: Correction) {
        assertEquals(a.profile, b.profile)
        assertEquals(a.originalProfile, b.originalProfile)
        assertEquals(a.intensity, b.intensity)
        assertEquals(a.active, b.active)
        assertEquals(a.target, b.target)
        assertEquals(a.mode, b.mode)
        assertTrue(a.freqsHz.contentEquals(b.freqsHz))
        assertTrue(a.measuredDb.contentEquals(b.measuredDb))
        assertTrue(a.targetDb.contentEquals(b.targetDb))
        assertEquals(a.correctionLowHz, b.correctionLowHz)
        assertEquals(a.correctionHighHz, b.correctionHighHz)
        assertEquals(a.rmsErrorBeforeDb, b.rmsErrorBeforeDb)
        assertEquals(a.edited, b.edited)
        assertEquals(a.outputName, b.outputName)
        assertEquals(a.createdAtMs, b.createdAtMs)
        assertEquals(a.pointCount, b.pointCount)
    }

    @Test fun `aller-retour du codec`() {
        val c = sample()
        assertSame(c, assertNotNull(CorrectionCodec.decode(CorrectionCodec.encode(c))))
        val d = sample(output = null).copy(originalProfile = null, pointCount = 0)
        assertSame(d, assertNotNull(CorrectionCodec.decode(CorrectionCodec.encode(d))))
    }

    @Test fun `le codec refuse les contenus corrompus`() {
        val good = CorrectionCodec.encode(sample())
        assertNull(CorrectionCodec.decode(""))
        assertNull(CorrectionCodec.decode("n'importe quoi"))
        assertNull(CorrectionCodec.decode(good.substring(0, good.length / 2)))
        assertNull(CorrectionCodec.decode(good.replace("intensity=0.65", "intensity=7.0")))
        assertNull(CorrectionCodec.decode(good.replace("target=FLAT", "target=INCONNU")))
        assertNull(CorrectionCodec.decode(good.replace("measured=", "measured=1.0,")))
        assertNull(CorrectionCodec.decode(good.replace("active=false", "active=peut-être")))
    }

    @Test fun `le fichier du store fait l'aller-retour et un fichier corrompu donne null`() {
        val dir = File(System.getProperty("java.io.tmpdir"), "justeson-test-" + System.nanoTime()).apply { mkdirs() }
        try {
            val file = File(dir, "correction.txt")
            val store = FileCorrectionStore(file)
            assertNull(store.load())
            val c = sample()
            store.save(c)
            assertSame(c, assertNotNull(store.load()))
            store.save(c.copy(intensity = 0.2))
            assertEquals(0.2, store.load()!!.intensity)
            file.writeText("\u0000\u0001 fichier abîmé")
            assertNull(store.load())
            store.clear()
            assertFalse(file.exists())
            assertNull(store.load())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun `conversion des filtres du resultat d'analyse`() {
        assertEquals(FilterType.PEAKING, FilterConversion.toEqFilter(FilterInfo("PK", 100.0, -3.0, 2.0)).type)
        assertEquals(FilterType.LOW_SHELF, FilterConversion.typeOf("LS"))
        assertEquals(FilterType.LOW_SHELF, FilterConversion.typeOf("LSC"))
        assertEquals(FilterType.HIGH_SHELF, FilterConversion.typeOf("HS"))
        assertEquals(FilterType.HIGH_SHELF, FilterConversion.typeOf("HSC"))
        assertNull(FilterConversion.typeOf("XYZ"))
        for (f in filters) assertEquals(f, FilterConversion.toEqFilter(FilterConversion.toInfo(f)))
        assertTrue(runCatching { FilterConversion.toEqFilter(FilterInfo("??", 100.0, 1.0, 1.0)) }.isFailure)
    }

    @Test fun `bornes d'edition`() {
        val f = FilterEditing.clamp(EqFilter(FilterType.PEAKING, 5.0, 20.0, 50.0))
        assertEquals(20.0, f.freqHz); assertEquals(6.0, f.gainDb); assertEquals(10.0, f.q)
        val g = FilterEditing.clamp(EqFilter(FilterType.PEAKING, 99999.0, -40.0, 0.01))
        assertEquals(20_000.0, g.freqHz); assertEquals(-12.0, g.gainDb); assertEquals(0.3, g.q)
    }

    @Test fun `limites du nombre de filtres`() {
        val peaks = List(10) { FilterEditing.newFilter(FilterType.PEAKING) }
        assertFalse(FilterEditing.canAdd(peaks, FilterType.PEAKING))
        assertTrue(FilterEditing.canAdd(peaks, FilterType.LOW_SHELF))
        val two = peaks + FilterEditing.newFilter(FilterType.LOW_SHELF) + FilterEditing.newFilter(FilterType.HIGH_SHELF)
        assertFalse(FilterEditing.canAdd(two, FilterType.HIGH_SHELF))
        assertTrue(FilterEditing.canAdd(two.drop(1), FilterType.PEAKING))
    }

    @Test fun `curseurs, aller-retour des correspondances`() {
        for (f in doubleArrayOf(20.0, 55.0, 1000.0, 20000.0)) assertTrue(abs(FilterEditing.progressToFreq(FilterEditing.freqToProgress(f)) / f - 1) < 0.01)
        assertEquals(20.0, FilterEditing.progressToFreq(0), 1e-9)
        assertEquals(20_000.0, FilterEditing.progressToFreq(FilterEditing.SLIDER_STEPS), 1e-6)
        assertEquals(-12.0, FilterEditing.progressToGain(0), 1e-9)
        assertEquals(6.0, FilterEditing.progressToGain(FilterEditing.GAIN_STEPS), 1e-9)
        assertEquals(0.3, FilterEditing.progressToQ(0), 1e-9)
        assertEquals(10.0, FilterEditing.progressToQ(FilterEditing.SLIDER_STEPS), 1e-9)
    }

    @Test fun `le preampli apres edition garde toute la reponse sous 0 dB`() {
        assertEquals(0.0, FilterEditing.preampFor(emptyList()))
        // Que des coupures : aucun recul nécessaire.
        assertEquals(0.0, FilterEditing.preampFor(listOf(EqFilter(FilterType.PEAKING, 500.0, -6.0, 1.0))))
        val boosted = listOf(EqFilter(FilterType.PEAKING, 1000.0, 6.0, 1.0), EqFilter(FilterType.PEAKING, 1100.0, 4.0, 1.0))
        val p = FilterEditing.profileOf(boosted)
        assertTrue(p.preampDb < -6.0, "préampli ${p.preampDb}")
        var worst = -100.0
        var f = 20.0
        while (f <= 20000.0) { worst = maxOf(worst, p.filtersResponseDb(f) + p.preampDb); f *= 1.01 }
        assertTrue(worst <= 0.0 + 1e-6, "dépassement $worst")
        assertTrue(worst > -0.2, "préampli trop prudent : $worst")
        // Un seul pic de +6 dB : le préampli vaut −6 dB (au dixième).
        assertEquals(-6.0, FilterEditing.preampFor(listOf(EqFilter(FilterType.PEAKING, 1000.0, 6.0, 1.0))), 0.11)
    }
}
