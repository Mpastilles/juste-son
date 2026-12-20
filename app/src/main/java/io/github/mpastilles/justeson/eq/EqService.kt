// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.eq

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import io.github.mpastilles.justeson.DeviceActivity
import io.github.mpastilles.justeson.EqTestActivity
import io.github.mpastilles.justeson.MainActivity
import io.github.mpastilles.justeson.R
import io.github.mpastilles.justeson.correction.CorrectionHub
import io.github.mpastilles.justeson.devices.CurrentOutput
import io.github.mpastilles.justeson.devices.DefaultProfileSelector
import io.github.mpastilles.justeson.devices.DeviceHub
import io.github.mpastilles.justeson.devices.DeviceKey
import io.github.mpastilles.justeson.devices.DeviceLogic
import io.github.mpastilles.justeson.devices.DeviceProfile
import io.github.mpastilles.justeson.devices.FileDeviceRegistry
import io.github.mpastilles.justeson.devices.KnownDevice
import io.github.mpastilles.justeson.devices.OutputKind
import io.github.mpastilles.justeson.devices.OutputWatcher
import io.github.mpastilles.justeson.dsp.DpEqSettings

/**
 * Service permanent de bascule (sprint 4), au premier plan (type specialUse).
 *
 * - Surveille la sortie musique ([OutputWatcher], sans sondage), choisit le profil de l'appareil
 *   ([DefaultProfileSelector] sur le registre), le traduit à la fréquence du mélangeur de cette
 *   sortie (`CorrectionHub.mapperFor`, hors du thread principal) et l'applique avec un fondu
 *   (en place, sans recréer l'effet : voir [EqEngine.switchOutput]).
 * - Appareil inconnu : aucune correction, enregistré dans le registre (catégorie à choisir ; activé
 *   par défaut en Bluetooth seulement) et notification « Nouvel appareil » qui ouvre DeviceActivity.
 *   La correction du sprint 3 en attente est d'abord rattachée si le nom correspond (`claimLegacy`).
 * - Notification permanente : « Correction : appareil · profil » ou « Aucune correction pour … »,
 *   actions Désactiver (désactive l'appareil courant) et Changer de profil (ouvre DeviceActivity).
 * - Contournement des mesures (`CorrectionHub.beginMeasure/endMeasure`) : géré par [EqEngine], qui
 *   le conserve même si la sortie change pendant la mesure.
 * - Relancé au démarrage du téléphone par `devices/BootReceiver` (exemption BOOT_COMPLETED des
 *   restrictions de démarrage au premier plan, valable pour specialUse jusqu'à Android 15 inclus).
 * - Écran de test du sprint 1 : intent sans action → EQ de test ; ACTION_STOP le quitte et revient à
 *   la bascule si elle était en marche.
 *
 * Journal `JusteSon/EQ` : chaque bascule avec le temps écoulé depuis l'événement de connexion.
 */
