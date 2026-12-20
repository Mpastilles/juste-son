// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.safety

import java.time.LocalTime

/** Quiet hours: from 10:00 pm (included) to 7:00 am (excluded), phone's local time. */
object QuietHours {
    private val START: LocalTime = LocalTime.of(22, 0)
    private val END: LocalTime = LocalTime.of(7, 0)

    fun isQuietHours(time: LocalTime): Boolean = !time.isBefore(START) || time.isBefore(END)
}

fun isQuietHours(time: LocalTime): Boolean = QuietHours.isQuietHours(time)
