// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Switch
import android.widget.TextView
import io.github.mpastilles.justeson.eq.EqEngine
import io.github.mpastilles.justeson.eq.EqService
import io.github.mpastilles.justeson.ui.add
import io.github.mpastilles.justeson.ui.card
import io.github.mpastilles.justeson.ui.dp
import io.github.mpastilles.justeson.ui.label
import io.github.mpastilles.justeson.ui.screen

class EqTestActivity : LocalizedActivity() {
    private lateinit var toggle: Switch
    private lateinit var globalView: TextView
    private lateinit var sessionsView: TextView
    private var updating = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val (sv, col) = screen()
        col.add(label(R.string.eq_title, 26f, bold = true))
        col.add(label(R.string.eq_intro))
        toggle = Switch(this).apply {
            setText(R.string.eq_switch)
            textSize = 18f
            setTextColor(getColor(R.color.js_text))
            minHeight = dp(56)
            setOnCheckedChangeListener { _, on -> if (!updating) onToggle(on) }
        }
        col.add(card().also { it.addView(toggle) }, 16)
        col.add(label(R.string.eq_method_a, 18f, bold = true), 24)
        globalView = label()
        col.add(card().also { it.addView(globalView) }, 8)
        col.add(label(R.string.eq_method_b, 18f, bold = true), 24)
        sessionsView = label()
        col.add(card().also { it.addView(sessionsView) }, 8)
        setContentView(sv)
    }

    private fun onToggle(on: Boolean) {
        if (on) {
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
            }
            startForegroundService(Intent(this, EqService::class.java))
        } else {
            startService(Intent(this, EqService::class.java).setAction(EqService.ACTION_STOP))
        }
    }

    private fun refresh() {
        updating = true
        // Sprint 4: the engine also runs for automatic switching; the switch only shows the test EQ.
        toggle.isChecked = EqEngine.enabled && EqEngine.testMode
        updating = false
        val g = EqEngine.globalState
        globalView.text = when {
            !EqEngine.enabled -> getString(R.string.eq_state_off)
            // D48: automatic switching on an output without a correction: no effect at all.
            !EqEngine.testMode && !EqEngine.hasGlobalEffect -> getString(R.string.eq_state_none)
            g == null -> getString(R.string.eq_state_pending)
            g.ok -> getString(R.string.eq_state_ok, g.message)
            else -> getString(R.string.eq_state_fail, g.message)
        }
        val sessions = EqEngine.correctedSessions()
        val sb = StringBuilder()
        if (!EqEngine.enabled) sb.append(getString(R.string.eq_state_off))
        else if (sessions.isEmpty()) sb.append(getString(R.string.eq_no_sessions))
        else sessions.forEach { (s, app) -> sb.append("• ").append(app).append("  (session ").append(s).append(")\n") }
        EqEngine.lastSessionError?.let { sb.append("\n").append(getString(R.string.eq_state_fail, it)) }
        sessionsView.text = sb.toString().trimEnd()
    }

    override fun onResume() {
        super.onResume()
        EqEngine.onChange = { refresh() }
        refresh()
    }

    override fun onPause() {
        EqEngine.onChange = null
        super.onPause()
    }

    private companion object {
        const val REQ_NOTIF = 2
    }
}
