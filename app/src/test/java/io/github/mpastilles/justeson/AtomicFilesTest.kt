// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AtomicFilesTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun `same bytes as the previous plain write, new file or replacement`() {
        val text = "name=Été ; écouteurs\n1.5 -3.0\n"
        val plain = File(tmp.root, "plain.txt").also { it.writeText(text, Charsets.UTF_8) }
        val f = File(tmp.root, "data.txt")
        assertTrue(AtomicFiles.replace(f, "a much longer old content ".repeat(50)))
        assertTrue(AtomicFiles.replace(f, text))
        assertArrayEquals(plain.readBytes(), f.readBytes())
        assertFalse(AtomicFiles.tempOf(f).exists())
    }

    @Test fun `leftover temporary file is overwritten entirely`() {
        val f = File(tmp.root, "data.txt")
        AtomicFiles.tempOf(f).writeText("half-written leftover, longer than the new content")
        assertTrue(AtomicFiles.replace(f, "new"))
        assertEquals("new", f.readText())
        assertFalse(AtomicFiles.tempOf(f).exists())
    }

    @Test fun `failed write leaves the file untouched`() {
        val f = File(tmp.root, "data.txt").also { it.writeText("old") }
        // A non-empty folder in place of the temporary file makes the write fail.
        File(AtomicFiles.tempOf(f), "x").mkdirs()
        try { AtomicFiles.replace(f, "new"); fail("expected an error") } catch (e: java.io.IOException) { /* expected */ }
        assertEquals("old", f.readText())
    }
}
