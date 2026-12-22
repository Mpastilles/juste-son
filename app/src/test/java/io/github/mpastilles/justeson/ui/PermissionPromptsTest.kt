// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** D70: when the home screen asks for the Bluetooth permission by itself. */
class PermissionPromptsTest {
    @Test fun asksOnceAfterTheIntro() {
        assertTrue(PermissionPrompts.askAtHome(missing = true, alreadyAsked = false, introOnTop = false))
        assertFalse(PermissionPrompts.askAtHome(missing = true, alreadyAsked = false, introOnTop = true))
        assertFalse(PermissionPrompts.askAtHome(missing = true, alreadyAsked = true, introOnTop = false))
        assertFalse(PermissionPrompts.askAtHome(missing = false, alreadyAsked = false, introOnTop = false))
    }

    @Test fun onlyAnInstantRefusalOpensTheSettings() {
        assertTrue(PermissionPrompts.refusedSilently(granted = false, elapsedMs = 50))
        assertFalse(PermissionPrompts.refusedSilently(granted = false, elapsedMs = 1_500))
        assertFalse(PermissionPrompts.refusedSilently(granted = true, elapsedMs = 50))
    }
}
