// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import java.util.Locale
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Lecture des fichiers importés (sprint 5, US-14 à US-16) : texte seulement, aucun accès disque.
 *
 * Formats :
 * - réponse en fréquence CSV / TXT (AutoEq, Squiglink, REW, FRD, mesure perso) : séparateurs « , »
 *   « ; » tabulation ou espaces, virgule décimale, en-têtes, commentaires (`*`, `#`, `;`, `//`) ;
 *   colonne de niveau = colonne nommée raw / spl / db / magnitude / level, sinon la 1re colonne
 *   numérique après la fréquence ;
 * - ParametricEQ.txt (Equalizer APO / AutoEq) : `Preamp:` et `Filter N: ON PK|LSC|HSC|LS|HS Fc … Gain … Q …`
 *   (types non gérés ignorés avec un avertissement) ;
 * - calibration de micro (.cal / .txt type UMIK) : ligne `"Sens Factor =…dB"` facultative, puis
 *   paires fréquence / dB.
 *
 * Réponses et calibrations sont ramenées sur la grille 1/48 d'octave 20 Hz–20 kHz : interpolation
 * linéaire en log-fréquence, moyenne des points quand la mesure est plus dense que la grille
 * (exports REW à pas linéaire), niveau maintenu (sans extrapolation) au-delà des données, avec un
 * avertissement. Les points hors 20 Hz–20 kHz sont ignorés. Réponses normalisées à 0 dB à 1 kHz ;
 * les calibrations gardent leur niveau (seule la forme compte, la mesure étant normalisée ensuite).
 */
class TextFileImporter : FileImporter {

    override fun detect(fileName: String, text: String): ImportFormat? {
        if (text.length > MAX_CHARS) return null
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.take(4000).toList()
        if (lines.any { PREAMP.matches(it) || FILTER.containsMatchIn(it) }) return ImportFormat.PARAMETRIC_EQ
        if (lines.any { it.contains("sens factor", ignoreCase = true) } || ext == "cal") return ImportFormat.MIC_CALIBRATION
        if (lines.any { it.startsWith("*") && (it.contains("REW", ignoreCase = false) || it.contains("Freq(Hz)", ignoreCase = true)) }) {
            return ImportFormat.REW
        }
        val table = runCatching { parseTable(lines) }.getOrNull() ?: return null
        if (table.points.size < MIN_POINTS) return null
        return if (ext == "frd") ImportFormat.FRD else ImportFormat.FREQUENCY_RESPONSE
    }

    override fun import(fileName: String, text: String, hint: ImportFormat?): ImportResult {
        if (text.length > MAX_CHARS) {
            return ImportResult.Failure("Fichier trop gros (${text.length / 1024} Ko) : ${MAX_CHARS / 1024} Ko au plus pour une mesure en texte.")
        }
        if (text.isBlank()) return ImportResult.Failure("Le fichier est vide.")
        val format = hint ?: detect(fileName, text)
            ?: return ImportResult.Failure(
                "Format non reconnu : il faut un fichier texte avec une fréquence (Hz) et un niveau (dB) par ligne, " +
                    "un ParametricEQ.txt ou une calibration de micro.",
            )
        return try {
            when (format) {
                ImportFormat.PARAMETRIC_EQ -> parseParametricEq(text)
                ImportFormat.MIC_CALIBRATION -> parseCalibration(text)
                else -> parseResponse(format, text)
            }
        } catch (e: ImportException) {
            ImportResult.Failure(e.message ?: "Fichier illisible.")
        }
    }

    // --- Réponse en fréquence ---

    private fun parseResponse(format: ImportFormat, text: String): ImportResult {
        val warnings = mutableListOf<String>()
        val table = parseTable(lines(text))
        warnings += table.warnings
        val r = toGrid(table.points, warnings, "La mesure")
        if (1_000.0 < table.points.first().first || 1_000.0 > table.points.last().first) {
            throw ImportException("La mesure ne couvre pas 1 kHz : impossible de la normaliser (données de ${hz(table.points.first().first)} à ${hz(table.points.last().first)}).")
        }
        val normalized = r.offset(-r.valueAt(1_000.0))
        return ImportResult.Response(format, normalized, warnings)
    }

