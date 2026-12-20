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
 * Surveillance de la sortie musique courante, sans sondage : rappel d'AudioManager
 * (`registerAudioDeviceCallback`) et quelques diffusions (Bluetooth, « becoming noisy ») servent de
 * déclencheurs ; après chaque déclencheur, la sortie est relue tout de suite puis quelques fois
 * dans les 3 s qui suivent ([RECHECK_DELAYS_MS], resserrées au début pour rester sous 2 s même
 * quand un appareil revient sans événement propre), le temps que le routage et le mélangeur se
 * stabilisent. Rien ne tourne entre deux événements.
 *
 * Sortie courante : `AudioManager.getAudioDevicesForAttributes(USAGE_MEDIA)` (API 33+), sinon
 * l'appareil de sortie connecté le plus prioritaire (Bluetooth > USB > filaire > haut-parleur).
 *
 * ## Fréquence du mélangeur (incertitude documentée)
 * - `AudioTrack.getNativeOutputSampleRate(STREAM_MUSIC)` interroge AudioFlinger sur la sortie
 *   (le fil de mélange) où va la musique : c'est la vraie fréquence du mélangeur, celle que voit
 *   l'effet de la session 0. Au sprint 3 elle a donné 44 100 en A2DP (Bose) et 48 000 sur le
 *   haut-parleur du téléphone de test. C'est l'API retenue.
 * - `AudioDeviceInfo.getSampleRates()` décrit ce que l'appareil ACCEPTE (souvent vide = « tout »,
 *   ou [44100, 48000] en A2DP), pas la fréquence en cours : seulement journalisée, pour comparaison.
 * - Juste après une connexion, la sortie A2DP peut ne pas être encore ouverte : la fréquence lue
 *   peut être celle de l'ancienne sortie. Les relectures différées corrigent ce cas (nouvelle
 *   traduction si la fréquence change), à vérifier sur le téléphone (journal `JusteSon/EQ`).
 * - LDAC (écouteurs Sony) : le mélangeur peut tourner à 48 ou 96 kHz selon le codec négocié, ou
 *   rester à 48 kHz si l'A2DP est déchargé sur le DSP. Toute fréquence 8–192 kHz est acceptée telle
 *   quelle ; la traduction en tient compte (FFT de 16384 points à 88,2/96 kHz).
 *   Un changement de codec sans reconnexion n'est vu que par la diffusion masquée
 *   « CODEC_CONFIG_CHANGED » (si le système la livre) ou au prochain événement.
 *
 * ## Adresse Bluetooth
 * Sans la permission BLUETOOTH_CONNECT, Android 14+ peut anonymiser l'adresse
 * (« XX:XX:XX:XX:AB:CD ») : elle reste stable pour un appareil mais deux appareils peuvent
 * partager les 4 derniers chiffres. Journalisé ; la permission est déjà demandée par l'app.
 * Une fois la permission accordée, Android garde l'adresse masquée en cache dans le processus jusqu'à
 * la prochaine reconnexion : [read] retrouve alors la vraie parmi les appareils appairés
 * ([DeviceLogic.resolveAnonymized]).
 *
 * À créer et utiliser sur le thread principal. [onChange] reçoit la nouvelle sortie (ou null) et
 * l'instant (`SystemClock.elapsedRealtime`) du déclencheur qui a lancé la détection.
 */
