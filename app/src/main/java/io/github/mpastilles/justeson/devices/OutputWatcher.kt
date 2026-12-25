// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import io.github.mpastilles.justeson.R

/**
 * Monitoring of the current music output, without polling: the AudioManager callback
 * (`registerAudioDeviceCallback`) and a few broadcasts (Bluetooth, "becoming noisy") serve as
 * triggers; after each trigger, the output is read again right away then a few times
 * within the next 3 s ([RECHECK_DELAYS_MS], tighter at the start to stay under 2 s even
 * when a device comes back without its own event), while the routing and the mixer
 * settle. Nothing runs between two events.
 *
 * Current output: `AudioManager.getAudioDevicesForAttributes(USAGE_MEDIA)` (API 33+), otherwise
 * the connected output device with the highest priority (Bluetooth > USB > wired > speaker).
 *
 * ## Mixer rate (documented uncertainty)
 * - `AudioTrack.getNativeOutputSampleRate(STREAM_MUSIC)` queries AudioFlinger about the output
 *   (the mixer thread) where the music goes: it is the true mixer rate, the one seen by
 *   the session 0 effect. In sprint 3 it gave 44,100 over A2DP (Bose) and 48,000 on the
 *   test phone's speaker. This is the API used.
 * - `AudioDeviceInfo.getSampleRates()` describes what the device ACCEPTS (often empty = "all",
 *   or [44100, 48000] over A2DP), not the current rate: only logged, for comparison.
 * - Right after a connection, the A2DP output may not be open yet: the rate read
 *   may be that of the previous output. The delayed re-reads fix this case (new
 *   translation if the rate changes), to be checked on the phone (log `JusteSon/EQ`).
 * - LDAC (Sony earbuds): the mixer can run at 48 or 96 kHz depending on the negotiated codec, or
 *   stay at 48 kHz if A2DP is offloaded to the DSP. Any rate 8–192 kHz is accepted as
 *   is; the translation takes it into account (16384-point FFT at 88.2/96 kHz).
 *   A codec change without reconnection is only seen through the hidden broadcast
 *   "CODEC_CONFIG_CHANGED" (if the system delivers it) or at the next event.
 *
 * ## Bluetooth address
 * Without the BLUETOOTH_CONNECT permission, Android 14+ may anonymize the address
 * ("XX:XX:XX:XX:AB:CD"): it stays stable for a device but two devices may
 * share the last 4 digits. Logged; the permission is already requested by the app.
 * Once the permission is granted, Android keeps the masked address cached in the process until
 * the next reconnection: [read] then finds the real one among the paired devices
 * ([DeviceLogic.resolveAnonymized]).
 *
 * To be created and used on the main thread. [onChange] receives the new output (or null) and
 * the time (`SystemClock.elapsedRealtime`) of the trigger that started the detection.
 */
