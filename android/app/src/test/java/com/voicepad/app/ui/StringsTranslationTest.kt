package com.voicepad.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.regex.Pattern

/**
 * The Chinese UI must be as complete as the English one: same keys, same
 * placeholders. A string left only in `values` shows in English on a Chinese
 * phone, and a translation with the placeholders reordered or dropped crashes
 * the screen that formats it.
 */
class StringsTranslationTest {
    private val en = File("src/main/res/values/strings.xml")
    private val zh = File("src/main/res/values-zh/strings.xml")

    private fun strings(file: File): Map<String, String> {
        assertTrue("missing ${file.path}", file.exists())
        val matcher = Pattern.compile("<string name=\"([^\"]+)\">(.*?)</string>", Pattern.DOTALL)
            .matcher(file.readText())
        val out = mutableMapOf<String, String>()
        while (matcher.find()) out[matcher.group(1)!!] = matcher.group(2)!!
        return out
    }

    /** Placeholder indexes a string formats, e.g. "%1\$s … %2\$d" → {1, 2}. */
    private fun placeholders(body: String): Set<String> =
        Pattern.compile("%(\\d+)\\$[sd]").matcher(body).let { m ->
            buildSet { while (m.find()) m.group(1)?.let { add(it) } }
        }

    @Test
    fun `every English string has a Chinese one`() {
        val english = strings(en)
        val chinese = strings(zh)
        assertTrue("no English strings found", english.isNotEmpty())
        assertEquals(emptySet<String>(), english.keys - chinese.keys)
        assertEquals(emptySet<String>(), chinese.keys - english.keys)
    }

    @Test
    fun `translations keep their placeholders`() {
        val english = strings(en)
        val chinese = strings(zh)
        val mismatched = english.filter { (key, body) ->
            val translated = chinese[key] ?: return@filter false
            placeholders(body) != placeholders(translated)
        }.keys
        assertEquals(emptySet<String>(), mismatched)
    }

    @Test
    fun `launcher names stay distinct in Chinese`() {
        // The zh-en build overrides app_name via resValue, so the two installs
        // must not end up with the same label.
        assertTrue(strings(zh)["app_name"] != "Universal")
        assertTrue(strings(en)["app_name"] != strings(zh)["app_name"])
    }
}
