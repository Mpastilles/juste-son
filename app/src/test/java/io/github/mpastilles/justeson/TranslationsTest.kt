// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.w3c.dom.Element

/**
 * Every translation (res/values-*) has exactly the keys of English (res/values) and the same format arguments, so
 * that no screen falls back half into English and no getString crashes (D46).
 */
class TranslationsTest {
    private val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    private class Strings(val strings: Map<String, String>, val plurals: Map<String, Map<String, String>>)

    private fun load(file: File): Strings {
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file)
        val strings = LinkedHashMap<String, String>()
        val plurals = LinkedHashMap<String, Map<String, String>>()
        val root = doc.documentElement
        val s = root.getElementsByTagName("string")
        for (i in 0 until s.length) (s.item(i) as Element).let { strings[it.getAttribute("name")] = it.textContent }
        val p = root.getElementsByTagName("plurals")
        for (i in 0 until p.length) {
            val e = p.item(i) as Element
            val items = e.getElementsByTagName("item")
            plurals[e.getAttribute("name")] = (0 until items.length).associate { j ->
                (items.item(j) as Element).let { it.getAttribute("quantity") to it.textContent }
            }
        }
        return Strings(strings, plurals)
    }

    private val format = Regex("""%(?:\d+\$)?[-+ 0#,(]*\d*(?:\.\d+)?[sdfx%]""")
    private fun params(s: String) = format.findAll(s).map { it.value }.sorted().toList()

    /** Text files of the English source (strings.xml, strings_engine.xml…). */
    private val sourceFiles: List<File>
        get() = File(res, "values").listFiles()!!.filter { it.name.startsWith("strings") && it.name.endsWith(".xml") }

    /** Translation folders: those with a strings.xml (values-night has none). */
    private val languages: List<File>
        get() = res.listFiles()!!.filter { it.name.startsWith("values-") && File(it, "strings.xml").isFile }

    private val translations: List<File>
        get() = languages.map { File(it, "strings.xml") }

    @Test fun ilYADesTraductions() {
        assertTrue("no values-*/strings.xml folder found", translations.isNotEmpty())
    }

    @Test fun memesClesEtMemesParametres() {
        val problems = mutableListOf<String>()
        for (sourceFile in sourceFiles) for (dir in languages) {
            val source = load(sourceFile)
            val file = File(dir, sourceFile.name)
            val lang = "${dir.name}/${file.name}"
            if (!file.isFile) { problems += "$lang: missing file"; continue }
            val t = load(file)
            (source.strings.keys - t.strings.keys).forEach { problems += "$lang: missing string $it" }
            (t.strings.keys - source.strings.keys).forEach { problems += "$lang: extra string $it" }
            (source.plurals.keys - t.plurals.keys).forEach { problems += "$lang: missing plural $it" }
            (t.plurals.keys - source.plurals.keys).forEach { problems += "$lang: extra plural $it" }
            for ((key, text) in t.strings) {
                val expected = source.strings[key] ?: continue
                if (params(text) != params(expected)) problems += "$lang: $key has ${params(text)} instead of ${params(expected)}"
            }
            for ((key, items) in t.plurals) {
                val expected = params(source.plurals[key]?.get("other") ?: continue)
                if ("other" !in items) problems += "$lang: $key has no 'other' quantity"
                for ((q, text) in items) {
                    val got = params(text)
                    // A singular form may leave the number out ("a filter") when no other argument has to be kept.
                    val singularWithoutNumber = q in setOf("zero", "one", "two") && got == expected - "%1\$d"
                    if (got != expected && !singularWithoutNumber) problems += "$lang: $key[$q] has $got instead of $expected"
                }
            }
        }
        if (problems.isNotEmpty()) fail(problems.joinToString("\n"))
    }
}