class OutputWatcher(
    context: Context,
    private val onChange: (output: CurrentOutput?, eventElapsedMs: Long) -> Unit,
) {
    private val ctx = context.applicationContext
    private val am = ctx.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var started = false

    /** Last announced output. */
    @Volatile var current: CurrentOutput? = null
        private set
    private var announced = false

    /** Output read but not announced yet (debouncing), and since when it has been read. */
    private var pending: CurrentOutput? = null
    private var pendingSet = false
    private var pendingSinceMs = 0L

    /** Time of the first trigger of the current burst (0 = none). */
    private var burstStartMs = 0L

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) =
            trigger("appareil ajouté : ${addedDevices.describe()}")

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) =
            trigger("appareil retiré : ${removedDevices.describe()}")
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = trigger(intent.action ?: "?")
    }

    private val recheck = Runnable { evaluate("relecture") }
    /** Token of the scheduled re-reads (to cancel them all at once). */
    private val token = Any()

    fun start() {
        if (started) return
        started = true
        // The callback is also called on registration with the devices present: first read.
        am.registerAudioDeviceCallback(deviceCallback, main)
        val filter = IntentFilter().apply {
            addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            addAction(ACTION_A2DP_CONNECTION)
            addAction(ACTION_A2DP_ACTIVE_DEVICE)
            addAction(ACTION_A2DP_CODEC)
            addAction(Intent.ACTION_HEADSET_PLUG)
        }
        // System broadcasts: RECEIVER_EXPORTED is needed to receive them (Android 13+).
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        else ctx.registerReceiver(receiver, filter)
        trigger("démarrage")
    }

    fun stop() {
        if (!started) return
        started = false
        runCatching { am.unregisterAudioDeviceCallback(deviceCallback) }
        runCatching { ctx.unregisterReceiver(receiver) }
        main.removeCallbacksAndMessages(token)
        burstStartMs = 0
        pendingSet = false
    }

    /** Reads the output again right away (without waiting for an event), for example after a profile change. */
    fun forceAnnounce() {
        announced = false
        evaluate("demande")
    }

    private fun trigger(why: String) {
        if (!started) return
        val now = SystemClock.elapsedRealtime()
        if (burstStartMs == 0L) burstStartMs = now
        Log.d(TAG, "sortie : déclencheur ($why)")
        main.removeCallbacksAndMessages(token)
        evaluate(why)
        // Spaced re-reads, then nothing until the next event.
        val t0 = SystemClock.uptimeMillis()
        for (d in RECHECK_DELAYS_MS) main.postAtTime(recheck, token, t0 + d)
        main.postAtTime({ burstStartMs = 0L }, token, t0 + RECHECK_DELAYS_MS.last() + 1)
    }

    private fun evaluate(why: String) {
        val out = runCatching { read() }.onFailure { Log.w(TAG, "sortie illisible : $it") }.getOrNull()
        if (announced && out == current) { pendingSet = false; return }
        // Debouncing: coming from Bluetooth, an internal output must stay stable before being announced.
        val now = SystemClock.elapsedRealtime()
        if (!pendingSet || pending?.key != out?.key) { pending = out; pendingSet = true; pendingSinceMs = now }
        val wait = if (announced) OutputDebounce.remainingMs(current, out, pendingSinceMs, now) else 0L
        if (wait > 0) {
            Log.i(TAG, "sortie : ${out?.name ?: "aucune"} en attente de stabilité ($wait ms, $why)")
            main.postAtTime(recheck, token, SystemClock.uptimeMillis() + wait)
            return
        }
        pendingSet = false
        announced = true
        current = out
        val event = if (burstStartMs != 0L) burstStartMs else SystemClock.elapsedRealtime()
        Log.i(TAG, "sortie : ${out?.let { "${it.name} [${encodeKey(it.key)}] ${it.sampleRateHz} Hz" } ?: "aucune"} ($why)")
        onChange(out, event)
    }

    /** Current music output, read now. */
    fun read(): CurrentOutput? {
        val d = musicDevice() ?: return null
        val key = resolveAnonymized(ctx, keyFor(d.type, d.address), d.name)
        if (DeviceLogic.isAnonymized(key)) {
            Log.w(TAG, "adresse Bluetooth anonymisée (${key.address}) : permission BLUETOOTH_CONNECT refusée ?")
        }
        val rate = mixerRate()
        val declared = d.info?.sampleRates?.joinToString(",").orEmpty()
        Log.d(TAG, "fréquences : mélangeur $rate Hz, appareil [${declared.ifEmpty { "toutes" }}]")
        // The built-in speaker carries the phone model's name: a meaningful name is preferred.
        val name = if (key.kind == OutputKind.BUILTIN_SPEAKER) ctx.getString(R.string.dev_builtin_name)
        else d.name.ifBlank {
            ctx.getString(if (key.kind == OutputKind.WIRED) R.string.dev_wired_name else R.string.eng_unknown_name)
        }
        return CurrentOutput(key, name, rate)
    }

    private class Device(val type: Int, val address: String, val name: String, val info: AudioDeviceInfo?)

    private fun musicDevice(): Device? {
        val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        if (Build.VERSION.SDK_INT >= 33) {
            val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
            var routed = runCatching { am.getAudioDevicesForAttributes(attrs) }.getOrNull()?.firstOrNull()
            // A2DP + HFP earbuds (Sony WF-1000XM5…): during a call the routing may announce the
            // SCO output (voice, 16 kHz). The music goes back to A2DP: A2DP is kept if it exists.
            if (routed != null && routed.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
                val a2dp = outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
                if (a2dp != null) return Device(a2dp.type, a2dp.address, a2dp.productName?.toString().orEmpty(), a2dp)
                routed = null
            }
            if (routed != null) {
                val info = outputs.firstOrNull { it.type == routed.type && it.address == routed.address }
                    ?: outputs.firstOrNull { it.type == routed.type }
                return Device(routed.type, routed.address, info?.productName?.toString().orEmpty(), info)
            }
        }
        for (t in PRIORITY) {
            val d = outputs.firstOrNull { it.type == t } ?: continue
            return Device(d.type, d.address, d.productName?.toString().orEmpty(), d)
        }
        return null
    }

    private fun Array<out AudioDeviceInfo>?.describe(): String =
        this?.joinToString { "${it.type}/${it.productName}" } ?: ""

    companion object {
        const val TAG = "JusteSon/EQ"

        /**
         * Masked address while the permission is granted (Android cache until reconnection): real
         * address found among the paired devices, if unambiguous. Otherwise the key stays as is.
         * Shared with OutputGuard, so that both identify the same device.
         */
        fun resolveAnonymized(ctx: Context, key: DeviceKey, name: String): DeviceKey {
            if (!DeviceLogic.isAnonymized(key)) return key
            if (Build.VERSION.SDK_INT >= 31 &&
                ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
            ) return key
            val bonded = try {
                ctx.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices
                    ?.map { it.address.orEmpty() to it.name.orEmpty() }
            } catch (_: SecurityException) {
                null
            } ?: return key
            val real = DeviceLogic.resolveAnonymized(key.address, name, bonded) ?: return key
            Log.i(TAG, "adresse Bluetooth masquée résolue par les appareils appairés (${key.address})")
            return key.copy(address = real)
        }
        /** Identity of every connected output, whether the sound goes to it or not. */
        fun connected(ctx: Context): Set<DeviceKey> =
            ctx.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .map { resolveAnonymized(ctx, keyFor(it.type, it.address), it.productName?.toString().orEmpty()) }.toSet()

        private const val ACTION_A2DP_CONNECTION = "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED"
        /** Non-public broadcast (hidden in the SDK): useful if two A2DP devices are connected; without it, nothing breaks. */
        private const val ACTION_A2DP_ACTIVE_DEVICE = "android.bluetooth.a2dp.profile.action.ACTIVE_DEVICE_CHANGED"
        /** Codec change (LDAC 44.1/48/96 kHz…), hidden broadcast too. */
        private const val ACTION_A2DP_CODEC = "android.bluetooth.a2dp.profile.action.CODEC_CONFIG_CHANGED"
        /** Re-reads after a trigger (ms): routing then mixer settled. */
        val RECHECK_DELAYS_MS = longArrayOf(150, 400, 800, 1200, 2000, 3000)

        private val PRIORITY = intArrayOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_BLE_BROADCAST, AudioDeviceInfo.TYPE_HEARING_AID, AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY, AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_HDMI,
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
        )

        /** Rate of the music output's mixer (48,000 if unreadable). */
        fun mixerRate(): Int =
            runCatching { AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC) }.getOrNull()
                ?.takeIf { it in 8_000..192_000 } ?: 48_000

        /** Identity of an output according to the contract (pure function: TYPE_* constants only). */
        fun keyFor(type: Int, address: String?): DeviceKey = when (type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_BLE_BROADCAST,
            AudioDeviceInfo.TYPE_HEARING_AID,
            -> DeviceKey(OutputKind.BLUETOOTH, address.orEmpty().trim().uppercase())
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE,
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
            -> DeviceKey(OutputKind.BUILTIN_SPEAKER, "builtin")
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_LINE_ANALOG,
            -> DeviceKey(OutputKind.WIRED, "wired")
            // The USB address ("card=1;device=0") depends on the port: a single USB entry.
            AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY,
            -> DeviceKey(OutputKind.USB, "usb")
            else -> DeviceKey(OutputKind.OTHER, "type$type")
        }

        /** Value of the `device_key` extra: "KIND|ADDRESS". */
        fun encodeKey(key: DeviceKey): String = "${key.kind.name}|${key.address}"

        fun decodeKey(s: String?): DeviceKey? {
            val i = s?.indexOf('|') ?: return null
            if (i <= 0) return null
            val kind = runCatching { OutputKind.valueOf(s.substring(0, i)) }.getOrNull() ?: return null
            val address = s.substring(i + 1)
            return if (address.isEmpty()) null else DeviceKey(kind, address)
        }
    }
}

