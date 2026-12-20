// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import java.util.Locale

/**
 * Cause d'un refus ou d'un avertissement d'import, avec ses paramètres. Le module de calcul n'a pas de
 * ressources Android : l'application traduit chaque cas dans la langue choisie (ImportMessages). [french]
 * est le texte français par défaut, repris dans [ImportResult.Failure.message] et [ImportResult.warnings]
 * (journaux, tests, outils).
 */
sealed class ImportIssue {
    abstract val french: String

    /** De quoi parle l'avertissement de bord de grille : la mesure ou la calibration. */
    enum class Subject { MEASUREMENT, CALIBRATION }

    // --- Refus ---
    data class TooBig(val kb: Int, val maxKb: Int) : ImportIssue() {
        override val french get() = "Fichier trop gros ($kb Ko) : $maxKb Ko au plus pour une mesure en texte."
    }
    data object Empty : ImportIssue() { override val french get() = "Le fichier est vide." }
    data object UnknownFormat : ImportIssue() {
        override val french get() =
            "Format non reconnu : il faut un fichier texte avec une fréquence (Hz) et un niveau (dB) par ligne, " +
                "un ParametricEQ.txt ou une calibration de micro."
    }
    data object Unreadable : ImportIssue() { override val french get() = "Fichier illisible." }
    data class NoCover1k(val fromHz: Double, val toHz: Double) : ImportIssue() {
        override val french get() =
            "La mesure ne couvre pas 1 kHz : impossible de la normaliser (données de ${hz(fromHz)} à ${hz(toHz)})."
    }
    data class CalibrationInvalid(val maxAbsDb: Double) : ImportIssue() {
        override val french get() =
            "Calibration invalide : écart de ${fmt(maxAbsDb)} dB, un micro de mesure s'écarte de quelques dB au plus."
    }
    data class PreampUnreadable(val line: String) : ImportIssue() { override val french get() = "Préampli illisible : « $line »." }
    data class FilterUnreadable(val label: String, val line: String) : ImportIssue() {
        override val french get() = "Filtre $label illisible : « $line »."
    }
    data class FilterFreqOut(val label: String, val hz: Double, val maxHz: Double) : ImportIssue() {
        override val french get() = "Filtre $label : fréquence ${hz(hz)} hors de 10 Hz–${hz(maxHz)}."
    }
    data class FilterGainOut(val label: String, val gainDb: Double) : ImportIssue() {
        override val french get() = "Filtre $label : gain de ${fmt(gainDb)} dB, au-delà de ±30 dB."
    }
    data class FilterQMissing(val label: String) : ImportIssue() { override val french get() = "Filtre $label : Q manquant." }
    data class FilterQInvalid(val label: String, val q: Double) : ImportIssue() {
        override val french get() = "Filtre $label : Q invalide (${fmt(q)})."
    }
    data object NoFilter : ImportIssue() { override val french get() = "Aucun filtre ni préampli trouvé dans ce ParametricEQ." }
    data class TooManyFilters(val count: Int, val max: Int) : ImportIssue() {
        override val french get() = "Trop de filtres ($count) : $max au plus."
    }
    data object NoData : ImportIssue() { override val french get() = "Aucune donnée dans le fichier." }
    data class TooManyLines(val max: Int) : ImportIssue() { override val french get() = "Trop de lignes de données : $max au plus." }
    data object NoReadableLine : ImportIssue() { override val french get() = "Aucune ligne « fréquence niveau » lisible dans le fichier." }
    data object BadFrequency : ImportIssue() {
        override val french get() = "Fréquence nulle ou négative : la 1re colonne doit être la fréquence en Hz."
    }
    data object BadLevel : ImportIssue() {
        override val french get() = "Niveau aberrant (au-delà de ±250 dB) : la colonne de niveau doit être en dB."
    }
    data class TooFewPoints(val count: Int, val min: Int) : ImportIssue() {
        override val french get() = "Trop peu de points entre 20 Hz et 20 kHz ($count) : il en faut au moins $min."
    }

    // --- Avertissements ---
    data object ChannelIgnored : ImportIssue() {
        override val french get() = "Réglages par canal ignorés : le même profil s'applique aux deux oreilles."
    }
    data class FilterTypeIgnored(val label: String, val typeCode: String) : ImportIssue() {
        override val french get() = "Filtre $label ($typeCode) ignoré : type non géré (seuls PK, LSC, HSC, LS et HS le sont)."
    }
    data class FilterSlope(val label: String) : ImportIssue() {
        override val french get() = "Filtre $label : pente imposée approchée par un plateau standard."
    }
    data class PreampAdded(val neededDb: Double) : ImportIssue() {
        override val french get() = "Pas de préampli dans le fichier : ${fmt(neededDb)} dB ajouté pour éviter la saturation."
    }
    data class PreampRaised(val fileDb: Double, val neededDb: Double) : ImportIssue() {
        override val french get() = "Préampli de ${fmt(fileDb)} dB insuffisant : porté à ${fmt(neededDb)} dB pour éviter la saturation."
    }
    data class SkippedLines(val count: Int) : ImportIssue() { override val french get() = "$count ligne(s) illisible(s) ignorée(s)." }
    data class DuplicateFreqs(val count: Int) : ImportIssue() { override val french get() = "$count fréquence(s) en double ignorée(s)." }
    data class OutOfBand(val count: Int) : ImportIssue() { override val french get() = "$count point(s) hors de 20 Hz–20 kHz ignoré(s)." }
    data class StartsAt(val subject: Subject, val hz: Double) : ImportIssue() {
        override val french get() =
            "${what(subject)} commence à ${hz(hz)} : en dessous, le niveau de ${hz(hz)} est maintenu."
    }
    data class EndsAt(val subject: Subject, val hz: Double) : ImportIssue() {
        override val french get() =
            "${what(subject)} s'arrête à ${hz(hz)} : au-dessus, le niveau de ${hz(hz)} est maintenu."
    }

    private companion object {
        fun what(s: Subject) = if (s == Subject.MEASUREMENT) "La mesure" else "La calibration"
        fun fmt(v: Double) = String.format(Locale.FRANCE, "%.1f", v)
        fun hz(f: Double) =
            if (f >= 1_000.0) String.format(Locale.FRANCE, "%.1f kHz", f / 1_000.0) else String.format(Locale.FRANCE, "%.0f Hz", f)
    }
}
