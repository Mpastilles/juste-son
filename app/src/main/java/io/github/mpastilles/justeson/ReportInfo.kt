// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.content.Context
import android.media.AudioManager
import android.os.Build
import io.github.mpastilles.justeson.devices.DeviceHub
import io.github.mpastilles.justeson.devices.OutputWatcher
import io.github.mpastilles.justeson.eq.ConnectionLog
import io.github.mpastilles.justeson.eq.EqService
import io.github.mpastilles.justeson.imports.ImportHub
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Text to paste into a bug report (Settings button). Nothing is sent: it goes to the clipboard.
 * No personal data: no Bluetooth device name, no address, no profile name, no file name.
 * The connection history ([ConnectionLog]) numbers the Bluetooth devices, without name or address.
 * Keys in English, stable, to be read whatever the phone's language.
 */
object ReportInfo {

    fun build(ctx: Context): String {
        val pm = ctx.packageManager
        @Suppress("DEPRECATION")
        val pkg = runCatching { pm.getPackageInfo(ctx.packageName, 0) }.getOrNull()
        @Suppress("DEPRECATION")
        val code = pkg?.let { if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else it.versionCode.toLong() }
        val output = runCatching { OutputWatcher(ctx) { _, _ -> }.read() }.getOrNull()
        val device = output?.let { o -> runCatching { DeviceHub.registry(ctx).get(o.key) }.getOrNull() }
        val profile = device?.activeProfile
        val am = ctx.getSystemService(AudioManager::class.java)
        val unprocessed = am?.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
        val date = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT)

        return buildString {
            appendLine("Juste son ${pkg?.versionName ?: "?"} ($code${if (BuildConfig.DEBUG) ", debug" else ""})")
            appendLine("Phone: ${Build.MANUFACTURER} ${Build.MODEL} — Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Language: ${AppLanguage.currentTag(ctx).ifEmpty { "system" }}")
            appendLine("Output: ${output?.let { "${it.key.kind.name}, ${it.sampleRateHz} Hz" } ?: "none"}")
            appendLine("Master switch: ${if (EqService.isPaused(ctx)) "paused" else "on"}")
            if (device == null) {
                appendLine("Device: not registered")
            } else {
                appendLine("Device: ${device.category?.name ?: "no category"}, ${device.profiles.size} profile(s), correction ${if (device.enabled) "enabled" else "disabled"}")
                if (profile == null) appendLine("Active profile: none")
                else {
                    val c = profile.correction
                    appendLine("Active profile: ${c.profile.filters.size} filters, preamp ${"%.1f".format(Locale.ROOT, c.profile.preampDb)} dB, " +
                        "intensity ${(c.intensity * 100).toInt()} %, ${if (c.active) "active" else "inactive"}${if (c.edited) ", edited" else ""}")
                    appendLine("Measure: ${c.mode.name}, target ${c.target.name}, ${c.pointCount} point(s), ${date.format(Date(c.createdAtMs))}")
                }
            }
            appendLine("Mic: phone, UNPROCESSED ${if (unprocessed) "supported" else "not supported"}, calibration ${if (ImportHub.micCalibration(ctx).fileName() != null) "loaded" else "none"}")
            val history = ConnectionLog.shared.dump()
            appendLine("Connections (${history.size} events since the app started):")
            history.forEach { appendLine(it) }
        }.trimEnd()
    }
}
