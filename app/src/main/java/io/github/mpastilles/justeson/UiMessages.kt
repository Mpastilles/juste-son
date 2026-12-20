// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.content.Context
import io.github.mpastilles.justeson.correction.VerificationResult
import io.github.mpastilles.justeson.dsp.ImportIssue
import io.github.mpastilles.justeson.dsp.ImportResult
import io.github.mpastilles.justeson.dsp.PointMessageArgs
import io.github.mpastilles.justeson.dsp.PointProblem
import io.github.mpastilles.justeson.measure.PointResult
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Textes affichés qui viennent du moteur de calcul (module dsp, sans ressources Android) : le moteur remonte
 * des cas et des chiffres, ce fichier les écrit dans la langue de l'app ([Context] d'un écran, donc déjà
 * localisé) avec les nombres formatés selon la même langue.
 */
object UiMessages {

    // --- Point mesuré (PointsActivity) ---

    /** Message d'un point à refaire. Sans données structurées (anciens résultats, démo), le texte français du moteur. */
    fun point(ctx: Context, r: PointResult, l: Locale = Locale.getDefault()): String {
        val a = r.messageArgs ?: return r.message
        return point(ctx, a, l)
    }

    fun point(ctx: Context, a: PointMessageArgs, l: Locale = Locale.getDefault()): String = a.problems.joinToString(" ") { p ->
        when (p) {
            PointProblem.NO_SIGNAL -> ctx.getString(R.string.point_msg_no_signal)
            PointProblem.CLIPPING -> ctx.getString(R.string.point_msg_clipping, num(l, a.peakDbfs, 1))
            PointProblem.LOW_SNR -> ctx.getString(
                R.string.point_msg_low_snr, num(l, a.snrDb, 0),
                if (a.snrAtHz.isNaN()) "" else ctx.getString(R.string.point_msg_low_snr_near, freq(l, a.snrAtHz)),
                num(l, a.minSnrDb, 0),
            )
            PointProblem.SWEEPS_MISMATCH -> ctx.getString(R.string.point_msg_mismatch, num(l, a.mismatchDb, 1), freq(l, a.mismatchAtHz))
            PointProblem.GAIN_MOVED -> ctx.getString(
                if (a.noiseChangeDb > 0) R.string.point_msg_noise_up else R.string.point_msg_noise_down,
                num(l, abs(a.noiseChangeDb), 1),
            )
        }
    }

    // --- Contrôle de volume (LevelConsistency : avertissements non bloquants) ---

    /** Point plus fort ou plus faible que les autres de [deviationDb] (signé, > 0 : plus fort). */
    fun pointLevel(ctx: Context, deviationDb: Double, l: Locale = Locale.getDefault()): String =
        ctx.getString(if (deviationDb > 0) R.string.point_level_louder else R.string.point_level_quieter, num(l, abs(deviationDb), 1))

    /** Écran de résultat : un point au moins s'écarte de plus de [limitDb] ; [maxDeviationDb] plus grand écart signé. */
    fun resultLevel(ctx: Context, limitDb: Double, maxDeviationDb: Double, l: Locale = Locale.getDefault()): String =
        ctx.getString(R.string.result_level_warning, num(l, limitDb, 0), signed(l, maxDeviationDb))

    /** Vérification : volume différent de la mesure d'origine de [deviationDb] (signé, correction déduite). */
    fun verificationVolume(ctx: Context, deviationDb: Double, l: Locale = Locale.getDefault()): String =
        ctx.getString(R.string.verif_volume_warning, signed(l, deviationDb))

    // --- Import de fichier (ImportActivity, SettingsActivity) ---

