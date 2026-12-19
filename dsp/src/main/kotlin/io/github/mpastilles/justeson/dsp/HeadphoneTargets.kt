// SPDX-License-Identifier: GPL-3.0-or-later
//
// Courbes cibles pour écouteurs et casques, reprises du projet AutoEq :
// AutoEq, Copyright (c) 2018-2022 Jaakko Pasanen, licence MIT.
// Texte complet de la licence : docs/licences/AutoEq-MIT.txt (et dsp/src/main/resources/licences/AutoEq-MIT.txt).
// Source : https://github.com/jaakkopasanen/AutoEq (dossier targets/), fichiers CSV « frequency,raw ».
//
// Forme compacte : points (fréquence Hz, dB) du fichier d'origine retenus par l'algorithme de
// Douglas–Peucker en (log f, dB) avec une tolérance de 0,04 dB, puis normalisés à 0 dB à 1 kHz et
// arrondis au centième. L'interpolation linéaire en log-fréquence redonne la courbe d'origine à
// moins de 0,05 dB près sur 20 Hz–20 kHz (vérifié par HeadphoneTargetsTest si build/autoeq existe).
package io.github.mpastilles.justeson.dsp

/** Cibles AutoEq (MIT) pour écouteurs et casques, mesurés sur coupleur avec pavillon (GRAS 43AG / 45CA). */
object HeadphoneTargets {

    /** Courbe de [target] sur [freqs] (dB, 0 dB à 1 kHz). FLAT = 0 partout. */
    fun curve(target: HeadphoneTarget, freqs: DoubleArray): DoubleArray {
        val pts = points(target) ?: return DoubleArray(freqs.size)
        val r = FrequencyResponse(DoubleArray(pts.size / 2) { pts[2 * it] }, DoubleArray(pts.size / 2) { pts[2 * it + 1] })
        val ref = r.valueAt(1_000.0)
        return DoubleArray(freqs.size) { r.valueAt(freqs[it]) - ref }
    }

    fun response(target: HeadphoneTarget, freqs: DoubleArray = LogGrid.create()) =
        FrequencyResponse(freqs.copyOf(), curve(target, freqs))

    /** Paires (fréquence, dB) à plat, ou null pour la cible plate. */
    internal fun points(target: HeadphoneTarget): DoubleArray? = when (target) {
        HeadphoneTarget.HARMAN_IN_EAR_2019 -> HARMAN_IN_EAR_2019
        HeadphoneTarget.HARMAN_IN_EAR_2019_NO_BASS -> HARMAN_IN_EAR_2019_NO_BASS
        HeadphoneTarget.HARMAN_OVER_EAR_2018 -> HARMAN_OVER_EAR_2018
        HeadphoneTarget.HARMAN_OVER_EAR_2018_NO_BASS -> HARMAN_OVER_EAR_2018_NO_BASS
        HeadphoneTarget.DIFFUSE_FIELD -> DIFFUSE_FIELD_GRAS_KEMAR
        HeadphoneTarget.FLAT -> null
    }

    /** Nom du fichier AutoEq d'origine, pour les mentions. */
    fun sourceName(target: HeadphoneTarget): String? = when (target) {
        HeadphoneTarget.HARMAN_IN_EAR_2019 -> "Harman in-ear 2019"
        HeadphoneTarget.HARMAN_IN_EAR_2019_NO_BASS -> "Harman in-ear 2019 without bass"
        HeadphoneTarget.HARMAN_OVER_EAR_2018 -> "Harman over-ear 2018"
        HeadphoneTarget.HARMAN_OVER_EAR_2018_NO_BASS -> "Harman over-ear 2018 without bass"
        HeadphoneTarget.DIFFUSE_FIELD -> "Diffuse field GRAS KEMAR"
        HeadphoneTarget.FLAT -> null
    }

    /** Mention à afficher dans l'app (écran « À propos » / import). */
    const val ATTRIBUTION = "Courbes cibles : AutoEq, Copyright (c) 2018-2022 Jaakko Pasanen, licence MIT."

    /** Texte complet de la licence MIT d'AutoEq, embarqué en ressource Java (licences/AutoEq-MIT.txt). */
    fun licenceText(): String? =
        HeadphoneTargets::class.java.getResourceAsStream("/licences/AutoEq-MIT.txt")?.use { it.readBytes().toString(Charsets.UTF_8) }

