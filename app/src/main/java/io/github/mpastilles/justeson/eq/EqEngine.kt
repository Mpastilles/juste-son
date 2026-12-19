// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.eq

import android.media.audiofx.DynamicsProcessing
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.mpastilles.justeson.correction.CorrectionPlayer
import io.github.mpastilles.justeson.dsp.DpBand
import io.github.mpastilles.justeson.dsp.DpEqSettings
import io.github.mpastilles.justeson.dsp.DynamicsProcessingMapper

/**
 * Application de la correction à tout le son : un DynamicsProcessing sur la session 0 (mélange de
 * sortie), piloté par le service au premier plan.
 *
 * - [enable] crée l'effet avec la correction demandée par [apply] (ou neutre s'il n'y en a pas).
 * - [apply] et [setBypass] mettent l'effet à jour EN PLACE (gains des bandes et gain d'entrée) tant que
 *   le nombre de bandes ne change pas : pas de coupure. Le mapper produit toujours le même nombre de
 *   bandes, donc l'effet n'est recréé qu'en passant de l'EQ de test à la correction.
 * - Le contournement remet toutes les bandes et le gain d'entrée à 0 dB sans arrêter l'effet : la
 *   latence reste la même et il n'y a ni trou ni clic (désactiver l'effet viderait ses tampons).
 * - [enableTest] : EQ de test du sprint 1 (écran EqTestActivity), seul mode où les sessions annoncées
 *   par les lecteurs reçoivent aussi leur propre effet (sinon la correction s'appliquerait deux fois).
 *
 * Toutes les méthodes sont à appeler sur le thread principal (elles sont aussi synchronisées).
 */
object EqEngine : CorrectionPlayer {
    const val TAG = "JusteSon/EQ"

    /** Traduction profil → bandes, partagée (même taille de FFT que l'effet créé ici). */
    val mapper = DynamicsProcessingMapper()

    /** État d'une méthode : null = pas essayée. */
    data class MethodState(val ok: Boolean, val message: String)

    private val main = Handler(Looper.getMainLooper())
    private val sessions = LinkedHashMap<Int, DynamicsProcessing>()
    private val sessionApps = LinkedHashMap<Int, String>()
    private var global: DynamicsProcessing? = null
    /** Nombre de bandes de l'effet global actuel (pour décider entre mise à jour en place et recréation). */
    private var globalBands = -1

    private val testSettings = DpEqSettings(0f, TestEq.bands().map { DpBand(it.cutoffHz, it.gainDb) })

    /** Correction demandée (null = aucune). */
    @Volatile var requested: DpEqSettings? = null
        private set
    @Volatile var testMode = false
        private set
    @Volatile private var bypass = false

    @Volatile var enabled = false
        private set
    @Volatile var globalState: MethodState? = null
        private set
    @Volatile var lastSessionError: String? = null
        private set

    /** Rappelé (thread principal) à chaque changement d'état. */
    @Volatile var onChange: (() -> Unit)? = null

    override val bypassed: Boolean get() = bypass

    /** Sessions actuellement corrigées (mode test) : (session, application). */
    @Synchronized fun correctedSessions(): List<Pair<Int, String>> = sessions.keys.map { it to (sessionApps[it] ?: "?") }

    private fun notifyChange() { main.post { onChange?.invoke() } }

    // ------------------------------------------------------------------ API de la correction

    @Synchronized override fun apply(settings: DpEqSettings?) {
        requested = settings
        testMode = false
        Log.i(TAG, "correction : ${settings?.let { "${it.bands.size} bandes, entrée ${it.inputGainDb} dB" } ?: "aucune"}")
        if (enabled) push()
    }

    @Synchronized override fun setBypass(bypass: Boolean) {
        if (this.bypass == bypass) return
        this.bypass = bypass
        Log.i(TAG, "contournement : $bypass")
        if (enabled) push()
    }

    /** Crée l'effet global (session 0) avec la correction demandée. Sans effet s'il existe déjà. */
    @Synchronized fun enable() {
        if (enabled && !testMode) return
        val wasTest = testMode
        testMode = false
        enabled = true
        if (wasTest) releaseSessions()
        Log.i(TAG, "correction : activation")
        push()
    }

