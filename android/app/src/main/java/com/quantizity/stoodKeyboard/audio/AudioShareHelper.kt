package com.quantizity.stoodKeyboard.audio

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/**
 * Construye y lanza el selector nativo de Android para compartir un archivo `.m4a`
 * mediante `FileProvider` con permiso temporal de lectura.
 */
object AudioShareHelper {
    const val MIME_TYPE_AUDIO_MP4 = "audio/mp4"

    fun authorityFor(context: Context): String = "${context.packageName}.fileprovider"

    fun buildShareIntent(
        context: Context,
        audioFile: File,
        mimeType: String = MIME_TYPE_AUDIO_MP4,
    ): Intent {
        val uri = FileProvider.getUriForFile(context, authorityFor(context), audioFile)
        return Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(audioFile.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun shareAudio(
        context: Context,
        audioFile: File,
        chooserTitle: CharSequence,
        mimeType: String = MIME_TYPE_AUDIO_MP4,
    ): Result<Unit> = runCatching {
        require(audioFile.exists()) { "El archivo de audio ya no está disponible." }
        val sendIntent = buildShareIntent(context, audioFile, mimeType)
        val chooserIntent = Intent.createChooser(sendIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooserIntent)
    }.recoverCatching { error ->
        if (error is ActivityNotFoundException) {
            throw IllegalStateException("No hay aplicaciones disponibles para compartir audio.", error)
        }
        throw error
    }
}