    // Harman in-ear 2019.csv
    private val HARMAN_IN_EAR_2019 = doubleArrayOf(
        20.0, 7.61, 24.4, 7.72, 33.55, 7.67, 38.19, 7.51, 45.23, 7.08, 59.76, 5.87, 87.22, 3.69, 139.22, 0.79, 197.22,
        -0.91, 224.45, -1.36, 247.93, -1.57, 279.38, -1.70, 324.35, -1.71, 437.18, -1.54, 601.09, -1.19, 851.51,
        -0.50, 959.5, -0.15, 1059.88, 0.22, 1113.95, 0.45, 1242.8, 1.10, 1471.85, 2.40, 1593.8, 3.09, 1795.94, 4.39,
        2003.67, 5.83, 2349.46, 7.72, 2494.0, 8.29, 2647.43, 8.75, 2810.3, 9.10, 3166.72, 9.42, 3533.01, 9.32,
        4020.89, 8.87, 4485.98, 8.34, 5004.87, 7.71, 5986.56, 6.79, 6679.01, 5.90, 7160.81, 5.13, 7989.08, 3.61,
        8480.57, 2.62, 9092.32, 1.29, 10043.6, -0.87, 10661.5, -2.07, 11776.9, -4.22, 13270.5, -6.54, 14953.5, -8.65,
        16032.2, -10.22, 17018.5, -12.12, 18065.5, -14.72, 18987.0, -17.44, 19955.5, -20.61
    )

    // Harman in-ear 2019 without bass.csv
    private val HARMAN_IN_EAR_2019_NO_BASS = doubleArrayOf(
        20.0, -1.38, 24.4, -1.25, 35.27, -1.24, 42.18, -1.45, 55.18, -2.08, 59.76, -2.18, 63.43, -2.33, 75.12, -2.47,
        99.26, -2.11, 124.79, -1.65, 152.26, -1.43, 168.19, -1.44, 238.26, -1.87, 279.38, -1.90, 351.23, -1.76,
        502.52, -1.42, 601.09, -1.20, 786.35, -0.68, 912.93, -0.31, 1059.88, 0.22, 1194.3, 0.85, 1332.45, 1.62,
        1501.43, 2.56, 1593.8, 3.09, 1691.85, 3.70, 1832.03, 4.64, 2003.67, 5.83, 2349.46, 7.72, 2494.0, 8.29,
        2647.43, 8.75, 2810.3, 9.10, 3135.36, 9.41, 3328.25, 9.41, 3533.01, 9.32, 3981.08, 8.91, 4226.0, 8.64,
        6046.42, 6.72, 6679.01, 5.90, 7089.91, 5.26, 7989.08, 3.61, 8480.57, 2.62, 9092.32, 1.29, 10043.6, -0.87,
        10661.5, -2.07, 11776.9, -4.22, 13270.5, -6.54, 14953.5, -8.65, 16032.2, -10.22, 17018.5, -12.12, 18065.5,
        -14.72, 18987.0, -17.44, 19955.5, -20.61
    )

    // Harman over-ear 2018.csv
    private val HARMAN_OVER_EAR_2018 = doubleArrayOf(
        20.0, 3.86, 21.02, 4.00, 22.09, 4.04, 28.9, 3.98, 38.95, 3.74, 48.01, 3.44, 59.76, 2.91, 85.5, 1.75, 104.32,
        0.85, 139.22, -0.62, 187.65, -1.76, 211.44, -2.05, 235.9, -2.08, 258.0, -1.97, 365.49, -1.25, 464.07, -0.96,
        690.94, -0.32, 988.57, -0.02, 1113.95, 0.27, 1206.25, 0.63, 1280.45, 0.97, 1531.61, 2.28, 1691.85, 3.24,
        1832.03, 4.16, 2003.67, 5.29, 2235.43, 6.44, 2349.46, 6.93, 2595.27, 7.65, 2838.4, 8.13, 3166.72, 8.50,
        3295.3, 8.56, 3568.34, 8.56, 3941.66, 8.25, 4268.26, 7.81, 5105.46, 6.28, 5583.77, 5.58, 5986.56, 5.14,
        6745.8, 4.15, 7160.81, 3.59, 8480.57, 1.77, 9002.3, 1.00, 9556.12, 0.10, 10661.5, -1.80, 11205.3, -2.78,
        11776.9, -3.87, 13270.5, -6.15, 14086.9, -7.09, 14953.5, -7.91, 15873.5, -8.99, 16032.2, -9.20, 17018.5,
        -10.96, 17886.6, -13.34, 18065.5, -13.91, 18987.0, -17.62, 19955.5, -22.92
    )

