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
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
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
import io.github.mpastilles.justeson.JusteSonApp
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
import io.github.mpastilles.justeson.devices.SleepPolicy
import io.github.mpastilles.justeson.safety.OutputGuard
import io.github.mpastilles.justeson.dsp.DpEqSettings

/**
 * Switching service (sprint 4), in the foreground (specialUse type). It stops when no connected device has a
 * correction and no screen of the app is shown; a Bluetooth connection wakes it (D74, `devices/SleepPolicy`).
 *
 * - Monitors the music output ([OutputWatcher], without polling), chooses the device's profile
 *   ([DefaultProfileSelector] on the registry), translates it at the mixer rate of this
 *   output (`CorrectionHub.mapperFor`, off the main thread) and applies it with a fade
 *   (in place, without recreating the effect: see [EqEngine.switchOutput]).
 * - Unknown device: no correction, saved in the registry (category to choose; enabled
 *   by default for Bluetooth only) and a "New device" notification that opens the home screen, where its type is chosen (D73).
 *   The pending sprint 3 correction is attached first if the name matches (`claimLegacy`).
 * - Permanent notification: "Correction: device · profile" or "No correction for …",
 *   actions Disable (disables the current device) and Change profile (opens DeviceActivity).
 * - Bypass during measurements (`CorrectionHub.beginMeasure/endMeasure`): handled by [EqEngine], which
 *   keeps it even if the output changes during the measurement.
 * - Restarted at phone boot by `devices/BootReceiver` (BOOT_COMPLETED exemption from the
 *   foreground start restrictions, valid for specialUse up to Android 15 included).
 * - Sprint 1 test screen: intent without action → test EQ; ACTION_STOP leaves it and goes back to
 *   switching if it was running.
 *
 * Log `JusteSon/EQ`: each switch with the time elapsed since the connection event.
 */
class EqService : Service() {
    /** Language chosen in the app (API 28–32) for the notifications. */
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
    private var journal: ConnectionJournal? = null
    private var workerThread: HandlerThread? = null
    private var worker: Handler? = null

