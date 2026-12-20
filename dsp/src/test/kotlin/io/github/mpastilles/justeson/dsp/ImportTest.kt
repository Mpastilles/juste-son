// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** File import (US-14 to US-16) on synthetic sample files. */
class ImportTest {

    private val importer = TextFileImporter()
    private val grid = LogGrid.create()

    /** Test curve: gentle slope + bump at 3 kHz, absolute level 80 dB. */
    private fun level(f: Double) = 80.0 - 2.0 * log10(f / 1_000.0) + 6.0 / (1.0 + (log10(f / 3_000.0) / 0.1).pow(2))

    private fun freqs(n: Int = 200, lo: Double = 20.0, hi: Double = 20_000.0) =
        List(n) { lo * (hi / lo).pow(it / (n - 1.0)) }

    private fun fmt(v: Double, decimals: Int = 3) = String.format(Locale.ROOT, "%.${decimals}f", v)

    private fun response(r: ImportResult): FrequencyResponse = assertIs<ImportResult.Response>(r, (r as? ImportResult.Failure)?.message).response

    private fun assertMatchesLevel(resp: FrequencyResponse, tol: Double = 0.05) {
        assertEquals(grid.size, resp.size)
        val ref = level(1_000.0)
        for (i in resp.freqs.indices step 7) {
            val f = resp.freqs[i]
            assertEquals(level(f) - ref, resp.db[i], tol, "à ${fmt(f, 0)} Hz")
        }
    }

    @Test
    fun autoEqCsvIsReadAndNormalizedAt1kHz() {
        val text = "frequency,raw\n" + freqs(400).joinToString("\n") { "${fmt(it, 2)},${fmt(level(it))}" }
        val r = importer.import("mesure.csv", text)
        assertEquals(ImportFormat.FREQUENCY_RESPONSE, (r as ImportResult.Response).format)
        assertEquals(0.0, r.response.valueAt(1_000.0), 1e-9)
        assertMatchesLevel(r.response)
        assertTrue(r.warnings.isEmpty(), r.warnings.toString())
    }

    @Test
    fun semicolonDecimalCommaAndExtraColumns() {
        // French header, decimal comma, a phase column BEFORE the level, an extra column.
        val text = "# mesure maison\nFréquence;Phase;SPL;Cohérence\n" +
            freqs().joinToString("\n") { "${fmt(it, 2)};12,5;${fmt(level(it))};0,99".replace('.', ',') }
        assertMatchesLevel(response(importer.import("mesure.txt", text)))
    }

    @Test
    fun tabAndSpaceSeparatedWithoutHeaderTakeFirstValueColumn() {
        val tab = freqs().joinToString("\n") { "${fmt(it, 2)}\t${fmt(level(it))}\t-45.0" }
        assertMatchesLevel(response(importer.import("a.txt", tab)))
        val spaces = "// commentaire\n" + freqs().joinToString("\n") { "  ${fmt(it, 2)}   ${fmt(level(it))}" }
        assertMatchesLevel(response(importer.import("b.txt", spaces)))
    }

    @Test
    fun rewExportIsDetectedAndPhaseIgnored() {
        val text = "* Measurement data measured by REW V5.20\n* Source: Umik-1\n* Format is frequency, SPL, phase\n" +
            "* Freq(Hz) SPL(dB) Phase(degrees)\n" +
            freqs(300).joinToString("\n") { "${fmt(it, 3)} ${fmt(level(it))} ${fmt(-90.0 + it / 1000)}" }
        assertEquals(ImportFormat.REW, importer.detect("mesure.txt", text))
        val r = importer.import("mesure.txt", text)
        assertEquals(ImportFormat.REW, (r as ImportResult.Response).format)
        assertMatchesLevel(r.response)
    }

    @Test
    fun frdIsDetectedByExtension() {
        val text = "* FRD exporté\n" + freqs(250, 10.0, 24_000.0).joinToString("\n") { "${fmt(it, 2)} ${fmt(level(it))} 0.0" }
        assertEquals(ImportFormat.FRD, importer.detect("haut-parleur.frd", text))
        val r = importer.import("haut-parleur.frd", text)
        assertMatchesLevel(response(r))
        // Points below 20 Hz and above 20 kHz ignored, with a warning.
        assertTrue(r.warnings.any { it.contains("hors de 20 Hz–20 kHz") }, r.warnings.toString())
    }

