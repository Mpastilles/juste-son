// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.eq

import android.media.audiofx.DynamicsProcessing
import android.os.Handler
import android.os.Looper
import android.util.Log

/** État partagé entre le service et l'écran : crée / libère les DynamicsProcessing. */
object EqEngine {
    const val TAG = "JusteSon/EQ"

    /** État d'une méthode : null = pas essayée. */
    data class MethodState(val ok: Boolean, val message: String)

    private val main = Handler(Looper.getMainLooper())
    private val sessions = LinkedHashMap<Int, DynamicsProcessing>()
    private val sessionApps = LinkedHashMap<Int, String>()
    private var global: DynamicsProcessing? = null

    @Volatile var enabled = false
        private set
    @Volatile var globalState: MethodState? = null
        private set
    @Volatile var lastSessionError: String? = null
        private set

    /** Rappelé (thread principal) à chaque changement d'état. */
    @Volatile var onChange: (() -> Unit)? = null

    /** Sessions actuellement corrigées : (session, application). */
    @Synchronized fun correctedSessions(): List<Pair<Int, String>> = sessions.keys.map { it to (sessionApps[it] ?: "?") }

    private fun notifyChange() { main.post { onChange?.invoke() } }

    /** Construction de la config : séparée pour être remplaçable (futur EQ réel). */
    fun buildConfig(bands: List<BandSpec>): DynamicsProcessing.Config {
        val channels = 2
        val config = DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
            channels,
            /* preEqInUse = */ true, bands.size,
            /* mbcInUse = */ false, 0,
            /* postEqInUse = */ false, 0,
            /* limiterInUse = */ false,
        ).build()
        val eq = DynamicsProcessing.Eq(true, true, bands.size)
        bands.forEachIndexed { i, b -> eq.setBand(i, DynamicsProcessing.EqBand(true, b.cutoffHz, b.gainDb)) }
        for (ch in 0 until channels) config.setPreEqByChannelIndex(ch, eq)
        return config
    }

    private fun create(session: Int): DynamicsProcessing {
        val dp = DynamicsProcessing(0, session, buildConfig(TestEq.bands()))
        dp.enabled = true
        return dp
    }

    @Synchronized fun enable() {
        if (enabled) return
        enabled = true
        Log.i(TAG, "EQ de test : activation")
        try {
            val dp = create(0)
            global = dp
            val msg = "session 0 créée, enabled=${dp.enabled}, hasControl=${dp.hasControl()}"
            globalState = MethodState(dp.enabled, msg)
            Log.i(TAG, "session 0 : $msg")
        } catch (t: Throwable) {
            global = null
            globalState = MethodState(false, "${t.javaClass.simpleName}: ${t.message}")
            Log.w(TAG, "session 0 : échec ${t.javaClass.simpleName}: ${t.message}")
        }
        notifyChange()
    }

    @Synchronized fun disable() {
        if (!enabled) return
        enabled = false
        Log.i(TAG, "EQ de test : désactivation")
        runCatching { global?.release() }
        global = null
        globalState = null
        sessions.values.forEach { runCatching { it.release() } }
        sessions.clear()
        sessionApps.clear()
        notifyChange()
    }

    @Synchronized fun onSessionOpened(session: Int, pkg: String?) {
        if (!enabled || session <= 0) return
        if (pkg == "io.github.mpastilles.justeson") return
        if (sessions.containsKey(session)) return
        try {
            sessions[session] = create(session)
            sessionApps[session] = pkg ?: "?"
            lastSessionError = null
            Log.i(TAG, "session ouverte $session ($pkg) : DynamicsProcessing créé")
        } catch (t: Throwable) {
            lastSessionError = "session $session ($pkg) : ${t.javaClass.simpleName}: ${t.message}"
            Log.w(TAG, "session ouverte $session ($pkg) : échec ${t.javaClass.simpleName}: ${t.message}")
        }
        notifyChange()
    }

    @Synchronized fun onSessionClosed(session: Int, pkg: String?) {
        val dp = sessions.remove(session)
        sessionApps.remove(session)
        runCatching { dp?.release() }
        Log.i(TAG, "session fermée $session ($pkg)${if (dp == null) " (inconnue)" else ""}")
        notifyChange()
    }
}