    /** Latest start request: the service only sleeps if no newer one is on its way. */
    private var lastStartId = 0
    private val sleepCheck = Runnable { sleepIfIdle() }
    /** A connection or disconnection may make the service useless, even if the output that plays does not change. */
    private val devicesChanged = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = scheduleSleepCheck()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = scheduleSleepCheck()
    }

    /** Number of the latest selection request (main thread): only the most recent ones apply. */
    private var seq = 0
    private var lastOutput: CurrentOutput? = null
    /** Device and settings currently applied (main thread). */
    private var appliedKey: DeviceKey? = null
    private var appliedFingerprint: String? = null
    private var appliedOnce = false

    /** Translation cache (worker thread): fingerprint → settings. */
    private val mapped = object : LinkedHashMap<String, DpEqSettings>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, DpEqSettings>?) = size > 6
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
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
            // Intent without action: sprint 1 test screen.
            intent != null && action == null -> { startTest(); return START_NOT_STICKY }
            // Refresh sent before a pause and handled after it: the pause wins. startForeground is still
            // called, as startForegroundService requires, then everything stops.
            action == ACTION_REFRESH && isPaused(this) -> {
                if (startForegroundCompat(switchingNotification())) stopAll()
                return START_NOT_STICKY
            }
            // Start, refresh (ACTION_REFRESH from the interface), restart at boot or by the system.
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

    /** Switches to (or stays in) automatic switching and re-evaluates the output right away. */
    private fun startSwitching() {
        if (!startForegroundCompat(switchingNotification())) return
        val wasTest = mode == Mode.TEST
        mode = Mode.SWITCHING
        running = true
        instance = this
        EqEngine.enable()
        if (wasTest) { appliedKey = null; appliedFingerprint = null; appliedOnce = false }
        val w = watcher
        if (w == null) {
            journal = ConnectionJournal(this).also { it.start() }
            watcher = OutputWatcher(this) { out, eventMs -> onOutput(out, eventMs, force = false) }.also { it.start() }
            getSystemService(AudioManager::class.java).registerAudioDeviceCallback(devicesChanged, main)
        } else {
            // Profile or registry modified: everything is read again, even if the output is the same.
            onOutput(w.read(), SystemClock.elapsedRealtime(), force = true)
        }
    }

    /** Checks again in [IDLE_MS] whether the service is still useful; a new event starts the delay again. */
    private fun scheduleSleepCheck() {
        main.removeCallbacks(sleepCheck)
        if (mode == Mode.SWITCHING) main.postDelayed(sleepCheck, IDLE_MS)
    }

    /** D74: nothing to correct and no screen shown: stops everything, without touching the main switch. */
    private fun sleepIfIdle() {
        if (mode != Mode.SWITCHING || JusteSonApp.visibleScreens > 0) return  // checked again when the last screen closes
        if (EqEngine.bypassed) { scheduleSleepCheck(); return }  // measurement in progress
        ensureWorker().post {
            val idle = runCatching {
                SleepPolicy.canSleep(DeviceHub.registry(this).all(), OutputWatcher.connected(this), OutputGuard.hasBluetoothPermission(this))
            }.getOrDefault(false)
            main.post {
                // stopSelfResult: false if a start request came in the meantime; it is then handled normally.
                if (!idle || mode != Mode.SWITCHING || JusteSonApp.visibleScreens > 0 || !stopSelfResult(lastStartId)) return@post
                Log.i(EqEngine.TAG, "service : rien à corriger, arrêt jusqu'à la prochaine connexion")
                ConnectionLog.shared.add("asleep: nothing to correct")
                EqEngine.apply(null)  // nothing left over for the next start
                status = Status(null, null, null)
                stopAll()
            }
        }
    }

    private fun stopAll() {
        mode = Mode.NONE
        release()
        journal?.stop()
        journal = null
        watcher?.stop()
        watcher = null
        EqEngine.disable()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** No longer switching: sleep check and device callback removed. */
    private fun release() {
        main.removeCallbacks(sleepCheck)
        runCatching { getSystemService(AudioManager::class.java).unregisterAudioDeviceCallback(devicesChanged) }
        if (instance === this) { instance = null; running = false }
    }

    override fun onDestroy() {
        release()
        if (sessionsRegistered) { runCatching { unregisterReceiver(sessionReceiver) }; sessionsRegistered = false }
        journal?.stop()
        journal = null
        watcher?.stop()
        watcher = null
        workerThread?.quitSafely()
        workerThread = null
        worker = null
        EqEngine.disable()
        super.onDestroy()
    }

    // API 33+: RECEIVER_EXPORTED is given. The branch without flag only runs on API 28–32, where the flag
    // does not exist yet; lint does not take the version test into account.
    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag")
    private fun registerSessions() {
        if (sessionsRegistered) return
        // ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION is an implicit broadcast: dynamic receiver required.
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

    // ------------------------------------------------------------------ switching

    /** Result of a selection, computed off the main thread. */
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
        if (!force) {
            val name = output?.key?.let { if (it.kind == OutputKind.BLUETOOTH) ConnectionLog.shared.alias(it.address) else it.kind.name }
            ConnectionLog.shared.add("output shown: ${name ?: "none"}${output?.let { " ${it.sampleRateHz} Hz" } ?: ""}")
        }
        val my = ++seq
        ensureWorker().post {
            val sel = runCatching { select(output) }.getOrElse {
                Log.w(EqEngine.TAG, "bascule : sélection impossible ($it), aucune correction")
                Selection(output, null, null, null, null, false, 0)
            }
            main.post { if (my == seq && mode == Mode.SWITCHING) applySelection(sel, eventMs, force) }
        }
    }

    /** Worker thread: registry (file), discovery, translation. */
    private fun select(output: CurrentOutput?): Selection {
        if (output == null) return Selection(null, null, null, null, null, false, 0)
        val reg = DeviceHub.registry(this)
        // Masked-address entry merged, sprint 3 correction attached, unknown device saved (shared with the device list).
        val found = DeviceLogic.discover(output, reg, System.currentTimeMillis())
        val isNew = found.isNew
        if (found.merged > 0) Log.i(EqEngine.TAG, "appareil à adresse masquée fusionné : ${output.name} (${found.merged} entrée(s))")
        if (isNew) Log.i(EqEngine.TAG, "nouvel appareil enregistré : ${output.name} [${OutputWatcher.encodeKey(output.key)}]")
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
        // Same device and same settings (re-read, name that changes…): nothing to redo on the sound. Except on
        // an explicit refresh ([force]): a live preview (CorrectionHub.applyLive) may have changed the sound
        // without the service knowing, so the saved profile is always applied again.
        val same = !force && !keyChanged && sel.fingerprint == appliedFingerprint
        if (!same) {
            val music = runCatching { getSystemService(AudioManager::class.java).isMusicActive }.getOrDefault(false)
            // A refresh that changes nothing (each return to the home screen) is not noted: it would push the connection
            // events out of the history (D71).
            if (keyChanged || sel.fingerprint != appliedFingerprint) ConnectionLog.shared.add("correction: ${if (sel.settings != null) "on" else "none"}${if (force) " (refresh)" else ""}, music ${if (music) "playing" else "silent"}")
            if (keyChanged) {
                // Fade in place; recreation only if requested (RECREATE_ON_OUTPUT_CHANGE) AND nothing is playing.
                val silent = RECREATE_ON_OUTPUT_CHANGE &&
                    runCatching { !getSystemService(AudioManager::class.java).isMusicActive }.getOrDefault(false)
                EqEngine.switchOutput(sel.settings, FADE_MS, recreateIfSilent = silent)
            } else {
                EqEngine.crossfadeTo(sel.settings, FADE_MS)
            }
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
        if (sel.settings == null) scheduleSleepCheck()
    }

    // ------------------------------------------------------------------ notifications

    private fun notifyManager() = getSystemService(NotificationManager::class.java)

    /** Languages in which the channels were last named; null: not created yet by this service. */
    private var channelLocales: android.os.LocaleList? = null

    /** Creates the channels once per service life, and again if the language changed: their names follow it. */
    private fun ensureChannels() {
        val locales = resources.configuration.locales
        if (locales == channelLocales) return
        val nm = notifyManager()
        nm.createNotificationChannel(NotificationChannel(CHANNEL_CORRECTION, getString(R.string.eng_channel_switch), NotificationManager.IMPORTANCE_LOW))
        // LOW = shown without a sound (D69): it lands on the connection sound of the device itself. Android also lowers the
        // channel of an app already installed, unless the user has changed its settings.
        nm.createNotificationChannel(NotificationChannel(CHANNEL_NEW, getString(R.string.eng_channel_new), NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CHANNEL_TEST, getString(R.string.eq_channel), NotificationManager.IMPORTANCE_LOW))
        channelLocales = locales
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
        val id = newDeviceNotifId(output.key)
        val home = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pi = PendingIntent.getActivity(this, id, home, piFlags)
        val n = Notification.Builder(this, CHANNEL_NEW)
            .setSmallIcon(R.drawable.ic_stat_eq)
            .setContentTitle(getString(R.string.eng_new_title, output.name))
            .setContentText(getString(R.string.eng_new_text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        ConnectionLog.shared.add("new device notification (silent)")
        notifyManager().notify(id, n)
    }

    /** Protected startForeground: false (and stop) if the system refuses (start from the background). */
    private fun startForegroundCompat(n: Notification, type: Int = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE): Boolean = try {
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF_ID, n, type) else startForeground(NOTIF_ID, n)
        true
    } catch (t: Throwable) {
        Log.w(EqEngine.TAG, "service : premier plan refusé (${t.javaClass.simpleName}: ${t.message})")
        stopSelf()
        false
    }

    /** Visible state of the switching (for the interface). */
    data class Status(val output: CurrentOutput?, val device: KnownDevice?, val profile: DeviceProfile?)

    companion object {
        const val ACTION_STOP = "io.github.mpastilles.justeson.EQ_STOP"
        /** Starts automatic switching (and re-evaluates). Old name kept for `CorrectionHub.startService`. */
        const val ACTION_CORRECTION = "io.github.mpastilles.justeson.EQ_CORRECTION"
        /** Reapplies the profile of the current output (registry modified). Same value as `DeviceActions.ACTION_REFRESH`. */
        const val ACTION_REFRESH = "io.github.mpastilles.justeson.REFRESH"
        /** Restart at phone boot (BootReceiver). */
        const val ACTION_BOOT = "io.github.mpastilles.justeson.EQ_BOOT"
        /** Stops automatic switching (no more restart at boot). */
        const val ACTION_SHUTDOWN = "io.github.mpastilles.justeson.EQ_SHUTDOWN"
        /** "Disable" button of the notification: disables the device of the extra [EXTRA_DEVICE_KEY]. */
        const val ACTION_DISABLE_DEVICE = "io.github.mpastilles.justeson.EQ_DISABLE_DEVICE"
        /** Old button of the sprint 3 notification: handled as "disable the current device". */
        const val ACTION_DISABLE_CORRECTION = ACTION_DISABLE_DEVICE
        const val EXTRA_DEVICE_KEY = "device_key"

        const val FADE_MS = 200
        /** Time without any event before the service checks whether it can stop: a Bluetooth connection settles in a few seconds. */
        private const val IDLE_MS = 20_000L

        /** Automatic switching running in this process (main thread writes). */
        @Volatile var running = false
            private set
        private var instance: EqService? = null

        /** The last screen of the app has closed: the service stops soon if there is nothing to correct (main thread). */
        fun sleepSoon() { instance?.scheduleSleepCheck() }

        /**
         * Recreate the session 0 effect on each device change (silent output only).
         * Disabled: the effect follows the music from one output to another (AOSP, selectOutputForMusicEffects).
         * To set to true only if `dumpsys media.audio_flinger` shows the effect stuck on the old output.
         */
        const val RECREATE_ON_OUTPUT_CHANGE = false
        private const val NOTIF_ID = 1
        private const val NOTIF_NEW_BASE = 1000

        private fun newDeviceNotifId(key: DeviceKey): Int = NOTIF_NEW_BASE + (OutputWatcher.encodeKey(key).hashCode() and 0xffff)

        /** The type of this new device has been chosen: its notification has nothing left to say. */
        fun cancelNewDevice(context: Context, key: DeviceKey) =
            context.getSystemService(NotificationManager::class.java).cancel(newDeviceNotifId(key))

        private const val CHANNEL_TEST = "eq"
        private const val CHANNEL_CORRECTION = "correction"
        private const val CHANNEL_NEW = "new_device"
        private const val PREFS = "engine"
        private const val PREF_WANTED = "switching_wanted"

        /** Last applied state (main thread). */
        @Volatile var status: Status = Status(null, null, null)
            private set

        /**
         * Main switch (sprint 7, Mathias's request): when paused, no correction, no
         * notification, and nothing restarts the service (opening the app, settings, phone boot).
         */
        fun isPaused(context: Context): Boolean {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return prefs.contains(PREF_WANTED) && !prefs.getBoolean(PREF_WANTED, false)
        }

        /** Leaves the pause and restarts automatic switching. */
        fun resume(context: Context) {
            setWanted(context, true)
            start(context)
        }

        /** Starts (or refreshes) automatic switching; no effect when paused. */
        fun start(context: Context) {
            if (isPaused(context)) return
            runCatching { context.startForegroundService(Intent(context, EqService::class.java).setAction(ACTION_REFRESH)) }
                .onFailure { Log.w(EqEngine.TAG, "service : démarrage refusé ($it)") }
        }

        /** Stops automatic switching and its restart at boot. */
        fun shutdown(context: Context) {
            // Written right away: a refresh already queued must find the pause (it used to undo it).
            setWanted(context, false)
            runCatching { context.startService(Intent(context, EqService::class.java).setAction(ACTION_SHUTDOWN)) }
        }

        fun isWanted(context: Context): Boolean =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(PREF_WANTED, false)

        private fun setWanted(context: Context, wanted: Boolean) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(PREF_WANTED, wanted).apply()
            // D58: the Quick Settings tile shows the same switch.
            CorrectionTileService.refresh(context)
        }

        /**
         * Restart at boot: if switching was running, or (never set) if at least one
         * device has an active correction.
         */
        fun shouldStartAtBoot(context: Context): Boolean {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (prefs.contains(PREF_WANTED)) return prefs.getBoolean(PREF_WANTED, false)
            return runCatching { DeviceHub.registry(context).all().any { it.enabled && it.activeProfile != null } }.getOrDefault(false)
        }
    }
}