    @Test
    fun parametricEqIsReadWithUnsupportedTypesWarned() {
        val text = """
            Preamp: -2.6 dB
            Filter 1: ON LSC Fc 105 Hz Gain 5.4 dB Q 0.70
            Filter 2: ON PK Fc 68 Hz Gain -4.8 dB Q 0.27
            Filter 3: OFF PK Fc 1000 Hz Gain 3.0 dB Q 1.00
            Filter 4: ON LP Fc 18000 Hz
            Filter 5: ON HSC Fc 10000 Hz Gain 2.3 dB Q 0.70
            Filter 6: ON PK Fc 1806 Hz Gain -3.5 dB Q 1.16
        """.trimIndent()
        assertEquals(ImportFormat.PARAMETRIC_EQ, importer.detect("Sony ParametricEQ.txt", text))
        val r = assertIs<ImportResult.Profile>(importer.import("Sony ParametricEQ.txt", text))
        val p = r.profile
        assertEquals(4, p.filters.size)
        assertEquals(listOf(FilterType.LOW_SHELF, FilterType.PEAKING, FilterType.HIGH_SHELF, FilterType.PEAKING), p.filters.map { it.type })
        assertEquals(EqFilter(FilterType.PEAKING, 68.0, -4.8, 0.27), p.filters[1])
        assertTrue(r.warnings.any { it.contains("LP") }, r.warnings.toString())
        // Preamp at least as low as the maximum gain of the filters (anti-clipping).
        assertTrue(p.preampDb <= minOf(-2.6, -p.filtersResponseDb(grid).max()) + 1e-9)
    }

    @Test
    fun parametricEqWithInsufficientPreampIsMadeSafe() {
        val text = "Filter 1: ON PK Fc 1000 Hz Gain 6.0 dB Q 1.0\nFilter 2: ON PK Fc 3000 Hz Gain 1,5 dB BW Oct 1.0"
        val r = assertIs<ImportResult.Profile>(importer.import("eq.txt", text))
        val maxGain = r.profile.filtersResponseDb(grid).max()
        assertTrue(r.profile.preampDb <= -maxGain + 1e-9, "préampli ${r.profile.preampDb} pour $maxGain dB")
        assertTrue(r.warnings.any { it.contains("préampli", ignoreCase = true) })
        // "BW Oct 1" → Q ≈ 1.41.
        assertEquals(1.414, r.profile.filters[1].q, 0.01)
    }

    @Test
    fun umikCalibrationIsRead() {
        val text = "\"Sens Factor =-1.378dB, SERNO: 7012345\"\n" +
            freqs(120, 10.0, 20_000.0).joinToString("\n") { f -> "${fmt(f, 3)}\t${fmt(if (f > 10_000) 2.0 else 0.0)}" }
        assertEquals(ImportFormat.MIC_CALIBRATION, importer.detect("7012345.txt", text))
        val r = assertIs<ImportResult.Calibration>(importer.import("7012345.txt", text))
        assertEquals(-1.378, r.sensitivityDb!!, 1e-9)
        assertEquals(0.0, r.response.valueAt(1_000.0), 1e-9)
        assertEquals(2.0, r.response.valueAt(15_000.0), 1e-9)
        // Without a sensitivity line, the .cal extension is enough.
        assertEquals(ImportFormat.MIC_CALIBRATION, importer.detect("micro.cal", text.substringAfter('\n')))
    }

    @Test
    fun malformedFilesFailWithAClearMessage() {
        fun failure(name: String, text: String, hint: ImportFormat? = null) =
            assertIs<ImportResult.Failure>(importer.import(name, text, hint), "$name doit échouer").message
        assertTrue(failure("vide.csv", "  \n").contains("vide"))
        assertTrue(failure("texte.txt", "Bonjour,\nceci n'est pas une mesure.\n").isNotBlank())
        assertTrue(failure("neg.csv", (1..20).joinToString("\n") { "-$it,3" }, ImportFormat.FREQUENCY_RESPONSE).contains("Fréquence"))
        assertTrue(failure("court.csv", "100,1\n1000,2\n5000,3", ImportFormat.FREQUENCY_RESPONSE).contains("Trop peu"))
        assertTrue(failure("gros.csv", "1".repeat(TextFileImporter.MAX_CHARS + 1)).contains("trop gros"))
        assertTrue(failure("aigu.csv", freqs(50, 2_000.0, 20_000.0).joinToString("\n") { "$it,1" }).contains("1 kHz"))
        assertTrue(failure("eq.txt", "Preamp: x dB\nFilter 1: ON PK Fc 100 Hz Gain 2 dB Q 1", ImportFormat.PARAMETRIC_EQ).isNotBlank())
        assertTrue(failure("cal.txt", freqs(40).joinToString("\n") { "$it 45" }, ImportFormat.MIC_CALIBRATION).contains("Calibration"))
    }