    // --- Calibration de micro ---

    private fun parseCalibration(text: String): ImportResult {
        val warnings = mutableListOf<String>()
        var sensitivity: Double? = null
        val kept = mutableListOf<String>()
        for (line in lines(text)) {
            val m = SENS.find(line)
            if (m != null) {
                sensitivity = m.groupValues[1].replace(',', '.').toDoubleOrNull()
                continue
            }
            kept += line
        }
        val table = parseTable(kept)
        warnings += table.warnings
        val maxAbs = table.points.maxOf { abs(it.second) }
        if (maxAbs > 30.0) {
            throw ImportException("Calibration invalide : écart de ${fmt(maxAbs)} dB, un micro de mesure s'écarte de quelques dB au plus.")
        }
        val r = toGrid(table.points, warnings, "La calibration")
        return ImportResult.Calibration(r, sensitivity, warnings)
    }

    // --- ParametricEQ.txt ---

    private fun parseParametricEq(text: String): ImportResult {
        val warnings = mutableListOf<String>()
        var preamp: Double? = null
        val filters = mutableListOf<EqFilter>()
        var channelWarned = false
        for (line in lines(text)) {
            if (line.startsWith("#") || line.startsWith("//")) continue
            val p = PREAMP.matchEntire(line)
            if (p != null) {
                val v = number(p.groupValues[1]) ?: throw ImportException("Préampli illisible : « $line ».")
                preamp = (preamp ?: 0.0) + v
                continue
            }
            if (line.startsWith("preamp", ignoreCase = true)) throw ImportException("Préampli illisible : « $line ».")
            if (line.startsWith("Channel", ignoreCase = true) && !channelWarned) {
                warnings += "Réglages par canal ignorés : le même profil s'applique aux deux oreilles."
                channelWarned = true
                continue
            }
            val m = FILTER.find(line) ?: continue
            val label = m.groupValues[1].trim().ifEmpty { "${filters.size + 1}" }
            if (m.groupValues[2].equals("OFF", ignoreCase = true)) continue
            val rest = line.substring(m.range.last + 1).trim()
            val typeCode = rest.substringBefore(' ').uppercase(Locale.ROOT)
            val params = rest.substringAfter(' ', "")
            val type = when (typeCode) {
                "PK", "PEQ", "MODAL" -> FilterType.PEAKING
                "LSC", "LS" -> FilterType.LOW_SHELF
                "HSC", "HS" -> FilterType.HIGH_SHELF
                else -> {
                    warnings += "Filtre $label ($typeCode) ignoré : type non géré (seuls PK, LSC, HSC, LS et HS le sont)."
                    continue
                }
            }
            val fc = param(params, "Fc")
            val gain = param(params, "Gain")
            if (fc == null || gain == null) throw ImportException("Filtre $label illisible : « $line ».")
            if (fc !in 10.0..MAX_FILTER_HZ) throw ImportException("Filtre $label : fréquence ${hz(fc)} hors de 10 Hz–${hz(MAX_FILTER_HZ)}.")
            if (abs(gain) > 30.0) throw ImportException("Filtre $label : gain de ${fmt(gain)} dB, au-delà de ±30 dB.")
            val q = param(params, "Q")
                ?: param(params, "BW Oct")?.let { bw -> sqrt(2.0.pow(bw)) / (2.0.pow(bw) - 1.0) }
                ?: if (type == FilterType.PEAKING) throw ImportException("Filtre $label : Q manquant.") else SHELF_DEFAULT_Q
            if (!(q > 0.0 && q <= 50.0)) throw ImportException("Filtre $label : Q invalide (${fmt(q)}).")
            // « LS 6dB » / « HS 12dB » (Equalizer APO) : pente fixée, approchée par un plateau de Q donné.
            if (SLOPE.containsMatchIn(params)) warnings += "Filtre $label : pente imposée approchée par un plateau standard."
            filters += EqFilter(type, fc, gain, q)
        }
        if (filters.isEmpty() && preamp == null) throw ImportException("Aucun filtre ni préampli trouvé dans ce ParametricEQ.")
        if (filters.size > MAX_FILTERS) throw ImportException("Trop de filtres (${filters.size}) : $MAX_FILTERS au plus.")
        val profile = EqProfile(preamp ?: 0.0, filters, PROFILE_SAMPLE_RATE)
        // Anti-écrêtage : le préampli doit couvrir le plus grand gain cumulé des filtres.
        val grid = LogGrid.create()
        val maxGain = profile.filtersResponseDb(grid).maxOrNull() ?: 0.0
        val needed = -kotlin.math.ceil(max(maxGain, 0.0) * 10.0) / 10.0
        val finalProfile = if (profile.preampDb > needed + 0.05) {
            warnings += if (preamp == null) "Pas de préampli dans le fichier : ${fmt(needed)} dB ajouté pour éviter la saturation."
            else "Préampli de ${fmt(profile.preampDb)} dB insuffisant : porté à ${fmt(needed)} dB pour éviter la saturation."
            profile.copy(preampDb = needed)
        } else profile
        return ImportResult.Profile(finalProfile, warnings)
    }

