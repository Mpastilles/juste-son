// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.os.Bundle
import io.github.mpastilles.justeson.ui.add
import io.github.mpastilles.justeson.ui.card
import io.github.mpastilles.justeson.ui.label
import io.github.mpastilles.justeson.ui.screen

/**
 * Summary of the measurement method, readable without Internet (Expert mode, D55). Each figure comes from
 * docs/methode-de-mesure.md, which gives its source in the code: keep both in step.
 */
class MethodActivity : LocalizedActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val (sv, col) = screen()
        col.add(label(R.string.method_title, 26f, bold = true))
        col.add(label(R.string.method_intro, 14f), 8)
        for ((title, body) in SECTIONS) {
            col.add(label(title, 18f, bold = true), 24)
            val c = card()
            c.addView(label(body, 14f).apply { setTextIsSelectable(true) })
            col.add(c, 8)
        }
        setContentView(sv)
    }

    private companion object {
        val SECTIONS = listOf(
            R.string.method_sweep_title to R.string.method_sweep,
            R.string.method_checks_title to R.string.method_checks,
            R.string.method_band_title to R.string.method_band,
            R.string.method_average_title to R.string.method_average,
            R.string.method_eq_title to R.string.method_eq,
            R.string.method_verify_title to R.string.method_verify,
            R.string.method_limits_title to R.string.method_limits,
        )
    }
}
