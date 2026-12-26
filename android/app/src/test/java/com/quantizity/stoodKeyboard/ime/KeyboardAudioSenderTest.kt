package com.quantizity.stoodKeyboard.ime

import android.net.Uri
import android.view.inputmethod.EditorInfo
import com.quantizity.stoodKeyboard.ui.common.UiText
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class KeyboardAudioSenderTest {

    @TempDir
    lateinit var tempDir: File

    private fun createAudioFile(): File =
        File(tempDir, "stood_en_test.m4a").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }

    @Test
    fun `uses commitContent first when editor accepts audio mp4`() {
        val audioFile = createAudioFile()
        val uri = mockk<Uri>()
        val editorInfo = mockk<EditorInfo>()
        val imeConnection = mockk<ImeConnection> {
            every {
                commitAudioContent(uri, "Hello", "audio/mp4", editorInfo)
            } returns true
        }
        val launcher = mockk<AudioShareLauncher> {
            every { ownPackageName } returns "com.quantizity.stoodKeyboard"
            every { getAcceptedMimeTypes(editorInfo) } returns arrayOf("audio/mp4")
            every { getContentUri(audioFile) } returns uri
        }

        val sender = KeyboardAudioSender(imeConnection, launcher)
        val result = sender.send(
            audioFile = audioFile,
            description = "Hello",
            targetPackageName = "com.whatsapp",
            editorInfo = editorInfo,
        )

        assertEquals(AudioSendResult.CommittedInline, result)
        assertTrue(result.isSuccess)
        verify(exactly = 0) { launcher.launchDirectSend(any(), any(), any()) }
        verify(exactly = 0) { launcher.launchChooser(any(), any(), any()) }
    }

    @Test
    fun `falls back to direct ACTION_SEND when commitContent returns false`() {
        val audioFile = createAudioFile()
        val uri = mockk<Uri>()
        val editorInfo = mockk<EditorInfo>()
        val imeConnection = mockk<ImeConnection> {
            every { commitAudioContent(uri, "Hello", "audio/mp4", editorInfo) } returns false
        }
        val launcher = mockk<AudioShareLauncher> {
            every { ownPackageName } returns "com.quantizity.stoodKeyboard"
            every { getAcceptedMimeTypes(editorInfo) } returns arrayOf("audio/*")
            every { getContentUri(audioFile) } returns uri
            every { canHandleDirectSend(audioFile, "audio/mp4", "org.telegram.messenger") } returns true
            every { launchDirectSend(audioFile, "audio/mp4", "org.telegram.messenger") } returns Result.success(Unit)
        }

        val sender = KeyboardAudioSender(imeConnection, launcher)
        val result = sender.send(
            audioFile = audioFile,
            description = "Hello",
            targetPackageName = "org.telegram.messenger",
            editorInfo = editorInfo,
        )

        assertEquals(AudioSendResult.SharedToActiveApp("org.telegram.messenger"), result)
        verify(exactly = 1) { launcher.launchDirectSend(audioFile, "audio/mp4", "org.telegram.messenger") }
        verify(exactly = 0) { launcher.launchChooser(any(), any(), any()) }
    }

    @Test
    fun `falls back to system chooser when active app does not handle direct ACTION_SEND`() {
        val audioFile = createAudioFile()
        val editorInfo = mockk<EditorInfo>()
        val imeConnection = mockk<ImeConnection>(relaxed = true)
        val launcher = mockk<AudioShareLauncher> {
            every { ownPackageName } returns "com.quantizity.stoodKeyboard"
            every { getAcceptedMimeTypes(editorInfo) } returns arrayOf("image/gif")
            every { canHandleDirectSend(audioFile, "audio/mp4", "com.example.chat") } returns false
            every { launchChooser(audioFile, "audio/mp4", any()) } returns Result.success(Unit)
        }

        val sender = KeyboardAudioSender(imeConnection, launcher)
        val result = sender.send(
            audioFile = audioFile,
            description = "Hello",
            targetPackageName = "com.example.chat",
            editorInfo = editorInfo,
        )

        assertEquals(AudioSendResult.SharedViaChooser, result)
        verify(exactly = 1) { launcher.launchChooser(audioFile, "audio/mp4", any()) }
    }

    @Test
    fun `skips direct send when target package is own app package`() {
        val audioFile = createAudioFile()
        val imeConnection = mockk<ImeConnection>(relaxed = true)
        val launcher = mockk<AudioShareLauncher> {
            every { ownPackageName } returns "com.quantizity.stoodKeyboard"
            every { getAcceptedMimeTypes(null) } returns emptyArray()
            every { launchChooser(audioFile, "audio/mp4", any()) } returns Result.success(Unit)
        }

        val sender = KeyboardAudioSender(imeConnection, launcher)
        val result = sender.send(
            audioFile = audioFile,
            description = "Hello",
            targetPackageName = "com.quantizity.stoodKeyboard",
            editorInfo = null,
        )

        assertEquals(AudioSendResult.SharedViaChooser, result)
        verify(exactly = 0) { launcher.canHandleDirectSend(any(), any(), any()) }
    }

    @Test
    fun `returns Failed when audio file does not exist`() {
        val missingFile = File(tempDir, "does_not_exist.m4a")
        val imeConnection = mockk<ImeConnection>(relaxed = true)
        val launcher = mockk<AudioShareLauncher>(relaxed = true)

        val sender = KeyboardAudioSender(imeConnection, launcher)
        val result = sender.send(
            audioFile = missingFile,
            description = "Hello",
            targetPackageName = "com.whatsapp",
            editorInfo = null,
        )

        assertFalse(result.isSuccess)
        assertTrue(result is AudioSendResult.Failed)
    }

    @Test
    fun `returns Failed when chooser launch throws failure`() {
        val audioFile = createAudioFile()
        val imeConnection = mockk<ImeConnection>(relaxed = true)
        val launcher = mockk<AudioShareLauncher> {
            every { ownPackageName } returns "com.quantizity.stoodKeyboard"
            every { getAcceptedMimeTypes(null) } returns emptyArray()
            every { launchChooser(audioFile, "audio/mp4", any()) } returns
                Result.failure(IllegalStateException("Sin apps"))
        }

        val sender = KeyboardAudioSender(imeConnection, launcher)
        val result = sender.send(
            audioFile = audioFile,
            description = "Hello",
            targetPackageName = null,
            editorInfo = null,
        )

        assertEquals(AudioSendResult.Failed(UiText.DynamicString("Sin apps")), result)
    }
}
