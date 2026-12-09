package com.metrowin.metrogram

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** Every string of the app exists, with the same name and the same blanks to fill, in the six languages; plurals have the forms each language needs. */
class I18nTest {
    private val langs = listOf("it", "de", "es", "fr", "pt")
    private val res = File("src/main/res")

    private class Text(val value: String, val plural: Boolean, val quantities: Set<String> = emptySet())

    /** name to text of all the strings*.xml of a values folder; strings with translatable="false" are left out. */
    private fun load(dir: String): Map<String, Text> {
        val out = HashMap<String, Text>()
        File(res, dir).listFiles { f -> f.name.startsWith("strings") && f.extension == "xml" }.orEmpty().forEach { f ->
            val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f).documentElement
            val items = root.childNodes
            for (i in 0 until items.length) {
                val e = items.item(i) as? Element ?: continue
                if (e.getAttribute("translatable") == "false") continue
                val name = e.getAttribute("name")
                val t = when (e.tagName) {
                    "string" -> Text(e.textContent, false)
                    "plurals" -> {
                        val q = (0 until e.childNodes.length).mapNotNull { e.childNodes.item(it) as? Element }
                        Text(q.joinToString("\u0000") { it.textContent }, true, q.map { it.getAttribute("quantity") }.toSet())
                    }
                    else -> continue
                }
                check(out.put(name, t) == null) { "$dir: $name twice" }
            }
        }
        return out
    }

    private val base = load("values")
    private val blanks = Regex("%(\\d+\\$)?[-#+ 0,(]*\\d*(\\.\\d+)?[sdfxXc%]")
    private fun blanksOf(s: String) = blanks.findAll(s).map { it.value }.filter { it != "%%" }.map { it.replace(Regex("^%\\d+\\$"), "%") }.sorted().toList()

    @Test
    fun thereAreStrings() = assertTrue(base.size > 300)

    @Test
    fun everyLanguageHasExactlyTheStringsOfTheDefault() {
        for (l in langs) {
            val t = load("values-$l")
            assertEquals("$l: missing", emptyList<String>(), (base.keys - t.keys).sorted())
            assertEquals("$l: not in the default", emptyList<String>(), (t.keys - base.keys).sorted())
        }
    }

    @Test
    fun everyLanguageFillsTheSameBlanksAsTheDefault() {
        for (l in langs) {
            val t = load("values-$l")
            val bad = base.filter { (k, v) -> !v.plural && t[k] != null && blanksOf(v.value) != blanksOf(t.getValue(k).value) }.keys
            assertEquals("$l: blanks differ", emptyList<String>(), bad.sorted())
        }
    }

    @Test
    fun noStringIsEmpty() {
        for (l in listOf("") + langs) {
            val empty = load(if (l.isEmpty()) "values" else "values-$l").filter { it.value.value.isBlank() }.keys
            assertEquals("$l: empty", emptyList<String>(), empty.sorted())
        }
    }

    /** CLDR: English and German have one and other; Italian, Spanish, French and Portuguese also have many. */
    @Test
    fun pluralsHaveTheFormsTheLanguageNeeds() {
        val need = mapOf("" to setOf("one", "other"), "de" to setOf("one", "other"), "it" to setOf("one", "many", "other"), "es" to setOf("one", "many", "other"), "fr" to setOf("one", "many", "other"), "pt" to setOf("one", "many", "other"))
        for ((l, forms) in need) {
            load(if (l.isEmpty()) "values" else "values-$l").filter { it.value.plural }.forEach { (k, v) ->
                assertEquals("$l: $k forms", forms, v.quantities)
            }
        }
    }
}
