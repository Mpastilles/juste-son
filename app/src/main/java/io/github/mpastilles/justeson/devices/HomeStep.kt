// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

/** What the home screen offers for the connected device (D76): the next step of the path connect, type, correct, listen. */
enum class HomeStep {
    /** The sound comes out of the phone itself, without a correction: connect the device to correct. */
    CONNECT,
    CHOOSE_TYPE,
    MEASURE,
    IMPORT,
    /** Type "other" or device not identified: nothing says which of the two suits it. */
    MEASURE_OR_IMPORT,
    /** A correction is applied. */
    LISTEN,
    /** Same, but the main switch is paused. */
    RESUME,
    /** A profile is chosen, but the correction of this device is off. */
    TURN_ON,
    /** Profiles are saved, none is chosen. */
    CHOOSE_PROFILE;

    companion object {
        /**
         * Pure rule. [device] = device of the current output, null if it cannot be identified; [onPhone] = the output is
         * the phone's own loudspeaker; [canMeasure] = test sounds are allowed on it (OutputGuard); [paused] = main switch.
         */
        fun of(device: KnownDevice?, onPhone: Boolean, canMeasure: Boolean, paused: Boolean): HomeStep {
            val corrected = device != null && device.enabled && device.activeProfile != null
            return when {
                onPhone && !corrected -> CONNECT
                device == null -> create(null, canMeasure)
                !onPhone && device.category == null && DeviceLogic.lockedCategory(device) == null -> CHOOSE_TYPE
                corrected -> if (paused) RESUME else LISTEN
                device.activeProfile != null -> TURN_ON
                device.profiles.isNotEmpty() -> CHOOSE_PROFILE
                else -> create(device.category, canMeasure)
            }
        }

        private fun create(category: DeviceCategory?, canMeasure: Boolean): HomeStep = when {
            !canMeasure -> IMPORT
            category == DeviceCategory.SPEAKER || category == DeviceCategory.CAR -> MEASURE
            else -> MEASURE_OR_IMPORT
        }
    }
}