    /** EQ de test du sprint 1 (coupure de 30 dB au-dessus de 1 kHz), pour l'écran de test. */
    @Synchronized fun enableTest() {
        if (enabled && testMode) return
        testMode = true
        enabled = true
        Log.i(TAG, "EQ de test : activation")
        push()
    }

    @Synchronized fun disable() {
        if (!enabled) return
        enabled = false
        Log.i(TAG, "EQ : désactivation")
        runCatching { global?.release() }
        global = null
        globalBands = -1
        globalState = null
        releaseSessions()
        notifyChange()
    }

    // ------------------------------------------------------------------ réglages effectifs

    /** Ce que l'effet doit appliquer maintenant. */
    private fun effective(): DpEqSettings {
        val base = if (testMode) testSettings else requested
        if (base != null && !bypass) return base
        // Neutre, en gardant le découpage en bandes courant : mise à jour en place possible.
        val layout = base ?: requested ?: mapper.neutral()
        return DpEqSettings(0f, layout.bands.map { it.copy(gainDb = 0f) })
    }

    private fun buildConfig(s: DpEqSettings): DynamicsProcessing.Config {
        val channels = 2
        val config = DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
            channels,
            /* preEqInUse = */ true, s.bands.size,
            /* mbcInUse = */ false, 0,
            /* postEqInUse = */ false, 0,
            /* limiterInUse = */ false,
        )
            // Indispensable : la durée par défaut (10 ms) donne une FFT de 512 points, 94 Hz par case.
            .setPreferredFrameDuration(mapper.frameDurationMs)
            .build()
        config.setPreEqAllChannelsTo(toEq(s))
        config.setInputGainAllChannelsTo(s.inputGainDb)
        return config
    }

    private fun toEq(s: DpEqSettings): DynamicsProcessing.Eq {
        val eq = DynamicsProcessing.Eq(true, true, s.bands.size)
        s.bands.forEachIndexed { i, b -> eq.setBand(i, DynamicsProcessing.EqBand(true, b.cutoffHz, b.gainDb)) }
        return eq
    }

    /** Envoie [effective] à l'effet global : en place si possible, sinon (re)création. */
    private fun push() {
        val s = effective()
        val dp = global
        if (dp != null && globalBands == s.bands.size) {
            try {
                dp.setPreEqAllChannelsTo(toEq(s))
                dp.setInputGainAllChannelsTo(s.inputGainDb)
                notifyChange()
                return
            } catch (t: Throwable) {
                Log.w(TAG, "mise à jour en place impossible, recréation : ${t.javaClass.simpleName}: ${t.message}")
            }
        }
        runCatching { dp?.release() }
        global = null
        globalBands = -1
        try {
            val created = DynamicsProcessing(0, 0, buildConfig(s))
            created.enabled = true
            global = created
            globalBands = s.bands.size
            val msg = "session 0 créée (${s.bands.size} bandes, bloc ${mapper.frameDurationMs} ms), " +
                "enabled=${created.enabled}, hasControl=${created.hasControl()}"
            globalState = MethodState(created.enabled, msg)
            Log.i(TAG, msg)
        } catch (t: Throwable) {
            globalState = MethodState(false, "${t.javaClass.simpleName}: ${t.message}")
            Log.w(TAG, "session 0 : échec ${t.javaClass.simpleName}: ${t.message}")
        }
        notifyChange()
    }

    // ------------------------------------------------------------------ sessions (mode test seulement)

    private fun releaseSessions() {
        sessions.values.forEach { runCatching { it.release() } }
        sessions.clear()
        sessionApps.clear()
    }

    @Synchronized fun onSessionOpened(session: Int, pkg: String?) {
        if (!enabled || !testMode || session <= 0) return
        if (pkg == "io.github.mpastilles.justeson") return
        if (sessions.containsKey(session)) return
        try {
            val dp = DynamicsProcessing(0, session, buildConfig(testSettings))
            dp.enabled = true
            sessions[session] = dp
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
