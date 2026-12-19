// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.eq

import android.media.audiofx.DynamicsProcessing
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import io.github.mpastilles.justeson.correction.CorrectionPlayer
import io.github.mpastilles.justeson.devices.CrossfadePlayer
import io.github.mpastilles.justeson.dsp.DpBand
import io.github.mpastilles.justeson.dsp.DpEqSettings
import io.github.mpastilles.justeson.dsp.DynamicsProcessingMapper
import kotlin.math.abs
import kotlin.math.max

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
 * - [crossfadeTo] (sprint 4) : passage progressif d'un réglage à l'autre (≈ 200 ms) par paliers de
 *   gains en dB ([CrossfadePlan]). Le contournement reste prioritaire : pendant une mesure
 *   d'étalonnage, la nouvelle correction est seulement retenue, l'effet reste neutre.
 * - [switchOutput] (sprint 4) : changement de sortie audio. On GARDE l'effet existant et on fait un
 *   fondu en place (vers le neutre si l'appareil n'a pas de correction). Raison (AOSP,
 *   AudioPolicyManager) : les effets de la session 0 (AUDIO_SESSION_OUTPUT_MIX) sont enregistrés
 *   comme « effets musique » ; à chaque changement de sortie de la musique, la politique appelle
 *   `selectOutputForMusicEffects()`, qui les déplace (`moveEffects`) vers la nouvelle sortie. Le
 *   reconfigurer à la nouvelle fréquence est le travail d'AudioFlinger. Recréer l'effet pendant que
 *   le son passe (par exemple 350 ms sur le haut-parleur entre deux appareils Bluetooth) insérait un
 *   bloc de latence neuf : c'était le clic entendu au premier essai. La recréation ne se fait plus
 *   que si l'effet est mort ou a perdu le contrôle, ou sur demande explicite ET sortie silencieuse.
 *   Vérification sur le téléphone : l'identifiant journalisé (« effet id=… ») doit apparaître, après
 *   la bascule, sous le fil de sortie de l'appareil Bluetooth dans `dumpsys media.audio_flinger`.
 *   La durée de bloc demandée
 *   (153,6 ms) donne une FFT de 8192 points à 44,1/48 kHz et de 16384 à 88,2/96 kHz : la traduction
 *   doit venir de `DynamicsProcessingMapper.forOutput(fréquence)` (via `CorrectionHub.mapperFor`).
 * - [enableTest] : EQ de test du sprint 1 (écran EqTestActivity), seul mode où les sessions annoncées
 *   par les lecteurs reçoivent aussi leur propre effet (sinon la correction s'appliquerait deux fois).
 *
 * Toutes les méthodes sont à appeler sur le thread principal (elles sont aussi synchronisées).
 */
object EqEngine : CorrectionPlayer, CrossfadePlayer {
    const val TAG = "JusteSon/EQ"

    /** Traduction profil → bandes à 48 kHz ; sert ici pour la durée de bloc et le découpage neutre. */
    val mapper = DynamicsProcessingMapper()

    /** Durée d'un palier du fondu (ms). */
    const val FADE_STEP_MS = 25
    private const val MAX_CREATE_RETRIES = 3
    private const val CREATE_RETRY_MS = 700L

    /** État d'une méthode : null = pas essayée. */
    data class MethodState(val ok: Boolean, val message: String)

    private val main = Handler(Looper.getMainLooper())
    private val sessions = LinkedHashMap<Int, DynamicsProcessing>()
    private val sessionApps = LinkedHashMap<Int, String>()
    private var global: DynamicsProcessing? = null
    /** Nombre de bandes de l'effet global actuel (pour décider entre mise à jour en place et recréation). */
    private var globalBands = -1
    /** Derniers réglages réellement écrits dans l'effet global (point de départ d'un fondu). */
    private var lastWritten: DpEqSettings? = null
    /** Génération du fondu en cours : tout palier d'une génération plus ancienne est ignoré. */
    private var fadeGen = 0
    private var createRetries = 0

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
        cancelFade()
        requested = settings
        leaveTestMode()
        Log.i(TAG, "correction : ${describe(settings)}")
        if (enabled) push()
    }

    @Synchronized override fun setBypass(bypass: Boolean) {
        if (this.bypass == bypass) return
        cancelFade()
        this.bypass = bypass
        Log.i(TAG, "contournement : $bypass")
        if (enabled) push()
    }

    /** Fondu vers [settings] (null = neutre). Pendant un contournement, la cible est seulement retenue. */
    @Synchronized override fun crossfadeTo(settings: DpEqSettings?, durationMs: Int) {
        switchInternal(settings, durationMs, recreate = false)
    }

    /**
     * Changement de sortie audio : fondu EN PLACE vers [settings] (l'effet suit la musique, voir
     * l'en-tête). [recreateIfSilent] : recréer l'effet sur la sortie actuelle, à ne demander que si
     * la sortie est silencieuse et qu'une correction est à appliquer (jamais vers « aucune »).
     * Le contournement en cours est conservé.
     */
    @Synchronized fun switchOutput(settings: DpEqSettings?, durationMs: Int = 200, recreateIfSilent: Boolean = false) {
        switchInternal(settings, durationMs, recreate = recreateIfSilent && settings != null)
        global?.let { dp -> Log.i(TAG, "effet id=${runCatching { dp.id }.getOrNull()} conservé après le changement de sortie") }
    }

    private fun switchInternal(settings: DpEqSettings?, durationMs: Int, recreate: Boolean) {
        cancelFade()
        requested = settings
        leaveTestMode()
        Log.i(TAG, "fondu $durationMs ms vers : ${describe(settings)}${if (recreate) " (recréation, sortie silencieuse)" else ""}" +
            if (bypass) " [contourné]" else "")
        if (!enabled) return
        val target = effective()
        val dp = global
        val alive = dp != null && healthy(dp)
        if (recreate || !alive) {
            if (!recreate) Log.w(TAG, "effet ${if (dp == null) "absent" else "mort ou sans contrôle"} : recréation")
            releaseGlobal()
            if (bypass) { create(target); return }
            // Nouvel effet neutre (avec le découpage de la cible), puis fondu vers la cible.
            val start = CrossfadePlan.neutralOf(target)
            if (create(start)) startFade(start, target, durationMs)
            return
        }
        if (bypass) { push(); return }
        startFade(lastWritten ?: CrossfadePlan.neutralOf(target), target, durationMs)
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
        cancelFade()
        testMode = true
        enabled = true
        Log.i(TAG, "EQ de test : activation")
        push()
    }

    @Synchronized fun disable() {
        if (!enabled) return
        cancelFade()
        enabled = false
        Log.i(TAG, "EQ : désactivation")
        releaseGlobal()
        globalState = null
        releaseSessions()
        notifyChange()
    }

    private fun leaveTestMode() {
        if (!testMode) return
        testMode = false
        releaseSessions()
    }

    // ------------------------------------------------------------------ réglages effectifs

    /** Ce que l'effet doit appliquer maintenant. */
    private fun effective(): DpEqSettings {
        val base = if (testMode) testSettings else requested
        if (base != null && !bypass) return base
        // Neutre, en gardant le découpage en bandes courant : mise à jour en place possible.
        val layout = base ?: lastWritten ?: mapper.neutral()
        return CrossfadePlan.neutralOf(layout)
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
        if (writeInPlace(s)) { notifyChange(); return }
        releaseGlobal()
        create(s)
    }

    /** Mise à jour en place ; false si impossible (pas d'effet, nombre de bandes différent, effet mort). */
    private fun writeInPlace(s: DpEqSettings): Boolean {
        val dp = global ?: return false
        if (globalBands != s.bands.size) return false
        return try {
            dp.setPreEqAllChannelsTo(toEq(s))
            dp.setInputGainAllChannelsTo(s.inputGainDb)
            lastWritten = s
            true
        } catch (t: Throwable) {
            Log.w(TAG, "mise à jour en place impossible, recréation : ${t.javaClass.simpleName}: ${t.message}")
            false
        }
    }

    /** L'effet est-il encore vivant et maître du réglage ? (un effet mort lève une exception) */
    private fun healthy(dp: DynamicsProcessing): Boolean =
        runCatching { dp.hasControl() && dp.enabled }.getOrDefault(false)

    private fun releaseGlobal() {
        runCatching { global?.release() }
        global = null
        globalBands = -1
        lastWritten = null
    }

    /** Crée l'effet global avec [s] ; en cas d'échec (serveur audio occupé pendant une bascule), réessaie un peu plus tard. */
    private fun create(s: DpEqSettings): Boolean {
        val t0 = SystemClock.elapsedRealtime()
        try {
            val created = DynamicsProcessing(0, 0, buildConfig(s))
            created.enabled = true
            created.setControlStatusListener { _, granted ->
                Log.i(TAG, "session 0 : contrôle ${if (granted) "rendu" else "perdu (autre appli d'effets ?)"}")
                // Contrôle rendu : on réécrit nos réglages (l'autre appli a pu les changer).
                if (granted) main.post { synchronized(this) { if (enabled && global === created) push() } }
            }
            global = created
            globalBands = s.bands.size
            lastWritten = s
            createRetries = 0
            val msg = "session 0 créée, effet id=${created.id} (${s.bands.size} bandes, bloc ${mapper.frameDurationMs} ms, " +
                "${SystemClock.elapsedRealtime() - t0} ms), enabled=${created.enabled}, hasControl=${created.hasControl()}"
            globalState = MethodState(created.enabled, msg)
            Log.i(TAG, msg)
            notifyChange()
            return true
        } catch (t: Throwable) {
            globalState = MethodState(false, "${t.javaClass.simpleName}: ${t.message}")
            Log.w(TAG, "session 0 : échec ${t.javaClass.simpleName}: ${t.message}")
            if (createRetries < MAX_CREATE_RETRIES) {
                createRetries++
                main.postDelayed({
                    synchronized(this) {
                        if (enabled && global == null) { Log.i(TAG, "session 0 : nouvel essai $createRetries"); push() }
                    }
                }, CREATE_RETRY_MS)
            }
            notifyChange()
            return false
        }
    }

    // ------------------------------------------------------------------ fondu

    private fun cancelFade() { fadeGen++ }

    private fun startFade(from: DpEqSettings, to: DpEqSettings, durationMs: Int) {
        val gen = ++fadeGen
        val plan = CrossfadePlan.steps(from, to, max(1, durationMs / FADE_STEP_MS))
        plan.forEachIndexed { i, s ->
            val last = i == plan.lastIndex
            val run = Runnable { fadeStep(gen, s, last) }
            if (i == 0) main.post(run) else main.postDelayed(run, i.toLong() * FADE_STEP_MS)
        }
    }

    @Synchronized private fun fadeStep(gen: Int, s: DpEqSettings, last: Boolean) {
        if (gen != fadeGen || !enabled) return
        if (!writeInPlace(s)) {
            // Effet perdu ou découpage incompatible en cours de fondu : on va directement à la cible.
            fadeGen++
            push()
            return
        }
        if (last) notifyChange()
    }

    private fun describe(s: DpEqSettings?) = s?.let { "${it.bands.size} bandes, entrée ${it.inputGainDb} dB" } ?: "aucune"

    // ------------------------------------------------------------------ sessions (mode test seulement)

    private fun releaseSessions() {
        sessions.values.forEach { runCatching { it.release() } }
        sessions.clear()
        sessionApps.clear()
    }

    @Synchronized fun onSessionOpened(session: Int, pkg: String?) {
        if (!enabled || !testMode || session <= 0) return
        if (pkg == io.github.mpastilles.justeson.BuildConfig.APPLICATION_ID) return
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

/**
 * Paliers d'un fondu entre deux réglages (pur, testable). Interpolation linéaire EN dB des gains de
 * bandes et du gain d'entrée : chaque palier reste entre les deux réglages (bornes comprises), donc
 * sous 0 dB de réponse si les deux extrémités y sont (pas d'écrêtage pendant le fondu).
 *
 * Si les découpages en bandes diffèrent (autre profil, autre fréquence de mélangeur), on descend
 * d'abord vers le neutre avec l'ancien découpage, puis on monte vers la cible avec le nouveau :
 * au neutre (tous les gains à 0 dB), changer les coupures ne s'entend pas.
 *
 * Remarque : DynamicsProcessing ne prend les nouveaux gains qu'à chaque demi-bloc de FFT (≈ 90 ms) et
 * l'addition-recouvrement lisse déjà chaque changement ; les paliers évitent surtout un saut de
 * plusieurs dB d'un bloc à l'autre.
 */
object CrossfadePlan {
    /** Écart de coupure (Hz) en dessous duquel deux bandes sont considérées identiques. */
    private const val CUTOFF_TOLERANCE_HZ = 0.01f

    fun neutralOf(s: DpEqSettings): DpEqSettings = DpEqSettings(0f, s.bands.map { it.copy(gainDb = 0f) })

    fun sameLayout(a: DpEqSettings, b: DpEqSettings): Boolean =
        a.bands.size == b.bands.size &&
            a.bands.indices.all { abs(a.bands[it].cutoffHz - b.bands[it].cutoffHz) <= CUTOFF_TOLERANCE_HZ }

    /**
     * [count] paliers (au moins 1) menant de [from] (exclu) à [to] (inclus, exactement). Si les
     * nombres de bandes diffèrent, un seul palier : [to] (l'effet devra être recréé).
     */
    fun steps(from: DpEqSettings, to: DpEqSettings, count: Int): List<DpEqSettings> {
        val n = max(1, count)
        if (from.bands.size != to.bands.size) return listOf(to)
        if (sameLayout(from, to)) return (1..n).map { if (it == n) to else lerp(from, to, it.toFloat() / n) }
        // Découpages différents : descente vers le neutre (ancien découpage), puis montée (nouveau).
        val down = max(1, n / 2)
        val up = max(1, n - down)
        val fromNeutral = neutralOf(from)
        val toNeutral = neutralOf(to)
        val first = (1..down).map { if (it == down) fromNeutral else lerp(from, fromNeutral, it.toFloat() / down) }
        val second = (1..up).map { if (it == up) to else lerp(toNeutral, to, it.toFloat() / up) }
        return first + second
    }

    /** Interpolation des gains (dB) avec le découpage de [b]. */
    private fun lerp(a: DpEqSettings, b: DpEqSettings, t: Float): DpEqSettings = DpEqSettings(
        a.inputGainDb + (b.inputGainDb - a.inputGainDb) * t,
        b.bands.indices.map { i -> DpBand(b.bands[i].cutoffHz, a.bands[i].gainDb + (b.bands[i].gainDb - a.bands[i].gainDb) * t) },
    )
}