class OutputWatcher(
    context: Context,
    private val onChange: (output: CurrentOutput?, eventElapsedMs: Long) -> Unit,
) {
    private val ctx = context.applicationContext
    private val am = ctx.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var started = false

    /** Dernière sortie annoncée. */
    @Volatile var current: CurrentOutput? = null
        private set
    private var announced = false

    /** Sortie lue mais pas encore annoncée (anti-rebond), et depuis quand elle est lue. */
    private var pending: CurrentOutput? = null
    private var pendingSet = false
    private var pendingSinceMs = 0L

    /** Instant du premier déclencheur de la rafale en cours (0 = aucune). */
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
    /** Jeton des relectures programmées (pour les annuler toutes d'un coup). */
    private val token = Any()

    fun start() {
        if (started) return
        started = true
        // Le rappel est aussi appelé à l'enregistrement avec les appareils présents : première lecture.
        am.registerAudioDeviceCallback(deviceCallback, main)
        val filter = IntentFilter().apply {
            addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            addAction(ACTION_A2DP_CONNECTION)
            addAction(ACTION_A2DP_ACTIVE_DEVICE)
            addAction(ACTION_A2DP_CODEC)
            addAction(Intent.ACTION_HEADSET_PLUG)
        }
        // Diffusions système : il faut RECEIVER_EXPORTED pour les recevoir (Android 13+).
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

    /** Relit la sortie tout de suite (sans attendre d'événement), par exemple après un changement de profil. */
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
        // Relectures espacées, puis plus rien jusqu'au prochain événement.
        val t0 = SystemClock.uptimeMillis()
        for (d in RECHECK_DELAYS_MS) main.postAtTime(recheck, token, t0 + d)
        main.postAtTime({ burstStartMs = 0L }, token, t0 + RECHECK_DELAYS_MS.last() + 1)
    }

    private fun evaluate(why: String) {
        val out = runCatching { read() }.onFailure { Log.w(TAG, "sortie illisible : $it") }.getOrNull()
        if (announced && out == current) { pendingSet = false; return }
        // Anti-rebond : depuis le Bluetooth, une sortie interne doit rester stable avant d'être annoncée.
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

    /** Sortie musique actuelle, lue à l'instant. */
    fun read(): CurrentOutput? {
        val d = musicDevice() ?: return null
        val key = resolveAnonymized(keyFor(d.type, d.address), d.name)
        if (DeviceLogic.isAnonymized(key)) {
            Log.w(TAG, "adresse Bluetooth anonymisée (${key.address}) : permission BLUETOOTH_CONNECT refusée ?")
        }
        val rate = mixerRate()
        val declared = d.info?.sampleRates?.joinToString(",").orEmpty()
        Log.d(TAG, "fréquences : mélangeur $rate Hz, appareil [${declared.ifEmpty { "toutes" }}]")
        // Le haut-parleur interne porte le nom du modèle de téléphone : on lui préfère un nom parlant.
        val name = if (key.kind == OutputKind.BUILTIN_SPEAKER) ctx.getString(R.string.dev_builtin_name)
        else d.name.ifBlank {
            ctx.getString(if (key.kind == OutputKind.WIRED) R.string.dev_wired_name else R.string.eng_unknown_name)
        }
        return CurrentOutput(key, name, rate)
    }

    /**
     * Adresse masquée alors que la permission est accordée (cache d'Android jusqu'à la reconnexion) : vraie
     * adresse retrouvée parmi les appareils appairés, si elle est sans ambiguïté. Sinon la clé reste telle quelle.
     */
    private fun resolveAnonymized(key: DeviceKey, name: String): DeviceKey {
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

    private class Device(val type: Int, val address: String, val name: String, val info: AudioDeviceInfo?)

    private fun musicDevice(): Device? {
        val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        if (Build.VERSION.SDK_INT >= 33) {
            val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
            var routed = runCatching { am.getAudioDevicesForAttributes(attrs) }.getOrNull()?.firstOrNull()
            // Écouteurs A2DP + HFP (Sony WF-1000XM5…) : pendant un appel le routage peut annoncer la
            // sortie SCO (voix, 16 kHz). La musique, elle, repart en A2DP : on garde l'A2DP s'il existe.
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
        private const val ACTION_A2DP_CONNECTION = "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED"
        /** Diffusion non publique (masquée dans le SDK) : utile si deux appareils A2DP sont connectés ; sans elle, rien ne casse. */
        private const val ACTION_A2DP_ACTIVE_DEVICE = "android.bluetooth.a2dp.profile.action.ACTIVE_DEVICE_CHANGED"
        /** Changement de codec (LDAC 44,1/48/96 kHz…), diffusion masquée elle aussi. */
        private const val ACTION_A2DP_CODEC = "android.bluetooth.a2dp.profile.action.CODEC_CONFIG_CHANGED"
        /** Relectures après un déclencheur (ms) : routage puis mélangeur stabilisés. */
        val RECHECK_DELAYS_MS = longArrayOf(150, 400, 800, 1200, 2000, 3000)

        private val PRIORITY = intArrayOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_BLE_BROADCAST, AudioDeviceInfo.TYPE_HEARING_AID, AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY, AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_HDMI,
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
        )

        /** Fréquence du mélangeur de la sortie musique (48 000 si illisible). */
        fun mixerRate(): Int =
            runCatching { AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC) }.getOrNull()
                ?.takeIf { it in 8_000..192_000 } ?: 48_000

        /** Identité d'une sortie selon le contrat (fonction pure : constantes TYPE_* seulement). */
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
            // L'adresse USB (« card=1;device=0 ») dépend du port : une seule entrée USB.
            AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY,
            -> DeviceKey(OutputKind.USB, "usb")
            else -> DeviceKey(OutputKind.OTHER, "type$type")
        }

        /** Valeur de l'extra `device_key` : « KIND|ADDRESS ». */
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
 * Anti-rebond des sorties (pur, testable). Entre deux appareils Bluetooth, Android fait passer le son
 * environ 350 ms par le haut-parleur interne : annoncer ce passage ferait deux bascules (et toucher
 * à l'effet pendant que le son sort du haut-parleur). Règle : quand la sortie annoncée est
 * Bluetooth, une sortie interne (haut-parleur, filaire) ou l'absence de sortie n'est annoncée
 * qu'après [INTERNAL_STABLE_MS] de stabilité ; toute autre sortie (un appareil Bluetooth qui
 * arrive pendant ce délai, l'USB) est annoncée tout de suite.
 */
object OutputDebounce {
    const val INTERNAL_STABLE_MS = 600L

    fun isInternal(o: CurrentOutput?): Boolean =
        o == null || o.key.kind == OutputKind.BUILTIN_SPEAKER || o.key.kind == OutputKind.WIRED

    /**
     * Attente restante (ms) avant d'annoncer [candidate], lue sans interruption depuis
     * [candidateSinceMs] alors que [announced] est la sortie annoncée ; 0 = l'annoncer maintenant.
     */
    fun remainingMs(announced: CurrentOutput?, candidate: CurrentOutput?, candidateSinceMs: Long, nowMs: Long): Long {
        if (announced?.key?.kind != OutputKind.BLUETOOTH) return 0
        if (!isInternal(candidate)) return 0
        return (INTERNAL_STABLE_MS - (nowMs - candidateSinceMs)).coerceAtLeast(0)
    }
}