    private fun param(params: String, name: String): Double? {
        val m = Regex("(?i)\\b${Regex.escape(name)}\\s*[:=]?\\s*(-?[0-9]+(?:[.,][0-9]+)?)").find(params) ?: return null
        return number(m.groupValues[1])
    }

    // --- Table numérique générique ---

    private class Table(val points: List<Pair<Double, Double>>, val warnings: List<String>)

    private fun lines(text: String) = text.lineSequence().map { it.trim().trimStart('\uFEFF') }.filter { it.isNotEmpty() }.toList()

    private fun isComment(line: String) =
        line.startsWith("*") || line.startsWith("#") || line.startsWith(";") || line.startsWith("//") || line.startsWith("\"")

    /**
     * Lit les lignes fréquence / niveau. Virgule décimale reconnue si aucune ligne de données n'a de
     * point décimal et que les lignes se découpent en au moins deux nombres sans la virgule.
     */
    private fun parseTable(allLines: List<String>): Table {
        val warnings = mutableListOf<String>()
        // Lignes de commentaire qui ressemblent à un en-tête (REW : « * Freq(Hz) SPL(dB) Phase(degrees) »).
        var header: List<String>? = null
        val data = mutableListOf<String>()
        for (line in allLines) {
            if (isComment(line)) {
                val body = line.trimStart('*', '#', ';', '/', '"', ' ')
                if (data.isEmpty() && looksLikeHeader(body)) header = splitAny(body)
                continue
            }
            data += line
        }
        if (data.isEmpty()) throw ImportException("Aucune donnée dans le fichier.")
        val decimalComma = data.none { DOT_DECIMAL.containsMatchIn(it) } &&
            data.count { l -> l.contains(',') && l.split(WS_SEMI_TAB).count { number(it) != null } >= 2 } >= data.size / 2 &&
            data.any { it.contains(',') }
        val splitter = if (decimalComma) WS_SEMI_TAB else ANY_SEP
        var freqCol = 0
        var valueCol = -1
        var skipped = 0
        val points = ArrayList<Pair<Double, Double>>()
        var headerSeen = header != null
        header?.let { h -> pickColumns(h)?.let { (f, v) -> freqCol = f; valueCol = v } }
        for (line in data) {
            val tokens = line.split(splitter).map { it.trim() }.filter { it.isNotEmpty() }
            val nums = tokens.map { number(it, decimalComma) }
            if (nums.count { it != null } < 2 || nums[0] == null) {
                // Ligne d'en-tête (avant les données) ou ligne parasite.
                if (points.isEmpty() && !headerSeen && tokens.any { t -> t.any { it.isLetter() } }) {
                    pickColumns(tokens)?.let { (f, v) -> freqCol = f; valueCol = v }
                    headerSeen = true
                } else skipped++
                continue
            }
            val f = nums.getOrNull(freqCol)
            val vIdx = if (valueCol >= 0) valueCol else (freqCol + 1 until nums.size).firstOrNull { nums[it] != null } ?: -1
            val v = nums.getOrNull(vIdx)
            if (f == null || v == null || !f.isFinite() || !v.isFinite()) { skipped++; continue }
            if (points.size >= MAX_POINTS) throw ImportException("Trop de lignes de données : $MAX_POINTS au plus.")
            points += f to v
        }
        if (skipped > 0) warnings += "$skipped ligne(s) illisible(s) ignorée(s)."
        if (points.isEmpty()) throw ImportException("Aucune ligne « fréquence niveau » lisible dans le fichier.")
        if (points.any { it.first <= 0.0 }) throw ImportException("Fréquence nulle ou négative : la 1re colonne doit être la fréquence en Hz.")
        if (points.any { abs(it.second) > 250.0 }) throw ImportException("Niveau aberrant (au-delà de ±250 dB) : la colonne de niveau doit être en dB.")
        // Tri et suppression des doublons de fréquence.
        val sorted = points.sortedBy { it.first }
        val unique = ArrayList<Pair<Double, Double>>(sorted.size)
        for (p in sorted) if (unique.isEmpty() || p.first > unique.last().first) unique += p
        if (unique.size < sorted.size) warnings += "${sorted.size - unique.size} fréquence(s) en double ignorée(s)."
        val inBand = unique.filter { it.first in GRID_LO..GRID_HI }
        val outside = unique.size - inBand.size
        if (outside > 0) warnings += "$outside point(s) hors de 20 Hz–20 kHz ignoré(s)."
        if (inBand.size < MIN_POINTS) {
            throw ImportException("Trop peu de points entre 20 Hz et 20 kHz (${inBand.size}) : il en faut au moins $MIN_POINTS.")
        }
        return Table(inBand, warnings)
    }