/**
 * Debouncing of outputs (pure, testable). Between two Bluetooth devices, Android routes the sound
 * through the built-in speaker for about 350 ms: announcing this transition would cause two switches (and touch
 * the effect while the sound comes out of the speaker). Rule: when the announced output is
 * Bluetooth, an internal output (speaker, wired) or the absence of output is only announced
 * after [INTERNAL_STABLE_MS] of stability; any other output (a Bluetooth device that
 * arrives during this delay, USB) is announced right away.
 */
object OutputDebounce {
    const val INTERNAL_STABLE_MS = 600L

    fun isInternal(o: CurrentOutput?): Boolean =
        o == null || o.key.kind == OutputKind.BUILTIN_SPEAKER || o.key.kind == OutputKind.WIRED

    /**
     * Remaining wait (ms) before announcing [candidate], read without interruption since
     * [candidateSinceMs] while [announced] is the announced output; 0 = announce it now.
     */
    fun remainingMs(announced: CurrentOutput?, candidate: CurrentOutput?, candidateSinceMs: Long, nowMs: Long): Long {
        if (announced?.key?.kind != OutputKind.BLUETOOTH) return 0
        if (!isInternal(candidate)) return 0
        return (INTERNAL_STABLE_MS - (nowMs - candidateSinceMs)).coerceAtLeast(0)
    }
}
