// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

/**
 * Error whose cause the user may read (D44): the message shown comes from the app's strings, in its
 * language, through [UiMessages.error]. The exception message itself (the reason's name) is only for the log.
 */
class AppError(val reason: Reason) : IllegalStateException(reason.name) {
    enum class Reason { NO_USABLE_POINT, NOTHING_TO_VERIFY, NOT_A_CALIBRATION, DEVICE_NOT_FOUND, PROFILE_NOT_FOUND, SAVE_FAILED }
}