    // Harman over-ear 2018 without bass.csv
    private val HARMAN_OVER_EAR_2018_NO_BASS = doubleArrayOf(
        20.0, -2.13, 21.02, -1.99, 22.09, -1.95, 29.48, -1.99, 43.03, -2.20, 51.99, -2.42, 63.43, -2.55, 75.12, -2.53,
        107.48, -2.16, 123.55, -2.11, 153.78, -2.10, 199.19, -2.39, 222.23, -2.39, 250.41, -2.21, 314.81, -1.61,
        380.33, -1.22, 459.48, -0.99, 663.98, -0.37, 959.5, -0.06, 1059.88, 0.12, 1136.34, 0.35, 1242.8, 0.79,
        1501.43, 2.11, 1593.8, 2.63, 1691.85, 3.24, 1832.03, 4.16, 2003.67, 5.29, 2148.2, 6.03, 2349.46, 6.93,
        2518.94, 7.46, 2810.3, 8.09, 3166.72, 8.50, 3361.53, 8.58, 3533.01, 8.57, 3750.36, 8.44, 3981.08, 8.21,
        4268.26, 7.81, 5105.46, 6.28, 5583.77, 5.58, 6046.42, 5.06, 7089.91, 3.69, 8480.57, 1.77, 9002.3, 1.00,
        9556.12, 0.10, 10661.5, -1.80, 11205.3, -2.78, 11776.9, -3.87, 13270.5, -6.15, 14086.9, -7.09, 14953.5,
        -7.91, 15873.5, -8.99, 16032.2, -9.20, 17018.5, -10.96, 17886.6, -13.34, 18065.5, -13.91, 18987.0, -17.62,
        19955.5, -22.92
    )

    // Diffuse field GRAS KEMAR.csv
    private val DIFFUSE_FIELD_GRAS_KEMAR = doubleArrayOf(
        20.0, -3.85, 87.22, -3.85, 94.44, -3.77, 103.29, -3.84, 111.85, -4.06, 116.39, -4.08, 122.33, -3.97, 132.46,
        -3.67, 137.84, -3.64, 160.03, -4.03, 169.87, -4.01, 191.42, -3.81, 201.18, -3.82, 217.85, -4.00, 226.7,
        -3.99, 255.45, -3.53, 299.53, -3.42, 354.74, -2.86, 403.72, -2.66, 445.96, -2.31, 522.93, -1.56, 690.94,
        -0.77, 786.35, -0.27, 818.28, -0.23, 886.08, -0.33, 931.28, -0.29, 1018.53, 0.08, 1102.92, 0.50, 1182.48,
        0.99, 1345.77, 1.74, 1400.41, 2.03, 1457.28, 2.42, 1516.45, 2.97, 1562.4, 3.49, 1743.12, 5.64, 1868.86, 6.92,
        2043.94, 8.19, 2213.3, 9.54, 2280.36, 9.96, 2544.13, 11.25, 2647.43, 11.52, 2754.93, 11.57, 2953.65, 11.33,
        3361.53, 10.75, 3533.01, 10.47, 3713.22, 10.08, 4184.15, 8.90, 4485.98, 7.97, 4668.13, 7.51, 5810.49, 5.67,
        6418.4, 4.96, 6679.01, 4.50, 6950.21, 3.91, 7160.81, 3.59, 7451.56, 3.60, 7677.35, 4.14, 7989.08, 5.35,
        8149.67, 5.85, 8396.61, 6.24, 8565.38, 6.08, 8651.03, 5.98, 9002.3, 5.03, 9183.25, 4.64, 9944.14, 3.30,
        10144.0, 2.79, 10555.9, 1.56, 10661.5, 1.36, 10984.5, 1.11, 11317.4, 1.28, 11776.9, 1.74, 12255.1, 1.75,
        12626.4, 1.28, 13672.6, -0.41, 14513.7, -1.37, 18428.6, -4.50, 18987.0, -4.83, 19955.5, -5.17
    )
}
