// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Validation sur les données AutoEq locales (`build/autoeq/`, jamais versionnées, D28) :
 * mesure oratory1990 des Sony WF-1000XM5, résultat AutoEq publié et cibles d'origine.
 * Test SAUTÉ si le dossier est absent.
 */
class AutoEqValidationTest {

    // JUSTESON_AUTOEQ_DIR : autre dossier de données (ou un dossier absent pour vérifier que le test est sauté).
    private val dir: File? = (System.getenv("JUSTESON_AUTOEQ_DIR")?.let { listOf(File(it)) } ?: listOf(File("../build/autoeq"), File("build/autoeq")))
        .firstOrNull { it.isDirectory }

    private fun file(name: String): File {
        assumeTrue(dir != null && File(dir, name).isFile, "données AutoEq absentes (build/autoeq) : test sauté")
        return File(dir, name)
    }

    /** Colonnes d'un CSV AutoEq (en-tête de noms, séparateur virgule). */
    private fun csv(name: String): Map<String, DoubleArray> {
        val lines = file(name).readLines().filter { it.isNotBlank() }
        val head = lines[0].split(',')
        val rows = lines.drop(1).map { l -> l.split(',').map { it.toDouble() } }
        return head.withIndex().associate { (i, h) -> h to DoubleArray(rows.size) { rows[it][i] } }
    }

    private fun onGrid(c: Map<String, DoubleArray>, col: String, grid: DoubleArray) =
        FrequencyResponse(c.getValue("frequency"), c.getValue(col)).resample(grid).db

    @Test
    fun embeddedTargetsMatchAutoEqFiles() {
        val files = mapOf(
            HeadphoneTarget.HARMAN_IN_EAR_2019 to "target-Harman in-ear 2019.csv",
            HeadphoneTarget.HARMAN_IN_EAR_2019_NO_BASS to "target-Harman in-ear 2019 without bass.csv",
            HeadphoneTarget.HARMAN_OVER_EAR_2018 to "target-Harman over-ear 2018.csv",
            HeadphoneTarget.HARMAN_OVER_EAR_2018_NO_BASS to "target-Harman over-ear 2018 without bass.csv",
            HeadphoneTarget.DIFFUSE_FIELD to "target-Diffuse field GRAS KEMAR.csv",
        )
        for ((t, name) in files) {
            val c = csv(name)
            val f = c.getValue("frequency")
            val ref = FrequencyResponse(f, c.getValue("raw"))
            val ref1k = ref.valueAt(1_000.0)
            val ours = HeadphoneTargets.curve(t, f)
            val maxErr = f.indices.maxOf { kotlin.math.abs(ours[it] - (c.getValue("raw")[it] - ref1k)) }
            println("cible $t : écart max au fichier AutoEq ${"%.3f".format(Locale.ROOT, maxErr)} dB")
            assertTrue(maxErr < 0.1, "$t : écart $maxErr dB")
        }
    }

