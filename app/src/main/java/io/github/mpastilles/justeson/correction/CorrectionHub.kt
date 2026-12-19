// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.correction

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.AudioTrack
import android.util.Log
import io.github.mpastilles.justeson.dsp.AndroidEqMapper
import io.github.mpastilles.justeson.dsp.DynamicsProcessingMapper
import io.github.mpastilles.justeson.eq.EqEngine
import io.github.mpastilles.justeson.eq.EqService

/**
 * Point d'assemblage de la correction : stockage, moteur, traduction et vérification.
 * Les trois « POINTS D'INTÉGRATION » ci-dessous sont les seuls endroits à brancher sur le moteur acoustique.
 */
object CorrectionHub {
    // === POINTS D'INTÉGRATION (moteur acoustique) ===

    /**
     * Traduction profil → bandes DynamicsProcessing (moteur acoustique), à la fréquence réelle du
     * mélangeur de sortie : 44,1 kHz en Bluetooth A2DP sur le téléphone de test, 48 kHz sur le
     * haut-parleur. Une erreur de fréquence décalerait tous les bords de bandes (9 % entre les deux).
     */
    val mapper: AndroidEqMapper get() = mapperFor(outputSampleRate())

    private val mappers = HashMap<Int, AndroidEqMapper>()

    @Synchronized fun mapperFor(rate: Int): AndroidEqMapper = mappers.getOrPut(rate) { DynamicsProcessingMapper.forOutput(rate) /* FFT de 16384 points à 88,2/96 kHz (sprint 4, moteur) */ }

    /** Fréquence du mélangeur de la sortie musique actuelle (48 kHz si inconnue). */
    fun outputSampleRate(): Int =
        runCatching { AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC) }.getOrNull()
            ?.takeIf { it in 8_000..192_000 } ?: 48_000

    /** Analyse de la mesure de vérification (moteur acoustique). */
    val verifier: VerificationAnalyzer get() = DefaultVerificationAnalyzer(mapper)

    /** Application au son (thread principal). */
    val player: CorrectionPlayer get() = EqEngine

    // === Fin des points d'intégration ===

    fun store(context: Context): CorrectionStore = FileCorrectionStore.of(context.applicationContext)

    /** Envoie la correction (active) au moteur ; null ou inactive = aucune correction. */
    fun applyNow(c: Correction?) {
        val rate = outputSampleRate()
        Log.i(EqEngine.TAG, "correction : mélangeur à $rate Hz")
        player.apply(if (c != null && c.active) mapperFor(rate).map(c.profile, c.intensity) else null)
    }

    // Réglages en direct (curseur, édition) : la traduction prend ≈ 140 ms sur le téléphone de test,
    // elle se fait donc hors du thread principal ; seule la dernière demande compte.
    private val worker by lazy { android.os.HandlerThread("JusteSon/map").apply { start() } }
    private val workerHandler by lazy { android.os.Handler(worker.looper) }
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    @Volatile private var pending: Correction? = null
    @Volatile private var pendingSeq = 0

    /** Comme [applyNow], mais calculé en arrière-plan ; les demandes rapprochées sont fusionnées. */
    fun applyLive(c: Correction) {
        pending = c
        ++pendingSeq
        workerHandler.post {
            // Traite toujours la demande la plus récente ; rien à faire si elle est déjà traitée.
            val target = pendingSeq
            if (target <= computedSeq) return@post
            computedSeq = target
            val todo = pending ?: return@post
            val settings = if (todo.active) mapperFor(outputSampleRate()).map(todo.profile, todo.intensity) else null
            mainHandler.post { player.apply(settings) }
        }
    }
    @Volatile private var computedSeq = 0

    /** Démarre (ou rafraîchit) le service qui applique la correction enregistrée. */
    fun startService(context: Context) {
        if (EqService.isPaused(context)) return  // interrupteur général en pause
        context.startForegroundService(Intent(context, EqService::class.java).setAction(EqService.ACTION_CORRECTION))
    }

    fun stopService(context: Context) {
        context.startService(Intent(context, EqService::class.java).setAction(EqService.ACTION_STOP))
    }

    /** Relance le service si une correction active est enregistrée mais que le moteur ne tourne plus. */
    fun ensureRunning(context: Context, c: Correction?) {
        if (c != null && c.active && !EqEngine.enabled) runCatching { startService(context) }
    }

    // Contournement pendant les mesures : la mesure d'étalonnage voit l'enceinte sans correction,
    // la mesure de vérification la voit corrigée.
    private var bypassBeforeMeasure: Boolean? = null

    /** À appeler avant de jouer un son de mesure. */
    fun beginMeasure(verifying: Boolean) {
        if (bypassBeforeMeasure == null) bypassBeforeMeasure = player.bypassed
        player.setBypass(!verifying)
    }

    /** À appeler quand le son de mesure est terminé ou interrompu (sans effet si rien n'a commencé). */
    fun endMeasure() {
        bypassBeforeMeasure?.let { player.setBypass(it) }
        bypassBeforeMeasure = null
    }
}
