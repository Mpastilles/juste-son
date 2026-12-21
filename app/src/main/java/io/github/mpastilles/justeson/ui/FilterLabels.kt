// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import android.content.Context
import io.github.mpastilles.justeson.R
import io.github.mpastilles.justeson.dsp.EqFilter
import io.github.mpastilles.justeson.dsp.FilterType
import java.util.Locale

fun FilterType.labelRes(): Int = when (this) {
    FilterType.PEAKING -> R.string.edit_type_peak
    FilterType.LOW_SHELF -> R.string.edit_type_low
    FilterType.HIGH_SHELF -> R.string.edit_type_high
}

/**
 * Readable list of the filters, one line per filter. Values and units form a left-to-right isolated block
 * (U+2066 … U+2069): without it, in Arabic or Urdu, the bidirectional algorithm separates "105" from "Hz".
 */
fun Context.describeFilters(filters: List<EqFilter>): String {
    val l = Locale.getDefault()
    if (filters.isEmpty()) return getString(R.string.none)
    return filters.mapIndexed { i, f ->
        String.format(l, "%d. %s  \u2066%.0f Hz  %+.1f dB  Q %.2f\u2069", i + 1, getString(f.type.labelRes()), f.freqHz, f.gainDb, f.q)
    }.joinToString("\n")
}
