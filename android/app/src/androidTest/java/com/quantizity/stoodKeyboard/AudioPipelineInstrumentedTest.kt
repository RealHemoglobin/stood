package com.quantizity.stoodKeyboard

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.quantizity.stoodKeyboard.audio.AndroidAacAudioEncoder
import com.quantizity.stoodKeyboard.audio.AudioShareHelper
import com.quantizity.stoodKeyboard.audio.SharedAudioStorage
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.PI
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
class AudioPipelineInstrumentedTest {

    @Test
    fun encodePcmToM4a_andBuildFileProviderShareIntent_succeeds() = runTest {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val storage = SharedAudioStorage(baseCacheDir = context.cacheDir)
        val outputFile = storage.createOutputFile("en")

        try {
            val sampleRateHz = 24_000
            val sampleCount = sampleRateHz / 2 // 500 ms sine wave
            val pcm = ShortArray(sampleCount) { i ->
                (sin(2.0 * PI * 440.0 * i / sampleRateHz) * 12_000).toInt().toShort()
            }

            val encoder = AndroidAacAudioEncoder()
            val encoded = encoder.encodePcmToM4a(
                pcm16 = pcm,
                sampleRateHz = sampleRateHz,
                outputFile = outputFile,
            ).getOrThrow()

            assertTrue("Expected encoded .m4a file to exist", encoded.file.exists())
            assertTrue("Expected encoded .m4a file to be non-empty", encoded.file.length() > 0L)

            val shareIntent = AudioShareHelper.buildShareIntent(context, encoded.file)
            assertEquals(Intent.ACTION_SEND, shareIntent.action)
            assertEquals(AudioShareHelper.MIME_TYPE_AUDIO_MP4, shareIntent.type)
            assertTrue((shareIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

            val streamUri = shareIntent.clipData?.getItemAt(0)?.uri
            assertNotNull("Expected share intent ClipData URI", streamUri)
            assertEquals("content", streamUri?.scheme)
            assertEquals(AudioShareHelper.authorityFor(context), streamUri?.authority)
        } finally {
            storage.deleteFile(outputFile)
        }
    }
}
