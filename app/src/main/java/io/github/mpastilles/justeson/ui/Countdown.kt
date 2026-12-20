// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import android.os.Handler
import android.os.Looper

/**
 * Countdown before a measurement sound (tester feedback): leaves time to move away or leave the room.
 * [onTick] receives the seconds left (from [seconds] down to 1), then [onDone] is called once.
 * Main thread only. [cancel] stops it without calling [onDone]; [finishNow] skips the rest.
 */
class Countdown(
    private val seconds: Int,
    private val onTick: (Int) -> Unit,
    private val onDone: () -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var left = 0

    /** True between [start] and the end (done, cancelled or skipped). */
    var running = false
        private set

    private val tick = object : Runnable {
        override fun run() {
            if (left <= 0) { finishNow(); return }
            onTick(left)
            left--
            handler.postDelayed(this, 1000L)
        }
    }

    fun start() {
        cancel()
        left = seconds
        running = true
        tick.run()
    }

    fun cancel() {
        handler.removeCallbacks(tick)
        running = false
    }

    fun finishNow() {
        if (!running) return
        cancel()
        onDone()
    }
}