    @Test
    fun sonyWf1000xm5CloseToAutoEq() {
        val importer = TextFileImporter()
        val measFile = file("measurement-oratory1990-Sony WF-1000XM5.csv")
        val meas = importer.import(measFile.name, measFile.readText()) as ImportResult.Response
        val result = csv("Sony WF-1000XM5.csv")
        val peqFile = file("Sony WF-1000XM5 ParametricEQ.txt")
        val autoEq = (importer.import(peqFile.name, peqFile.readText()) as ImportResult.Profile).profile
        val grid = LogGrid.create()

        // Quelle cible AutoEq a utilisée : la colonne target comparée aux cibles Harman embarquées.
        val csvTarget = onGrid(result, "target", grid)
        for (t in listOf(HeadphoneTarget.HARMAN_IN_EAR_2019, HeadphoneTarget.HARMAN_IN_EAR_2019_NO_BASS, HeadphoneTarget.DIFFUSE_FIELD)) {
            val h = HeadphoneTargets.curve(t, grid)
            println(
                "colonne target vs $t : rms ${r(DefaultHeadphoneEqDesign.rmsDiff(grid, csvTarget, h, 20.0, 20_000.0))} dB, " +
                    "max ${r(DefaultHeadphoneEqDesign.maxDiff(grid, csvTarget, h, 20.0, 20_000.0))} dB",
            )
        }

        val design = DefaultHeadphoneEqDesign()
        val ours = design.designForCurve(meas.response, FrequencyResponse(grid, csvTarget))
        println("notre profil :\n" + ours.profile.toEqualizerApo())
        println("rms avant ${r(ours.rmsErrorBeforeDb)} dB, après ${r(ours.rmsErrorAfterDb)} dB (20 Hz–10 kHz)")
        val oursDb = ours.profile.filtersResponseDb(grid)
        val autoEqDb = autoEq.filtersResponseDb(grid)
        val autoEqCol = onGrid(result, "parametric_eq", grid)
        val eqCol = onGrid(result, "equalization", grid)
        println("contrôle : PEQ AutoEq recalculé vs colonne parametric_eq : rms ${r(DefaultHeadphoneEqDesign.rmsDiff(grid, autoEqDb, autoEqCol, 20.0, 10_000.0))} dB")
        fun report(label: String, ref: DoubleArray): Double {
            val lo = DefaultHeadphoneEqDesign.rmsDiff(grid, oursDb, ref, 20.0, 10_000.0)
            println(
                "nous vs $label : 20 Hz–10 kHz rms ${r(lo)} max ${r(DefaultHeadphoneEqDesign.maxDiff(grid, oursDb, ref, 20.0, 10_000.0))} ; " +
                    "10–20 kHz rms ${r(DefaultHeadphoneEqDesign.rmsDiff(grid, oursDb, ref, 10_000.0, 20_000.0))} " +
                    "max ${r(DefaultHeadphoneEqDesign.maxDiff(grid, oursDb, ref, 10_000.0, 20_000.0))} dB (écart moyen retiré)",
            )
            return lo
        }
        if (System.getenv("JUSTESON_DEBUG") == "1") {
            val sm = design.smooth(meas.response).normalized()
            val tn = FrequencyResponse(grid, csvTarget).normalized()
            for (i in grid.indices step 12) println(
                "f ${grid[i].toInt()} e ${r(tn.db[i] - sm.db[i])} eqCol ${r(eqCol[i])} nous ${r(oursDb[i])} autoEq ${r(autoEqDb[i])}",
            )
        }
        val vsPeq = report("ParametricEQ AutoEq", autoEqDb)
        report("colonne equalization", eqCol)
        println(
            "AutoEq PEQ vs colonne equalization : 20 Hz–10 kHz rms ${r(DefaultHeadphoneEqDesign.rmsDiff(grid, autoEqDb, eqCol, 20.0, 10_000.0))} " +
                "max ${r(DefaultHeadphoneEqDesign.maxDiff(grid, autoEqDb, eqCol, 20.0, 10_000.0))} dB",
        )
        assertTrue(vsPeq < 1.0, "écart rms au profil AutoEq sur 20 Hz–10 kHz : $vsPeq dB")
        assertTrue(ours.profile.preampDb <= -(oursDb.maxOrNull() ?: 0.0) + 0.05, "préampli anti-écrêtage")

        // Avec la cible embarquée Harman intra 2019 : le profil reste proche (cibles voisines).
        val harman = design.design(meas.response, HeadphoneTarget.HARMAN_IN_EAR_2019)
        println("cible Harman intra 2019 embarquée :\n" + harman.profile.toEqualizerApo())
        println("rms avant ${r(harman.rmsErrorBeforeDb)} dB, après ${r(harman.rmsErrorAfterDb)} dB")
    }

    private fun r(v: Double) = String.format(Locale.ROOT, "%.2f", v)
}