class EqService : Service() {
    /** Langue choisie dans l'app (API 28–32) pour les notifications. */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(io.github.mpastilles.justeson.AppLanguage.wrap(newBase))
    }

    private enum class Mode { NONE, SWITCHING, TEST }

    private val sessionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val session = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, AudioEffect.ERROR_BAD_VALUE)
            val pkg = intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME)
            Log.i(EqEngine.TAG, "broadcast ${intent.action} session=$session pkg=$pkg")
            when (intent.action) {
                AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> EqEngine.onSessionOpened(session, pkg)
                AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION -> EqEngine.onSessionClosed(session, pkg)
            }
        }
    }
    private var sessionsRegistered = false

    private var mode = Mode.NONE
    private val main = Handler(Looper.getMainLooper())
    private var watcher: OutputWatcher? = null
    private var workerThread: HandlerThread? = null
    private var worker: Handler? = null

    /** Numéro de la dernière demande de sélection (thread principal) : seules les plus récentes s'appliquent. */
    private var seq = 0
    private var lastOutput: CurrentOutput? = null
    /** Appareil et réglages actuellement appliqués (thread principal). */
    private var appliedKey: DeviceKey? = null
    private var appliedFingerprint: String? = null
    private var appliedOnce = false

    /** Cache de traductions (thread du travailleur) : empreinte → réglages. */
    private val mapped = object : LinkedHashMap<String, DpEqSettings>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, DpEqSettings>?) = size > 6
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        Log.i(EqEngine.TAG, "service : ${action ?: if (intent == null) "relance par le système" else "EQ de test"}")
        when {
            action == ACTION_SHUTDOWN -> { setWanted(this, false); stopAll(); return START_NOT_STICKY }
            action == ACTION_STOP -> {
                if (mode == Mode.TEST && isWanted(this)) startSwitching()
                else { if (mode == Mode.SWITCHING) setWanted(this, false); stopAll() }
                return if (mode == Mode.SWITCHING) START_STICKY else START_NOT_STICKY
            }
            action == ACTION_DISABLE_DEVICE -> {
                if (!startForegroundCompat(switchingNotification())) return START_NOT_STICKY
                val key = OutputWatcher.decodeKey(intent.getStringExtra(EXTRA_DEVICE_KEY)) ?: lastOutput?.key
                ensureWorker().post {
                    val reg = DeviceHub.registry(this)
                    if (key != null) synchronized(reg) {
                        DefaultProfileSelector.find(key, reg)?.let { reg.save(it.copy(enabled = false)) }
                    }
                    Log.i(EqEngine.TAG, "notification : correction désactivée pour $key")
                    main.post { startSwitching() }
                }
                return START_STICKY
            }
            // Intent sans action : écran de test du sprint 1.
            intent != null && action == null -> { startTest(); return START_NOT_STICKY }
            // Démarrage, rafraîchissement (ACTION_REFRESH de l'interface), relance au boot ou par le système.
            else -> {
                setWanted(this, true)
                startSwitching()
                return START_STICKY
            }
        }
    }

    // ------------------------------------------------------------------ modes

    private fun startTest() {
        if (!startForegroundCompat(testNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)) return
        mode = Mode.TEST
        registerSessions()
        EqEngine.enableTest()
    }

    /** Passe (ou reste) en bascule automatique et réévalue la sortie tout de suite. */
    private fun startSwitching() {
        if (!startForegroundCompat(switchingNotification())) return
        val wasTest = mode == Mode.TEST
        mode = Mode.SWITCHING
        EqEngine.enable()
        if (wasTest) { appliedKey = null; appliedFingerprint = null; appliedOnce = false }
        val w = watcher
        if (w == null) {
            watcher = OutputWatcher(this) { out, eventMs -> onOutput(out, eventMs, force = false) }.also { it.start() }
        } else {
            // Profil ou registre modifié : on relit tout, même si la sortie est la même.
            onOutput(w.read(), SystemClock.elapsedRealtime(), force = true)
        }
    }

    private fun stopAll() {
        mode = Mode.NONE
        watcher?.stop()
        watcher = null
        EqEngine.disable()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (sessionsRegistered) { runCatching { unregisterReceiver(sessionReceiver) }; sessionsRegistered = false }
        watcher?.stop()
        watcher = null
        workerThread?.quitSafely()
        workerThread = null
        worker = null
        EqEngine.disable()
        super.onDestroy()
    }

    private fun registerSessions() {
        if (sessionsRegistered) return
        // ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION est un broadcast implicite : receiver dynamique obligatoire.
        val filter = IntentFilter().apply {
            addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
            addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(sessionReceiver, filter, RECEIVER_EXPORTED)
        else registerReceiver(sessionReceiver, filter)
        sessionsRegistered = true
        Log.i(EqEngine.TAG, "receiver de sessions enregistré")
    }

    private fun ensureWorker(): Handler {
        worker?.let { return it }
        val t = HandlerThread("JusteSon/switch").apply { start() }
        workerThread = t
        return Handler(t.looper).also { worker = it }
    }

    // ------------------------------------------------------------------ bascule

    /** Résultat d'une sélection, calculé hors du thread principal. */
    private class Selection(
        val output: CurrentOutput?,
        val device: KnownDevice?,
        val profile: DeviceProfile?,
        val settings: DpEqSettings?,
        val fingerprint: String?,
        val isNew: Boolean,
        val mapMs: Long,
    )

    private fun onOutput(output: CurrentOutput?, eventMs: Long, force: Boolean) {
        lastOutput = output
        if (mode != Mode.SWITCHING) return
        val my = ++seq
        ensureWorker().post {
            val sel = runCatching { select(output) }.getOrElse {
                Log.w(EqEngine.TAG, "bascule : sélection impossible ($it), aucune correction")
                Selection(output, null, null, null, null, false, 0)
            }
            main.post { if (my == seq && mode == Mode.SWITCHING) applySelection(sel, eventMs, force) }
        }
    }

    /** Thread du travailleur : registre (fichier), découverte, traduction. */
    private fun select(output: CurrentOutput?): Selection {
        if (output == null) return Selection(null, null, null, null, null, false, 0)
        val reg = DeviceHub.registry(this)
        var isNew = false
        synchronized(reg) {
            // Appareil enregistré sous son adresse masquée (avant l'autorisation Bluetooth) : fusionné dans l'appareil réel.
            DeviceLogic.mergeAnonymized(output.key, output.name, reg.all())?.let { m ->
                m.remove.forEach { reg.remove(it) }
                reg.save(m.save)
                Log.i(EqEngine.TAG, "appareil à adresse masquée fusionné : ${output.name} (${m.remove.size} entrée(s))")
            }
            // Correction du sprint 3 en attente : rattachée à l'enceinte qui porte le nom mesuré.
            (reg as? FileDeviceRegistry)?.claimLegacy(output.key, output.name)
            if (DefaultProfileSelector.find(output.key, reg) == null) {
                reg.save(DefaultProfileSelector.newDevice(output, System.currentTimeMillis()))
                isNew = true
                Log.i(EqEngine.TAG, "nouvel appareil enregistré : ${output.name} [${OutputWatcher.encodeKey(output.key)}]")
            }
        }
        val device = DefaultProfileSelector.find(output.key, reg)
        val profile = DefaultProfileSelector.select(output, reg)
            ?: return Selection(output, device, null, null, null, isNew, 0)
        val c = profile.correction
        val fp = "${profile.id}|${c.profile}|${c.intensity}|${output.sampleRateHz}"
        val t0 = SystemClock.elapsedRealtime()
        val settings = mapped[fp] ?: CorrectionHub.mapperFor(output.sampleRateHz).map(c.profile, c.intensity).also { mapped[fp] = it }
        return Selection(output, device, profile, settings, fp, isNew, SystemClock.elapsedRealtime() - t0)
    }

    private fun applySelection(sel: Selection, eventMs: Long, force: Boolean) {
        val key = sel.output?.key
        val keyChanged = !appliedOnce || key != appliedKey
        val same = !keyChanged && sel.fingerprint == appliedFingerprint
        // Même appareil et mêmes réglages (relecture, nom qui change…) : rien à refaire sur le son.
        if (!same) {
            if (keyChanged) {
                // Fondu en place ; recréation seulement si demandée (RECREATE_ON_OUTPUT_CHANGE) ET que rien ne joue.
                val silent = RECREATE_ON_OUTPUT_CHANGE &&
                    runCatching { !getSystemService(AudioManager::class.java).isMusicActive }.getOrDefault(false)
                EqEngine.switchOutput(sel.settings, FADE_MS, recreateIfSilent = silent)
            } else {
                EqEngine.crossfadeTo(sel.settings, FADE_MS)
            }
        } else if (force) {
            Log.d(EqEngine.TAG, "bascule : réglages inchangés")
        }
        appliedOnce = true
        appliedKey = key
        appliedFingerprint = sel.fingerprint
        val elapsed = SystemClock.elapsedRealtime() - eventMs
        if (!same) {
            Log.i(
                EqEngine.TAG,
                "bascule : ${sel.output?.name ?: "aucune sortie"}" +
                    (sel.output?.let { " [${OutputWatcher.encodeKey(it.key)}] ${it.sampleRateHz} Hz" } ?: "") +
                    " → ${sel.profile?.name ?: "aucune correction"}" +
                    "${if (sel.device != null && !sel.device.enabled) " (appareil désactivé)" else ""}, " +
                    "$elapsed ms après l'événement (traduction ${sel.mapMs} ms, fondu ${FADE_MS} ms en plus)" +
                    if (EqEngine.bypassed) " [contourné : mesure en cours]" else "",
            )
        }
        status = Status(sel.output, sel.device, sel.profile)
        notifyManager().notify(NOTIF_ID, switchingNotification())
        if (sel.isNew && sel.output != null && sel.output.key.kind != OutputKind.BUILTIN_SPEAKER) postNewDevice(sel.output)
    }

    // ------------------------------------------------------------------ notifications

    private fun notifyManager() = getSystemService(NotificationManager::class.java)

    private fun ensureChannels() {
        val nm = notifyManager()
        nm.createNotificationChannel(NotificationChannel(CHANNEL_CORRECTION, getString(R.string.eng_channel_switch), NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CHANNEL_NEW, getString(R.string.eng_channel_new), NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CHANNEL_TEST, getString(R.string.eq_channel), NotificationManager.IMPORTANCE_LOW))
    }

    private val piFlags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    private fun deviceIntent(key: DeviceKey?): Intent =
        if (key == null) Intent(this, MainActivity::class.java)
        else Intent(this, DeviceActivity::class.java)
            .putExtra(EXTRA_DEVICE_KEY, OutputWatcher.encodeKey(key))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    private fun switchingNotification(): Notification {
        ensureChannels()
        val s = status
        val name = s.device?.name ?: s.output?.name ?: getString(R.string.eng_no_output)
        val title = if (s.profile != null) getString(R.string.eng_notif_on, name, s.profile.name)
        else getString(R.string.eng_notif_off, name)
        val key = s.output?.key
        val open = PendingIntent.getActivity(this, 10, deviceIntent(key), piFlags)
        val b = Notification.Builder(this, CHANNEL_CORRECTION)
            .setSmallIcon(R.drawable.ic_stat_eq)
            .setContentTitle(title)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
        if (EqEngine.bypassed) b.setContentText(getString(R.string.eng_notif_bypass))
        if (s.profile != null && key != null) {
            val disable = Intent(this, EqService::class.java).setAction(ACTION_DISABLE_DEVICE)
                .putExtra(EXTRA_DEVICE_KEY, OutputWatcher.encodeKey(key))
            val pi = PendingIntent.getForegroundService(this, 11, disable, piFlags)
            b.addAction(Notification.Action.Builder(null, getString(R.string.eng_action_disable), pi).build())
        }
        if (key != null) {
            val change = PendingIntent.getActivity(this, 12, deviceIntent(key), piFlags)
            b.addAction(Notification.Action.Builder(null, getString(R.string.eng_action_change), change).build())
        }
        run {
            val pause = PendingIntent.getService(this, 13, Intent(this, EqService::class.java).setAction(ACTION_SHUTDOWN), piFlags)
            b.addAction(Notification.Action.Builder(null, getString(R.string.eng_action_pause), pause).build())
        }
        return b.build()
    }

    private fun testNotification(): Notification {
        ensureChannels()
        val open = PendingIntent.getActivity(this, 0, Intent(this, EqTestActivity::class.java), piFlags)
        val stop = PendingIntent.getService(this, 1, Intent(this, EqService::class.java).setAction(ACTION_STOP), piFlags)
        return Notification.Builder(this, CHANNEL_TEST)
            .setSmallIcon(R.drawable.ic_stat_eq)
            .setContentTitle(getString(R.string.eq_notif_title))
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.eq_notif_disable), stop).build())
            .build()
    }

    private fun postNewDevice(output: CurrentOutput) {
        ensureChannels()
        val id = NOTIF_NEW_BASE + (OutputWatcher.encodeKey(output.key).hashCode() and 0xffff)
        val pi = PendingIntent.getActivity(this, id, deviceIntent(output.key), piFlags)
        val n = Notification.Builder(this, CHANNEL_NEW)
            .setSmallIcon(R.drawable.ic_stat_eq)
            .setContentTitle(getString(R.string.eng_new_title, output.name))
            .setContentText(getString(R.string.eng_new_text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        notifyManager().notify(id, n)
    }

    /** startForeground protégé : false (et arrêt) si le système refuse (démarrage depuis l'arrière-plan). */
    private fun startForegroundCompat(n: Notification, type: Int = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE): Boolean = try {
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF_ID, n, type) else startForeground(NOTIF_ID, n)
        true
    } catch (t: Throwable) {
        Log.w(EqEngine.TAG, "service : premier plan refusé (${t.javaClass.simpleName}: ${t.message})")
        stopSelf()
        false
    }

    /** État visible de la bascule (pour l'interface). */
    data class Status(val output: CurrentOutput?, val device: KnownDevice?, val profile: DeviceProfile?)

    companion object {
        const val ACTION_STOP = "io.github.mpastilles.justeson.EQ_STOP"
        /** Démarre la bascule automatique (et réévalue). Ancien nom conservé pour `CorrectionHub.startService`. */
        const val ACTION_CORRECTION = "io.github.mpastilles.justeson.EQ_CORRECTION"
        /** Réapplique le profil de la sortie courante (registre modifié). Même valeur que `DeviceActions.ACTION_REFRESH`. */
        const val ACTION_REFRESH = "io.github.mpastilles.justeson.REFRESH"
        /** Relance au démarrage du téléphone (BootReceiver). */
        const val ACTION_BOOT = "io.github.mpastilles.justeson.EQ_BOOT"
        /** Arrête la bascule automatique (plus de relance au démarrage). */
        const val ACTION_SHUTDOWN = "io.github.mpastilles.justeson.EQ_SHUTDOWN"
        /** Bouton « Désactiver » de la notification : désactive l'appareil de l'extra [EXTRA_DEVICE_KEY]. */
        const val ACTION_DISABLE_DEVICE = "io.github.mpastilles.justeson.EQ_DISABLE_DEVICE"
        /** Ancien bouton de la notification du sprint 3 : traité comme « désactiver l'appareil courant ». */
        const val ACTION_DISABLE_CORRECTION = ACTION_DISABLE_DEVICE
        const val EXTRA_DEVICE_KEY = "device_key"

        const val FADE_MS = 200
        /**
         * Recréer l'effet session 0 à chaque changement d'appareil (sortie silencieuse seulement).
         * Désactivé : l'effet suit la musique d'une sortie à l'autre (AOSP, selectOutputForMusicEffects).
         * À passer à true seulement si `dumpsys media.audio_flinger` montre l'effet resté sur l'ancienne sortie.
         */
        const val RECREATE_ON_OUTPUT_CHANGE = false
        private const val NOTIF_ID = 1
        private const val NOTIF_NEW_BASE = 1000
        private const val CHANNEL_TEST = "eq"
        private const val CHANNEL_CORRECTION = "correction"
        private const val CHANNEL_NEW = "new_device"
        private const val PREFS = "engine"
        private const val PREF_WANTED = "switching_wanted"

        /** Dernier état appliqué (thread principal). */
        @Volatile var status: Status = Status(null, null, null)
            private set

        /**
         * Interrupteur général (sprint 7, demande de Mathias) : en pause, aucune correction, pas de
         * notification, et rien ne relance le service (ouverture de l’app, réglages, démarrage du téléphone).
         */
        fun isPaused(context: Context): Boolean {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return prefs.contains(PREF_WANTED) && !prefs.getBoolean(PREF_WANTED, false)
        }

        /** Sort de la pause et relance la bascule automatique. */
        fun resume(context: Context) {
            setWanted(context, true)
            start(context)
        }

        /** Démarre (ou rafraîchit) la bascule automatique ; sans effet en pause. */
        fun start(context: Context) {
            if (isPaused(context)) return
            runCatching { context.startForegroundService(Intent(context, EqService::class.java).setAction(ACTION_REFRESH)) }
                .onFailure { Log.w(EqEngine.TAG, "service : démarrage refusé ($it)") }
        }

        /** Arrête la bascule automatique et sa relance au démarrage. */
        fun shutdown(context: Context) {
            runCatching { context.startService(Intent(context, EqService::class.java).setAction(ACTION_SHUTDOWN)) }
        }

        fun isWanted(context: Context): Boolean =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(PREF_WANTED, false)

        private fun setWanted(context: Context, wanted: Boolean) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(PREF_WANTED, wanted).apply()
        }

        /**
         * Relance au démarrage : si la bascule était en marche, ou (jamais réglée) si au moins un
         * appareil a une correction active.
         */
        fun shouldStartAtBoot(context: Context): Boolean {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (prefs.contains(PREF_WANTED)) return prefs.getBoolean(PREF_WANTED, false)
            return runCatching { DeviceHub.registry(context).all().any { it.enabled && it.activeProfile != null } }.getOrDefault(false)
        }
    }
}