    private fun looksLikeHeader(s: String): Boolean {
        val l = s.lowercase(Locale.ROOT)
        return (l.contains("freq") || l.contains("hz")) && splitAny(s).size >= 2
    }

    private fun splitAny(s: String) = s.split(ANY_SEP).map { it.trim() }.filter { it.isNotEmpty() }

    /** Colonnes (fréquence, niveau) d'après les noms de l'en-tête, ou null. */
    private fun pickColumns(names: List<String>): Pair<Int, Int>? {
        val low = names.map { it.lowercase(Locale.ROOT) }
        val f = low.indexOfFirst { it.startsWith("freq") || it.startsWith("fréq") || it == "hz" || it.startsWith("f(") || it == "f" }.takeIf { it >= 0 } ?: 0
        val v = low.indices.firstOrNull { i ->
            i != f && VALUE_NAMES.any { n -> low[i] == n || low[i].startsWith("$n(") || low[i].startsWith("$n ") || low[i].startsWith("${n}_") }
        } ?: low.indices.firstOrNull { i -> i != f && low[i].contains("db") && !low[i].contains("phase") } ?: -1
        return f to v
    }

    private fun number(s: String, decimalComma: Boolean = true): Double? {
        val t = s.trim().trim('"', '\'')
        val n = if (decimalComma) t.replace(',', '.') else t
        if (!NUMBER.matches(n)) return null
        return n.toDoubleOrNull()
    }

