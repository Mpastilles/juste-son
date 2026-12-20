// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import io.github.mpastilles.justeson.R
import io.github.mpastilles.justeson.correction.Correction
import io.github.mpastilles.justeson.correction.CorrectionStore
import io.github.mpastilles.justeson.eq.EqEngine
import io.github.mpastilles.justeson.eq.EqService
import io.github.mpastilles.justeson.safety.OutputGuard
import java.util.Locale

/** Colle Android des écrans « appareils » : sortie courante, enregistrement d'un profil, rafraîchissement du service. */
object DeviceActions {
    const val EXTRA_DEVICE_KEY = "device_key"
    const val EXTRA_PROFILE_ID = "profile_id"
    const val EXTRA_TARGET = "target"

    /** Action convenue avec le moteur : « réapplique le profil de la sortie courante ». */
    const val ACTION_REFRESH = "io.github.mpastilles.justeson.REFRESH"

    /** Demande au service de réappliquer (après un changement de profil, d'intensité, d'activation…). */
    fun requestRefresh(context: Context) {
        if (EqService.isPaused(context)) return  // interrupteur général en pause : rien ne relance
        runCatching { context.startForegroundService(Intent(context, EqService::class.java).setAction(ACTION_REFRESH)) }
    }

    /** Sortie audio courante, lue comme le fait le moteur ([OutputWatcher.read]) ; null si illisible. */
    fun currentOutput(context: Context): CurrentOutput? =
        runCatching { OutputWatcher(context.applicationContext) { _, _ -> }.read() }.getOrNull()
            ?.takeIf { !(it.key.kind == OutputKind.BLUETOOTH && it.key.address.isEmpty()) }

    /** Identité de la sortie audio courante, ou null si elle n'est pas identifiable. */
    fun currentKey(context: Context): DeviceKey? = currentOutput(context)?.key

    /** Appareil de la sortie courante, si connu (rattache d'abord la correction du sprint 3 si elle l'attend). */
    fun currentDevice(context: Context): KnownDevice? {
        val o = currentOutput(context) ?: return null
        val reg = FileDeviceRegistry.of(context)
        return reg.claimLegacy(o.key, o.name) ?: DefaultProfileSelector.find(o.key, reg)
    }

    /** Entrées du haut-parleur interne et de la sortie filaire : présentes, désactivées par défaut. */
    fun ensureBuiltins(context: Context) {
        val reg = FileDeviceRegistry.of(context)
        val now = System.currentTimeMillis()
        synchronized(reg) {
            val b = DeviceKey(OutputKind.BUILTIN_SPEAKER, DeviceLogic.BUILTIN_ADDRESS)
            if (reg.get(b) == null) reg.save(KnownDevice(b, context.getString(R.string.dev_builtin_name), DeviceCategory.OTHER, emptyList(), null, false, now))
            val w = DeviceKey(OutputKind.WIRED, DeviceLogic.WIRED_ADDRESS)
            if (reg.get(w) == null) reg.save(KnownDevice(w, context.getString(R.string.dev_wired_name), DeviceCategory.HEADPHONES, emptyList(), null, false, now))
            // Langue changée depuis la création : nom par défaut traduit, sauf si l'utilisateur l'a renommé.
            for ((key, res) in listOf(b to R.string.dev_builtin_name, w to R.string.dev_wired_name)) {
                val d = reg.get(key) ?: continue
                DeviceLogic.relabelDefault(d.name, defaultNames(context, res), context.getString(res))
                    ?.let { reg.save(d.copy(name = it)) }
            }
        }
    }

    /** Un texte dans chacune des langues de l'app (anglais et français). */
    private fun defaultNames(context: Context, res: Int): Set<String> =
        listOf(Locale.ENGLISH, Locale.FRENCH).map { l ->
            val c = Configuration(context.resources.configuration).apply { setLocale(l) }
            context.createConfigurationContext(c).getString(res)
        }.toSet()

    /** Vrai si ce profil est, en ce moment, celui qui est appliqué au son (moteur lancé, bonne sortie, appareil activé). */
    fun isLive(context: Context, key: DeviceKey, profileId: String): Boolean {
        if (!EqEngine.enabled) return false
        if (currentKey(context) != key) return false
        val d = FileDeviceRegistry.of(context).get(key) ?: return false
        return d.enabled && d.activeProfileId == profileId
    }

    fun keyOf(intent: Intent): DeviceKey? = DeviceLogic.parseKey(intent.getStringExtra(EXTRA_DEVICE_KEY))

    fun profileIdOf(intent: Intent): String? = intent.getStringExtra(EXTRA_PROFILE_ID)

    fun profileIntent(context: Context, cls: Class<*>, key: DeviceKey, profileId: String): Intent =
        Intent(context, cls).putExtra(EXTRA_DEVICE_KEY, DeviceLogic.keyString(key)).putExtra(EXTRA_PROFILE_ID, profileId)

