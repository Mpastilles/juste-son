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
import io.github.mpastilles.justeson.correction.CorrectionHub
import io.github.mpastilles.justeson.eq.EqEngine
import io.github.mpastilles.justeson.eq.EqService
import io.github.mpastilles.justeson.safety.OutputGuard
import java.util.Locale

/** Android glue of the "devices" screens: current output, saving a profile, refreshing the service. */
object DeviceActions {
    const val EXTRA_DEVICE_KEY = "device_key"
    const val EXTRA_PROFILE_ID = "profile_id"
    const val EXTRA_TARGET = "target"

    /** Action agreed with the engine: "reapply the profile of the current output". */
    const val ACTION_REFRESH = "io.github.mpastilles.justeson.REFRESH"

    /**
     * D58: shows the "Undo" bar for a deletion made on a screen that has since closed ([UndoDelete]), if it concerns
     * [key] (any device if null) and is recent. Undoing puts the deleted items back, then calls [onRestored].
     */
    fun showPendingUndo(activity: android.app.Activity, key: DeviceKey?, onRestored: () -> Unit) {
        val p = UndoDelete.take(key, System.currentTimeMillis()) ?: return
        io.github.mpastilles.justeson.ui.UndoBar.show(activity, p.message) {
            UndoDelete.restore(FileDeviceRegistry.of(activity), p.before, p.wholeDevice)
            requestRefresh(activity)
            onRestored()
        }
    }

    /** Asks the service to reapply (after a change of profile, intensity, enabling…). */
    fun requestRefresh(context: Context) {
        io.github.mpastilles.justeson.eq.CorrectionTileService.refresh(context)  // D58: tile subtitle = active profile
        CorrectionHub.cancelLive()  // a preview still in flight must not land after the saved profile
        if (EqService.isPaused(context)) return  // main switch paused: nothing restarts
        runCatching { context.startForegroundService(Intent(context, EqService::class.java).setAction(ACTION_REFRESH)) }
    }

    /** Current audio output, read as the engine does ([OutputWatcher.read]); null if unreadable. */
    fun currentOutput(context: Context): CurrentOutput? =
        runCatching { OutputWatcher(context.applicationContext) { _, _ -> }.read() }.getOrNull()
            ?.takeIf { !(it.key.kind == OutputKind.BLUETOOTH && it.key.address.isEmpty()) }

    /** Identity of the current audio output, or null if it cannot be identified. */
    fun currentKey(context: Context): DeviceKey? = currentOutput(context)?.key

    /** Device of the current output, if known (first attaches the sprint 3 correction if it is waiting for it). */
    fun currentDevice(context: Context): KnownDevice? {
        val o = currentOutput(context) ?: return null
        val reg = FileDeviceRegistry.of(context)
        return reg.claimLegacy(o.key, o.name) ?: DefaultProfileSelector.find(o.key, reg)
    }

    /** Entries of the built-in speaker and of the wired output: present, disabled by default. */
    fun ensureBuiltins(context: Context) {
        val reg = FileDeviceRegistry.of(context)
        val now = System.currentTimeMillis()
        synchronized(reg) {
            val b = DeviceKey(OutputKind.BUILTIN_SPEAKER, DeviceLogic.BUILTIN_ADDRESS)
            if (reg.get(b) == null) reg.save(KnownDevice(b, context.getString(R.string.dev_builtin_name), DeviceCategory.OTHER, emptyList(), null, false, now))
            val w = DeviceKey(OutputKind.WIRED, DeviceLogic.WIRED_ADDRESS)
            if (reg.get(w) == null) reg.save(KnownDevice(w, context.getString(R.string.dev_wired_name), DeviceCategory.HEADPHONES, emptyList(), null, false, now))
            // Language changed since creation: default name translated, unless the user renamed it.
            for ((key, res) in listOf(b to R.string.dev_builtin_name, w to R.string.dev_wired_name)) {
                val d = reg.get(key) ?: continue
                DeviceLogic.relabelDefault(d.name, defaultNames(context, res), context.getString(res))
                    ?.let { reg.save(d.copy(name = it)) }
            }
        }
    }

    /** A text in each of the app's languages (English and French). */
    private fun defaultNames(context: Context, res: Int): Set<String> =
        listOf(Locale.ENGLISH, Locale.FRENCH).map { l ->
            val c = Configuration(context.resources.configuration).apply { setLocale(l) }
            context.createConfigurationContext(c).getString(res)
        }.toSet()

    /** True if this profile is, right now, the one applied to the sound (engine running, right output, device enabled). */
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

    /** Saving of a profile's correction, from the screen's extras; null if the intent is incomplete. */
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
     * Adds [correction] as the new active profile of the current output's device (created if unknown)
     * and enables it. Returns the device and the profile, or null if the output cannot be identified.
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

    // --- Restoring a backup ------------------------------------------------------------------------

    /**
     * Asks for confirmation then adds the devices and profiles missing from the backup (nothing is erased or
     * replaced). Called from Settings and from the import screen, which also recognises this file.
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

    // --- BLUETOOTH_CONNECT permission -----------------------------------------------------------------

    fun needsBluetoothPermission(context: Context): Boolean = !OutputGuard.hasBluetoothPermission(context)

    /**
     * Explains why the Bluetooth permission is useful, then requests it (Android 12+). [onDone] is called
     * if the user answers "Later"; otherwise the rest happens in `onRequestPermissionsResult`.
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

/** Correction of a device profile, seen as a [CorrectionStore]: the settings screens see no difference. */
class ProfileStore(private val registry: DeviceRegistry, private val key: DeviceKey, private val profileId: String) : CorrectionStore {
    override fun load(): Correction? =
        registry.get(key)?.profiles?.firstOrNull { it.id == profileId }?.correction

    override fun save(correction: Correction) {
        synchronized(registry) {
            val d = registry.get(key) ?: throw io.github.mpastilles.justeson.AppError(io.github.mpastilles.justeson.AppError.Reason.DEVICE_NOT_FOUND)
            if (d.profiles.none { it.id == profileId }) throw io.github.mpastilles.justeson.AppError(io.github.mpastilles.justeson.AppError.Reason.PROFILE_NOT_FOUND)
            registry.save(d.copy(profiles = d.profiles.map { if (it.id == profileId) it.copy(correction = correction) else it }))
        }
    }

    /** Deletes the profile; if it was active, the device no longer has a correction. */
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
