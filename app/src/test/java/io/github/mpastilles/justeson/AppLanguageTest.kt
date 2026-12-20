// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import io.github.mpastilles.justeson.AppLanguage.Choice
import org.junit.Assert.assertEquals
import org.junit.Test

class AppLanguageTest {
    @Test fun tagsConnus() {
        assertEquals(Choice.FRENCH, Choice.fromTag("fr"))
        assertEquals(Choice.ENGLISH, Choice.fromTag("en"))
    }

    @Test fun regionEtCasseIgnorees() {
        assertEquals(Choice.ENGLISH, Choice.fromTag("en-GB"))
        assertEquals(Choice.FRENCH, Choice.fromTag("FR_ca"))
    }

    @Test fun videOuInconnuDonneSysteme() {
        assertEquals(Choice.SYSTEM, Choice.fromTag(""))
        assertEquals(Choice.SYSTEM, Choice.fromTag(null))
        assertEquals(Choice.SYSTEM, Choice.fromTag("de"))
    }

    @Test fun etiquettesStables() {
        assertEquals(listOf("", "fr", "en"), Choice.entries.map { it.tag })
    }
}
