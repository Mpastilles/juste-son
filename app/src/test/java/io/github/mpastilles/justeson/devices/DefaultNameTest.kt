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
}
