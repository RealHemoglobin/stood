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
    fun `createOutputFile creates unique m4a filenames inside shared_audio directory`() {
        val now = 1_700_000_000_000L
        val storage = SharedAudioStorage(
            baseCacheDir = tempDir.toFile(),
            clockMs = { now },
        )

        val first = storage.createOutputFile("EN")
        first.writeText("audio-1")
        val second = storage.createOutputFile("EN")

        assertTrue(storage.sharedDir.exists())
        assertEquals("shared_audio", first.parentFile?.name)
        assertEquals("stood_en_${now}.m4a", first.name)
        assertEquals("stood_en_${now}_1.m4a", second.name)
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
