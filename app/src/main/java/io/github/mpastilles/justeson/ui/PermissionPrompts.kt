// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings

/**
 * When the app asks for the Bluetooth and notification permissions (D70): Bluetooth once on the home screen, after
 * the intro, then a reminder there while it is missing; notifications once a profile has been saved, measured or imported.
 */
object PermissionPrompts {
    private const val PREFS = "permissions"
    private const val KEY_BT_ASKED = "bluetooth_asked"

    /** An answer faster than this was not given by a person: Android refused without showing its question. */
    const val SILENT_MS = 400L

    /** The home screen asks by itself: only once, never under the intro. */
    fun askAtHome(missing: Boolean, alreadyAsked: Boolean, introOnTop: Boolean): Boolean = missing && !alreadyAsked && !introOnTop

    /** After two refusals Android no longer shows its question: only the system settings can grant the permission. */
    fun refusedSilently(granted: Boolean, elapsedMs: Long): Boolean = !granted && elapsedMs < SILENT_MS

    fun bluetoothAsked(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_BT_ASKED, false)

    fun markBluetoothAsked(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_BT_ASKED, true).apply()

    /** Android's own question for the Bluetooth permission (Android 12+), without our explanation. Returns the request time. */
    fun requestBluetooth(activity: Activity, requestCode: Int): Long {
        if (Build.VERSION.SDK_INT >= 31) activity.requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), requestCode)
        return SystemClock.elapsedRealtime()
    }

    /** Android's page of this app, where the permissions can be changed. */
    fun openAppSettings(context: Context) {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        }
    }

    /** Notifications (Android 13+): asked if missing; the answer changes nothing on the screen. */
    fun requestNotifications(activity: Activity, requestCode: Int) {
        if (Build.VERSION.SDK_INT >= 33 &&
            activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), requestCode)
    }
}
