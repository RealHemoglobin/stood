package com.quantizity.stoodKeyboard.audio

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

class SharedAudioStorageTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `createOutputFile creates readable unique m4a filenames inside shared_audio directory`() {
        val storage = SharedAudioStorage(baseCacheDir = tempDir.toFile())

        val first = storage.createOutputFile("ES", "¡Hola, buenos días!")
        first.writeText("audio-1")
        val second = storage.createOutputFile("ES", "¡Hola, buenos días!")
        second.writeText("audio-2")
        val third = storage.createOutputFile("ES", "¡Hola, buenos días!")

        assertTrue(storage.sharedDir.exists())
        assertEquals("shared_audio", first.parentFile?.name)
        assertEquals("Hola buenos días.m4a", first.name)
        assertEquals("Hola buenos días (2).m4a", second.name)
        assertEquals("Hola buenos días (3).m4a", third.name)
    }

    @Test
    fun `buildFriendlyBaseName preserves unicode accents and keeps inner hyphens`() {
        assertEquals(
            "Hola buenos días",
            SharedAudioStorage.buildFriendlyBaseName("¡Hola, buenos días! ¿Cómo estás?", maxLength = 16),
        )
        assertEquals(
            "Mañana será well-known",
            SharedAudioStorage.buildFriendlyBaseName("Mañana será well-known…"),
        )
        assertEquals(
            "Niño feliz",
            SharedAudioStorage.buildFriendlyBaseName("  - Niño feliz - "),
        )
    }

    @Test
    fun `buildFriendlyBaseName sanitizes forbidden characters newlines and extra spaces`() {
        assertEquals(
            "10 10 prueba",
            SharedAudioStorage.buildFriendlyBaseName("10/10:\n\tprueba?*\"<>|\\"),
        )
        assertEquals(
            "Hola mundo",
            SharedAudioStorage.buildFriendlyBaseName("Hola   \n\r   mundo"),
        )
    }

    @Test
    fun `buildFriendlyBaseName truncates long text without splitting words when spaces exist`() {
        val longText = "Esta es una frase bastante larga que debería recortarse limpiamente sin partir palabras"
        val result = SharedAudioStorage.buildFriendlyBaseName(longText, maxLength = 40)

        assertTrue(result.length <= 40)
        assertEquals("Esta es una frase bastante larga que", result)
    }

    @Test
    fun `buildFriendlyBaseName supports CJK scripts without spaces`() {
        val chinese = "你好世界欢迎使用本地语音合成系统这是一个很长的句子用于测试截断"
        val japanese = "こんにちは世界ローカル音声合成のテストです長い文章を切り詰めます"
        val korean = "안녕하세요로컬음성합성테스트입니다긴문장을자연스럽게자릅니다"

        val zhResult = SharedAudioStorage.buildFriendlyBaseName(chinese, maxLength = 12)
        val jaResult = SharedAudioStorage.buildFriendlyBaseName(japanese, maxLength = 12)
        val koResult = SharedAudioStorage.buildFriendlyBaseName(korean, maxLength = 12)

        assertEquals(12, zhResult.length)
        assertEquals(chinese.substring(0, 12), zhResult)
        assertEquals(12, jaResult.length)
        assertEquals(japanese.substring(0, 12), jaResult)
        assertEquals(12, koResult.length)
        assertEquals(korean.substring(0, 12), koResult)
    }

    @Test
    fun `buildFriendlyBaseName falls back to Audio when empty or symbols only`() {
        assertEquals("Audio", SharedAudioStorage.buildFriendlyBaseName(""))
        assertEquals("Audio", SharedAudioStorage.buildFriendlyBaseName("   \n\t  "))
        assertEquals("Audio", SharedAudioStorage.buildFriendlyBaseName("!!!???…"))
        assertEquals("Audio", SharedAudioStorage.buildFriendlyBaseName("😀🎉🔥"))
        assertEquals("Audio", SharedAudioStorage.buildFriendlyBaseName("/\\:*?\"<>|---"))
    }

    @Test
    fun `pruneOldFiles retains only maxRetainedFiles newest m4a files`() {
        val now = 10_000_000L
        val storage = SharedAudioStorage(
            baseCacheDir = tempDir.toFile(),
            maxRetainedFiles = 3,
            maxFileAgeMs = 86_400_000L,
            clockMs = { now },
        )
        storage.sharedDir.mkdirs()

        val files = (1..5).map { index ->
            File(storage.sharedDir, "stood_en_$index.m4a").apply {
                writeText("data-$index")
                setLastModified(now - (6 - index) * 1_000L)
            }
        }

        storage.pruneOldFiles()

        assertFalse(files[0].exists())
        assertFalse(files[1].exists())
        assertTrue(files[2].exists())
        assertTrue(files[3].exists())
        assertTrue(files[4].exists())
    }

    @Test
    fun `pruneOldFiles deletes expired files and keeps excluded file`() {
        val now = 100_000_000L
        val storage = SharedAudioStorage(
            baseCacheDir = tempDir.toFile(),
            maxRetainedFiles = 5,
            maxFileAgeMs = 60_000L,
            clockMs = { now },
        )
        storage.sharedDir.mkdirs()

        val expired = File(storage.sharedDir, "stood_es_old.m4a").apply {
            writeText("old")
            setLastModified(now - 120_000L)
        }
        val excludedExpired = File(storage.sharedDir, "stood_es_excluded.m4a").apply {
            writeText("keep")
            setLastModified(now - 120_000L)
        }
        val fresh = File(storage.sharedDir, "stood_es_new.m4a").apply {
            writeText("new")
            setLastModified(now - 1_000L)
        }

        storage.pruneOldFiles(excludeFile = excludedExpired)

        assertFalse(expired.exists())
        assertTrue(excludedExpired.exists())
        assertTrue(fresh.exists())
    }

    @Test
    fun `deleteFile removes existing file and returns false when missing`() {
        val storage = SharedAudioStorage(baseCacheDir = tempDir.toFile())
        val file = storage.createOutputFile("fr")
        file.writeText("temp")

        assertTrue(storage.deleteFile(file))
        assertFalse(file.exists())
        assertFalse(storage.deleteFile(file))
    }
}
