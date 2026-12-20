// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Nom par défaut du haut-parleur interne et de la sortie filaire après un changement de langue. */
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

    /** Une sauvegarde exportée en français se relit, et son nom par défaut sera traduit (ensureBuiltins). */
    @Test fun ancienneSauvegardeEnFrancais() {
        val key = DeviceKey(OutputKind.BUILTIN_SPEAKER, DeviceLogic.BUILTIN_ADDRESS)
        val old = KnownDevice(key, "Haut-parleur du téléphone", DeviceCategory.OTHER, emptyList(), null, false, 1)
        val back = ProfileBackup.read(ProfileBackup.export(listOf(old)))!!.single()
        assertEquals(key, back.key)
        assertEquals("Phone speaker", DeviceLogic.relabelDefault(back.name, defaults, "Phone speaker"))
    }
}