    /** Ramène des points (triés, dans 20 Hz–20 kHz) sur la grille, sans extrapoler. */
    private fun toGrid(points: List<Pair<Double, Double>>, warnings: MutableList<String>, what: String): FrequencyResponse {
        val grid = LogGrid.create()
        val src = FrequencyResponse(DoubleArray(points.size) { points[it].first }, DoubleArray(points.size) { points[it].second })
        val first = src.freqs.first()
        val last = src.freqs.last()
        if (log2(first / GRID_LO) > EDGE_TOLERANCE_OCT) warnings += "$what commence à ${hz(first)} : en dessous, le niveau de ${hz(first)} est maintenu."
        if (log2(GRID_HI / last) > EDGE_TOLERANCE_OCT) warnings += "$what s'arrête à ${hz(last)} : au-dessus, le niveau de ${hz(last)} est maintenu."
        val half = 1.0 / 96.0
        val out = DoubleArray(grid.size) { i ->
            // Données plus denses que la grille : moyenne des points de la case (±1/96 d'octave).
            val lo = grid[i] * 2.0.pow(-half)
            val hi = grid[i] * 2.0.pow(half)
            var s = 0.0
            var c = 0
            var k = lowerBound(src.freqs, lo)
            while (k < src.size && src.freqs[k] < hi) { s += src.db[k]; c++; k++ }
            if (c >= 2) s / c else src.valueAt(grid[i])
        }
        return FrequencyResponse(grid, out)
    }

    private fun lowerBound(a: DoubleArray, x: Double): Int {
        var lo = 0
        var hi = a.size
        while (lo < hi) { val mid = (lo + hi) ushr 1; if (a[mid] < x) lo = mid + 1 else hi = mid }
        return lo
    }

    private class ImportException(message: String) : Exception(message)

    companion object {
        /** Taille maximale du texte (≈ 2 Mo) : une mesure en texte pèse quelques dizaines de Ko, un export REW brut ≈ 1 Mo. */
        const val MAX_CHARS = 2_000_000
        const val MAX_POINTS = 200_000
        const val MIN_POINTS = 10
        const val MAX_FILTERS = 20
        /** Fréquence d'échantillonnage des profils importés (celle de tout le moteur). */
        const val PROFILE_SAMPLE_RATE = 48_000
        private const val MAX_FILTER_HZ = 0.45 * PROFILE_SAMPLE_RATE
        private const val SHELF_DEFAULT_Q = 0.71
        private const val GRID_LO = 20.0
        private const val GRID_HI = 20_000.0
        /** Écart toléré aux bords de la grille avant d'avertir (octave). */
        private const val EDGE_TOLERANCE_OCT = 1.0 / 24.0
        private val VALUE_NAMES = listOf("raw", "spl", "db", "magnitude", "level", "gain", "amplitude", "mag", "value", "response")
        private val PREAMP = Regex("(?i)^\\s*preamp\\s*:\\s*(-?[0-9]+(?:[.,][0-9]+)?)\\s*(db)?\\s*$")
        private val FILTER = Regex("(?i)^\\s*filter\\s*([0-9]*)\\s*:\\s*(ON|OFF)\\b")
        private val SLOPE = Regex("(?i)^[0-9]+\\s*dB\\b")
        private val SENS =Regex("(?i)sens(?:itivity)?\\s*factor\\s*[=:]\\s*(-?[0-9]+(?:[.,][0-9]+)?)")
        private val NUMBER = Regex("[-+]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][-+]?[0-9]+)?")
        private val DOT_DECIMAL = Regex("[0-9]\\.[0-9]")
        private val WS_SEMI_TAB = Regex("[;\\t ]+")
        private val ANY_SEP = Regex("[;,\\t ]+")

        private fun fmt(v: Double) = String.format(Locale.FRANCE, "%.1f", v)
        private fun hz(f: Double) = if (f >= 1_000.0) String.format(Locale.FRANCE, "%.1f kHz", f / 1_000.0) else String.format(Locale.FRANCE, "%.0f Hz", f)
    }
}