    @Test
    fun refusalsAndWarningsCarryTheirCauseForTranslation() {
        // Each refusal carries its structured cause, and its default French text is that of the message.
        val failure = assertIs<ImportResult.Failure>(importer.import("vide.csv", "  \n"))
        assertEquals(ImportIssue.Empty, failure.issue)
        assertEquals(failure.issue!!.french, failure.message)
        val tooFew = assertIs<ImportResult.Failure>(importer.import("court.csv", "100,1\n1000,2\n5000,3", ImportFormat.FREQUENCY_RESPONSE))
        assertEquals(ImportIssue.TooFewPoints(3, TextFileImporter.MIN_POINTS), tooFew.issue)
        // Warnings: same structured data as the French texts.
        val pts = freqs(100, 100.0, 10_000.0)
        val r = importer.import("partiel.csv", pts.joinToString("\n") { "$it,${20 * log10(it / 1_000.0)}" })
        assertEquals(r.warnings, r.warningIssues.map { it.french })
        assertTrue(r.warningIssues.any { it is ImportIssue.StartsAt && it.subject == ImportIssue.Subject.MEASUREMENT })
        assertTrue(r.warningIssues.any { it is ImportIssue.EndsAt })
    }

    @Test
    fun partialRangeIsHeldNotExtrapolated() {
        // Data from 100 Hz to 10 kHz, steep slope: the level is held at the edges, not extended.
        val pts = freqs(100, 100.0, 10_000.0)
        val r = importer.import("partiel.csv", pts.joinToString("\n") { "$it,${20 * log10(it / 1_000.0)}" })
        val resp = response(r)
        assertEquals(-20.0, resp.db.first(), 1e-6)
        assertEquals(20.0, resp.db.last(), 1e-6)
        assertEquals(2, r.warnings.count { it.contains("maintenu") }, r.warnings.toString())
    }

    @Test
    fun resamplingInterpolatesInLogFrequencyAndAveragesDenseData() {
        // Spaced points: linear in log f between two points (6 dB per octave here → 1 dB halfway from 2 dB).
        val sparse = freqs(30).joinToString("\n") { "$it,${6.0 * kotlin.math.log2(it / 1_000.0)}" }
        val r = response(importer.import("s.csv", sparse))
        for (i in r.freqs.indices) assertEquals(6.0 * kotlin.math.log2(r.freqs[i] / 1_000.0), r.db[i], 1e-6)
        // Dense data with linear steps (REW export) alternating ±3 dB: the average erases it in the treble.
        val dense = (20..20_000 step 2).joinToString("\n") { f -> "$f,${if ((f / 2) % 2 == 0) 3.0 else -3.0}" }
        val d = response(importer.import("d.csv", dense))
        val hi = d.freqs.indices.filter { d.freqs[it] > 5_000.0 }
        assertTrue(hi.all { abs(d.db[it]) < 1.0 }, "aigu moyenné")
    }

    @Test
    fun parametricEqAcceptsAnExplicitPlusSign() {
        // « Gain +3.0 dB » and « Preamp: +2 dB » were refused as unreadable.
        val r = importer.import("eq.txt", "Preamp: +2 dB\nFilter 1: ON PK Fc +100 Hz Gain +3.0 dB Q +1.41", ImportFormat.PARAMETRIC_EQ)
        val p = (r as ImportResult.Profile).profile
        assertEquals(3.0, p.filters.single().gainDb, 1e-9)
        assertEquals(100.0, p.filters.single().freqHz, 1e-9)
        assertEquals(1.41, p.filters.single().q, 1e-9)
    }
}
