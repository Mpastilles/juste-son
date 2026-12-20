// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Default name of the built-in speaker and of the wired output after a language change. */
class DefaultNameTest {
    private val defaults = setOf("Phone speaker", "Haut-parleur du téléphone")

    @Test fun nomParDefautDUneAutreLangueTraduit() {
        assertEquals("Phone speaker", DeviceLogic.relabelDefault("Haut-parleur du téléphone", defaults, "Phone speaker"))
        assertEquals("Haut-parleur du téléphone", DeviceLogic.relabelDefault("Phone speaker", defaults, "Haut-parleur du téléphone"))
    }

    @Test fun dejaDansLaBonneLangue() {
        assertNull(DeviceLogic.relabelDefault("Phone speaker", defaults, "Phone speaker"))
    }

    @Test fun nomChoisiParLUtilisateurGarde() {
        assertNull(DeviceLogic.relabelDefault("Mon téléphone", defaults, "Phone speaker"))
    }

    /** A backup exported in French can be read again, and its default name will be translated (ensureBuiltins). */
    @Test fun ancienneSauvegardeEnFrancais() {
        val key = DeviceKey(OutputKind.BUILTIN_SPEAKER, DeviceLogic.BUILTIN_ADDRESS)
        val old = KnownDevice(key, "Haut-parleur du téléphone", DeviceCategory.OTHER, emptyList(), null, false, 1)
        val back = ProfileBackup.read(ProfileBackup.export(listOf(old)))!!.single()
        assertEquals(key, back.key)
        assertEquals("Phone speaker", DeviceLogic.relabelDefault(back.name, defaults, "Phone speaker"))
    }
}
