package com.quantizity.stoodKeyboard.i18n

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class LocalizationResourcesTest {

    private val expectedLocaleTags = setOf("en", "es", "fr", "pt-PT", "de", "zh-CN", "ko", "ja")

    private val resourceFoldersByLocale = mapOf(
        "en" to "values",
        "es" to "values-es",
        "fr" to "values-fr",
        "pt-PT" to "values-pt-rPT",
        "de" to "values-de",
        "zh-CN" to "values-zh-rCN",
        "ko" to "values-ko",
        "ja" to "values-ja",
    )

    private val placeholderRegex = Regex("""%(?:\d+\$)?[-#+0,(]*\d*(?:\.\d+)?[sSdDfFgGcCbBxXeEoOaAhHn]""")

    private fun resDir(): File {
        val candidates = listOf(
            File("src/main/res"),
            File("android/app/src/main/res"),
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate android/app/src/main/res from ${File(".").absolutePath}")
    }

    private fun parseStrings(file: File): Map<String, String> {
        val factory = DocumentBuilderFactory.newInstance()
        val doc = factory.newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val result = linkedMapOf<String, String>()
        for (i in 0 until nodes.length) {
            val element = nodes.item(i) as Element
            val name = element.getAttribute("name")
            val value = element.textContent ?: ""
            result[name] = value
        }
        return result
    }

    private fun extractPlaceholders(value: String): Set<String> =
        placeholderRegex.findAll(value).map { it.value }.toSet()

    @Test
    fun `locales_config declares the exact 8 supported locales`() {
        val localesFile = File(resDir(), "xml/locales_config.xml")
        assertTrue(localesFile.exists(), "locales_config.xml must exist")

        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        val doc = factory.newDocumentBuilder().parse(localesFile)
        val nodes = doc.getElementsByTagName("locale")
        val declared = (0 until nodes.length).map { i ->
            val el = nodes.item(i) as Element
            el.getAttributeNS("http://schemas.android.com/apk/res/android", "name")
                .ifBlank { el.getAttribute("android:name") }
        }.toSet()

        assertEquals(expectedLocaleTags, declared)
    }

    @Test
    fun `all localized strings files have exact key parity, non-empty values, and matching placeholders`() {
        val baseFile = File(resDir(), "values/strings.xml")
        assertTrue(baseFile.exists(), "Base values/strings.xml must exist")
        val baseStrings = parseStrings(baseFile)
        assertTrue(baseStrings.isNotEmpty(), "Base strings.xml must not be empty")

        baseStrings.forEach { (key, value) ->
            assertTrue(value.isNotBlank(), "Base string '$key' must not be blank")
        }

        resourceFoldersByLocale.forEach { (localeTag, folderName) ->
            val file = File(resDir(), "$folderName/strings.xml")
            assertTrue(file.exists(), "Missing strings.xml for $localeTag at ${file.path}")
            val localized = parseStrings(file)

            val missingKeys = baseStrings.keys - localized.keys
            val extraKeys = localized.keys - baseStrings.keys

            assertTrue(
                missingKeys.isEmpty(),
                "[$localeTag] Missing keys: $missingKeys",
            )
            assertTrue(
                extraKeys.isEmpty(),
                "[$localeTag] Extra orphan keys: $extraKeys",
            )

            baseStrings.forEach { (key, baseValue) ->
                val locValue = localized.getValue(key)
                assertTrue(
                    locValue.isNotBlank(),
                    "[$localeTag] String '$key' must not be blank",
                )
                assertEquals(
                    extractPlaceholders(baseValue),
                    extractPlaceholders(locValue),
                    "[$localeTag] Placeholder mismatch for '$key': base='$baseValue' vs loc='$locValue'",
                )
            }
        }
    }
}
