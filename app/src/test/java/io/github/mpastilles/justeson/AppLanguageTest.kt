// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import io.github.mpastilles.justeson.AppLanguage.Choice
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLanguageTest {
    @Test fun tagsConnus() {
        assertEquals(Choice("fr"), Choice.fromTag("fr"))
        assertEquals(Choice("en"), Choice.fromTag("en"))
        assertEquals(Choice("de"), Choice.fromTag("de"))
        assertEquals(Choice("pt-PT"), Choice.fromTag("pt-PT"))
    }

    @Test fun regionEtCasseIgnorees() {
        assertEquals(Choice("en"), Choice.fromTag("en-GB"))
        assertEquals(Choice("fr"), Choice.fromTag("FR_ca"))
        assertEquals(Choice("pt-PT"), Choice.fromTag("pt_pt"))
    }

    @Test fun varianteLaPlusParleeParDefaut() {
        assertEquals(Choice("pt-BR"), Choice.fromTag("pt"))
        assertEquals(Choice("zh-CN"), Choice.fromTag("zh-Hans-CN"))
        assertEquals(Choice("id"), Choice.fromTag("in"))
    }

    @Test fun videOuInconnuDonneSysteme() {
        assertEquals(Choice.SYSTEM, Choice.fromTag(""))
        assertEquals(Choice.SYSTEM, Choice.fromTag(null))
        assertEquals(Choice.SYSTEM, Choice.fromTag("eo"))
        assertEquals(Choice.SYSTEM, Choice.fromTag("zh-TW"))
    }

    @Test fun systemeEnTeteEtEtiquettesUniques() {
        assertEquals("", Choice.entries.first().tag)
        assertEquals(AppLanguage.TAGS.size, AppLanguage.TAGS.toSet().size)
    }

    @Test fun nomsDansLeurPropreLangue() {
        assertEquals("Français", AppLanguage.nativeName("fr"))
        assertEquals("Deutsch", AppLanguage.nativeName("de"))
    }

    /** Every offered language has its translation folder, and every translation folder is offered. */
    @Test fun uneLangueParDossier() {
        val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
        val folders = res.listFiles()!!.map { it.name }
            .filter { it.startsWith("values-") && File(res, "$it/strings.xml").isFile }
            .map { it.removePrefix("values-") }.toSet()
        val expected = AppLanguage.TAGS.filter { it != "en" }.map(::folderOf).toSet()
        assertTrue("missing folders: ${expected - folders}", folders.containsAll(expected))
        assertTrue("folders not offered: ${folders - expected}", expected.containsAll(folders))
    }

    /** res/values-* folder of a tag: "pt-PT" → "pt-rPT", "pt-BR" → "pt", "id" → "in". */
    private fun folderOf(tag: String): String = when (tag) {
        "pt-BR" -> "pt"
        "id" -> "in"
        else -> tag.replace("-", "-r")
    }
}