    /** Enregistrement de la correction d'un profil, d'après les extras de l'écran ; null si l'intent est incomplet. */
    fun storeFor(context: Context, intent: Intent): CorrectionStore? {
        val key = keyOf(intent) ?: return null
        val id = profileIdOf(intent) ?: return null
        return ProfileStore(FileDeviceRegistry.of(context), key, id)
    }

    fun isLive(context: Context, intent: Intent): Boolean {
        val key = keyOf(intent) ?: return false
        return isLive(context, key, profileIdOf(intent) ?: return false)
    }

    /**
     * Ajoute [correction] comme nouveau profil actif de l'appareil de la sortie courante (créé s'il est inconnu)
     * et l'active. Renvoie l'appareil et le profil, ou null si la sortie n'est pas identifiable.
     */
    fun addProfileToCurrentOutput(context: Context, correction: Correction, prefix: String, now: Long): Pair<DeviceKey, DeviceProfile>? {
        val o = currentOutput(context) ?: return null
        val key = o.key
        val reg = FileDeviceRegistry.of(context)
        synchronized(reg) {
            reg.claimLegacy(key, o.name)
            val existing = DefaultProfileSelector.find(key, reg)
            val profile = DeviceProfile(
                DeviceLogic.newProfileId(),
                DeviceLogic.nextProfileName(existing?.profiles?.map { it.name }.orEmpty(), prefix),
                correction.copy(active = true),
            )
            val dev = (existing ?: KnownDevice(key, o.name, DeviceLogic.categoryForTarget(correction.target), emptyList(), null, true, now))
                .let { it.copy(profiles = it.profiles + profile, activeProfileId = profile.id, enabled = true) }
            reg.save(dev)
            return dev.key to profile
        }
    }

    // --- Restauration d'une sauvegarde -------------------------------------------------------------

    /**
     * Demande confirmation puis ajoute les appareils et profils absents de la sauvegarde (rien n'est effacé ni
     * remplacé). Appelée depuis Réglages et depuis l'écran d'import, qui reconnaît aussi ce fichier.
     */
    fun confirmRestore(activity: Activity, backup: List<KnownDevice>, onDone: () -> Unit = {}) {
        AlertDialog.Builder(activity)
            .setTitle(R.string.set_backup_import)
            .setMessage(activity.getString(R.string.set_backup_confirm, backup.size, backup.sumOf { it.profiles.size }))
            .setPositiveButton(R.string.set_backup_restore_ok) { _, _ ->
                val reg = DeviceHub.registry(activity)
                val m = synchronized(reg) {
                    val r = ProfileBackup.merge(reg.all(), backup)
                    r.devices.forEach { reg.save(it) }
                    r
                }
                requestRefresh(activity)
                android.widget.Toast.makeText(
                    activity, activity.getString(R.string.set_backup_restored, m.addedDevices, m.addedProfiles),
                    android.widget.Toast.LENGTH_LONG,
                ).show()
                onDone()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // --- Autorisation BLUETOOTH_CONNECT -------------------------------------------------------------

    fun needsBluetoothPermission(context: Context): Boolean = !OutputGuard.hasBluetoothPermission(context)

    /**
     * Explique pourquoi l'autorisation Bluetooth est utile, puis la demande (Android 12+). [onDone] est appelé
     * si l'utilisateur répond « Plus tard » ; sinon la suite se fait dans `onRequestPermissionsResult`.
     */
    fun explainAndRequestBluetooth(activity: Activity, requestCode: Int, onLater: () -> Unit) {
        AlertDialog.Builder(activity)
            .setTitle(R.string.bt_perm_title)
            .setMessage(R.string.bt_perm_body)
            .setPositiveButton(R.string.bt_perm_ok) { _, _ ->
                if (Build.VERSION.SDK_INT >= 31) activity.requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), requestCode)
                else onLater()
            }
            .setNegativeButton(R.string.bt_perm_later) { _, _ -> onLater() }
            .setCancelable(false)
            .show()
    }

    fun granted(activity: Activity): Boolean =
        activity.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
}

/** Correction d'un profil d'un appareil, vue comme un [CorrectionStore] : les écrans de réglage n'y voient pas de différence. */
class ProfileStore(private val registry: DeviceRegistry, private val key: DeviceKey, private val profileId: String) : CorrectionStore {
    override fun load(): Correction? =
        registry.get(key)?.profiles?.firstOrNull { it.id == profileId }?.correction

    override fun save(correction: Correction) {
        synchronized(registry) {
            val d = registry.get(key) ?: throw IllegalStateException("appareil introuvable")
            if (d.profiles.none { it.id == profileId }) throw IllegalStateException("profil introuvable")
            registry.save(d.copy(profiles = d.profiles.map { if (it.id == profileId) it.copy(correction = correction) else it }))
        }
    }

    /** Supprime le profil ; s'il était actif, l'appareil n'a plus de correction. */
    override fun clear() {
        synchronized(registry) {
            val d = registry.get(key) ?: return
            registry.save(d.copy(
                profiles = d.profiles.filter { it.id != profileId },
                activeProfileId = if (d.activeProfileId == profileId) null else d.activeProfileId,
            ))
        }
    }
}
