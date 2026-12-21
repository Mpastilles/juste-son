// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import io.github.mpastilles.justeson.R
import io.github.mpastilles.justeson.flow.PositionId

/** Displayed name of a measuring position. */
fun PositionId.labelRes(): Int = when (this) {
    PositionId.CENTER -> R.string.pos_center
    PositionId.LEFT -> R.string.pos_left
    PositionId.RIGHT -> R.string.pos_right
    PositionId.FRONT -> R.string.pos_front
    PositionId.BACK -> R.string.pos_back
    PositionId.HIGH -> R.string.pos_high
    PositionId.LOW -> R.string.pos_low
    PositionId.HIGH_LEFT -> R.string.pos_high_left
    PositionId.LOW_RIGHT -> R.string.pos_low_right
    PositionId.DRIVER_CENTER -> R.string.pos_driver_center
    PositionId.DRIVER_LEFT -> R.string.pos_driver_left
    PositionId.DRIVER_RIGHT -> R.string.pos_driver_right
    PositionId.PASSENGER_CENTER -> R.string.pos_passenger_center
    PositionId.PASSENGER_LEFT -> R.string.pos_passenger_left
    PositionId.PASSENGER_RIGHT -> R.string.pos_passenger_right
}
