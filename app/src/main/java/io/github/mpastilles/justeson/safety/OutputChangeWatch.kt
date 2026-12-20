// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.safety

import android.content.Context
import android.os.Handler
import android.os.Looper

/**
 * Watches the audio output while a test sound plays (level check, point). Checking it once before the sound is not
 * enough: Bluetooth earphones connected during the countdown take over the sound a few seconds later (seen on the
 * test phone: WF-1000XM5 connected 4 s after the sweep started, the sound went into them). As soon as the output
 * differs from the one the sound started on, [onChange] is called once (main thread) with the new output: the caller
 * stops the sound. A different output also makes the measurement wrong, earphones or not.
 *
 * Polling every [PERIOD_MS] (main thread): it also catches a change of active device between two connected
 * Bluetooth devices, which adds or removes no device.
 */
class OutputChangeWatch(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var start: OutputGuard.OutputInfo? = null
    private var onChange: ((OutputGuard.OutputInfo) -> Unit)? = null

    private val tick = object : Runnable {
        override fun run() {
            val s = start ?: return
            val now = runCatching { OutputGuard.current(context) }.getOrNull()
            if (now != null && changed(s, now)) {
                val cb = onChange
                stop()
                cb?.invoke(now)
                return
            }
            main.postDelayed(this, PERIOD_MS)
        }
    }

    /** Starts watching from [current], the output the sound is about to start on. */
    fun start(current: OutputGuard.OutputInfo, onChange: (OutputGuard.OutputInfo) -> Unit) {
        stop()
        start = current
        this.onChange = onChange
        main.postDelayed(tick, PERIOD_MS)
    }

    fun stop() {
        main.removeCallbacks(tick)
        start = null
        onChange = null
    }

    companion object {
        const val PERIOD_MS = 250L

        /** Same output: same type and same address (the name may change while a device connects). */
        fun changed(a: OutputGuard.OutputInfo, b: OutputGuard.OutputInfo): Boolean =
            a.type != b.type || !a.address.equals(b.address, ignoreCase = true)
    }
}