    /** Phrase d'un refus ou d'un avertissement d'import. */
    fun importIssue(ctx: Context, i: ImportIssue, l: Locale = Locale.getDefault()): String = when (i) {
        is ImportIssue.TooBig -> ctx.getString(R.string.imp_issue_too_big, i.kb, i.maxKb)
        ImportIssue.Empty -> ctx.getString(R.string.imp_issue_empty)
        ImportIssue.UnknownFormat -> ctx.getString(R.string.imp_issue_unknown_format)
        ImportIssue.Unreadable -> ctx.getString(R.string.imp_issue_unreadable)
        is ImportIssue.NoCover1k -> ctx.getString(R.string.imp_issue_no_1k, importHz(l, i.fromHz), importHz(l, i.toHz))
        is ImportIssue.CalibrationInvalid -> ctx.getString(R.string.imp_issue_cal_invalid, plain(l, i.maxAbsDb))
        is ImportIssue.PreampUnreadable -> ctx.getString(R.string.imp_issue_preamp_unreadable, i.line)
        is ImportIssue.FilterUnreadable -> ctx.getString(R.string.imp_issue_filter_unreadable, i.label, i.line)
        is ImportIssue.FilterFreqOut -> ctx.getString(R.string.imp_issue_filter_freq, i.label, importHz(l, i.hz), importHz(l, i.maxHz))
        is ImportIssue.FilterGainOut -> ctx.getString(R.string.imp_issue_filter_gain, i.label, plain(l, i.gainDb))
        is ImportIssue.FilterQMissing -> ctx.getString(R.string.imp_issue_filter_q_missing, i.label)
        is ImportIssue.FilterQInvalid -> ctx.getString(R.string.imp_issue_filter_q_invalid, i.label, plain(l, i.q))
        ImportIssue.NoFilter -> ctx.getString(R.string.imp_issue_no_filter)
        is ImportIssue.TooManyFilters -> ctx.getString(R.string.imp_issue_too_many_filters, i.count, i.max)
        ImportIssue.NoData -> ctx.getString(R.string.imp_issue_no_data)
        is ImportIssue.TooManyLines -> ctx.getString(R.string.imp_issue_too_many_lines, i.max)
        ImportIssue.NoReadableLine -> ctx.getString(R.string.imp_issue_no_readable_line)
        ImportIssue.BadFrequency -> ctx.getString(R.string.imp_issue_bad_freq)
        ImportIssue.BadLevel -> ctx.getString(R.string.imp_issue_bad_level)
        is ImportIssue.TooFewPoints -> ctx.getString(R.string.imp_issue_too_few_points, i.count, i.min)
        ImportIssue.ChannelIgnored -> ctx.getString(R.string.imp_issue_channel)
        is ImportIssue.FilterTypeIgnored -> ctx.getString(R.string.imp_issue_filter_type, i.label, i.typeCode)
        is ImportIssue.FilterSlope -> ctx.getString(R.string.imp_issue_filter_slope, i.label)
        is ImportIssue.PreampAdded -> ctx.getString(R.string.imp_issue_preamp_added, plain(l, i.neededDb))
        is ImportIssue.PreampRaised -> ctx.getString(R.string.imp_issue_preamp_raised, plain(l, i.fileDb), plain(l, i.neededDb))
        is ImportIssue.SkippedLines -> ctx.getString(R.string.imp_issue_skipped_lines, i.count)
        is ImportIssue.DuplicateFreqs -> ctx.getString(R.string.imp_issue_dup_freqs, i.count)
        is ImportIssue.OutOfBand -> ctx.getString(R.string.imp_issue_out_of_band, i.count)
        is ImportIssue.StartsAt -> ctx.getString(
            if (i.subject == ImportIssue.Subject.MEASUREMENT) R.string.imp_issue_starts_measure else R.string.imp_issue_starts_cal,
            importHz(l, i.hz),
        )
        is ImportIssue.EndsAt -> ctx.getString(
            if (i.subject == ImportIssue.Subject.MEASUREMENT) R.string.imp_issue_ends_measure else R.string.imp_issue_ends_cal,
            importHz(l, i.hz),
        )
    }

    /** Motif d'un refus d'import ; le texte français brut si la cause n'est pas structurée (erreur de lecture, par exemple). */
    fun importFailure(ctx: Context, f: ImportResult.Failure): String = f.issue?.let { importIssue(ctx, it) } ?: f.message

    /** Avertissements d'un import, dans la langue de l'app. */
    fun importWarnings(ctx: Context, r: ImportResult): List<String> =
        if (r.warningIssues.isNotEmpty()) r.warningIssues.map { importIssue(ctx, it) } else r.warnings

    // --- Vérification (VerificationActivity) ---

    /** Conclusion de la mesure de vérification : [lo]..[hi] est la bande corrigée. */
    fun verification(ctx: Context, r: VerificationResult, lo: Double, hi: Double, l: Locale = Locale.getDefault()): String {
        val band = ctx.getString(R.string.verif_band, verifHz(l, lo), verifHz(l, hi))
        val before = verifDb(l, r.rmsErrorBeforeDb)
        val after = verifDb(l, r.rmsErrorAfterDb)
        val expected = verifDb(l, r.rmsErrorPredictedDb)
        return when {
            !r.improved -> ctx.getString(R.string.verif_msg_ko, before, after, band)
            r.rmsErrorAfterDb - r.rmsErrorPredictedDb > 1.0 -> ctx.getString(R.string.verif_msg_partial, before, after, band, expected)
            else -> ctx.getString(R.string.verif_msg_ok, before, after, band, expected)
        }
    }

    // --- Nombres (même rendu que le texte français du moteur, dans la langue de l'app) ---

    /** Nombre à [decimals] décimales, avec le vrai signe moins. */
    internal fun num(l: Locale, v: Double, decimals: Int): String = String.format(l, "%.${decimals}f", v).replace('-', '−')

    /** Écart signé à une décimale : « +4,2 », « −4,2 » (vrai signe moins). */
    internal fun signed(l: Locale, v: Double): String = String.format(l, "%+.1f", v).replace('-', '−')

    /** Nombre à une décimale (import : signe « - » ordinaire, comme le texte du moteur). */
    internal fun plain(l: Locale, v: Double): String = String.format(l, "%.1f", v)

    /** Fréquence d'un point mesuré : « 850 Hz », « 1,2 kHz », « ? » si inconnue. */
    internal fun freq(l: Locale, f: Double): String =
        if (f.isNaN()) "?" else if (f >= 1_000.0) "${num(l, f / 1_000.0, 1)} kHz" else "${f.roundToInt()} Hz"

    /** Fréquence d'un fichier importé : « 20 Hz », « 1,5 kHz ». */
    internal fun importHz(l: Locale, f: Double): String =
        if (f >= 1_000.0) String.format(l, "%.1f kHz", f / 1_000.0) else String.format(l, "%.0f Hz", f)

    internal fun verifHz(l: Locale, v: Double): String =
        if (v >= 1000.0) String.format(l, "%.0f kHz", v / 1000.0) else String.format(l, "%.0f Hz", v)

    internal fun verifDb(l: Locale, v: Double): String = String.format(l, "%.1f dB", v)
}
