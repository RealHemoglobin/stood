package com.quantizity.stoodKeyboard.ime

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.view.inputmethod.EditorInfo
import androidx.core.content.FileProvider
import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.audio.AudioShareHelper
import com.quantizity.stoodKeyboard.ui.common.UiText
import java.io.File

/**
 * Abstracción inyectable para enviar/compartir el archivo de audio desde el IME,
 * facilitando las pruebas unitarias sin depender de `Context` ni `PackageManager` reales.
 */
interface AudioShareLauncher {
    val ownPackageName: String
    fun getContentUri(audioFile: File): Uri
    fun getAcceptedMimeTypes(editorInfo: EditorInfo?): Array<String>
    fun canHandleDirectSend(
        audioFile: File,
        mimeType: String,
        targetPackageName: String,
    ): Boolean
    fun launchDirectSend(
        audioFile: File,
        mimeType: String,
        targetPackageName: String,
    ): Result<Unit>
    fun launchChooser(
        audioFile: File,
        mimeType: String,
        chooserTitle: CharSequence,
    ): Result<Unit>
}

class AndroidAudioShareLauncher(
    private val context: Context,
) : AudioShareLauncher {

    override val ownPackageName: String
        get() = context.packageName

    override fun getContentUri(audioFile: File): Uri =
        FileProvider.getUriForFile(context, AudioShareHelper.authorityFor(context), audioFile)

    override fun getAcceptedMimeTypes(editorInfo: EditorInfo?): Array<String> {
        if (editorInfo == null) return emptyArray()
        return androidx.core.view.inputmethod.EditorInfoCompat.getContentMimeTypes(editorInfo)
    }

    override fun canHandleDirectSend(
        audioFile: File,
        mimeType: String,
        targetPackageName: String,
    ): Boolean {
        val probeIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            setPackage(targetPackageName)
        }
        val pm = context.packageManager
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(probeIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(probeIntent, 0)
        }
        return resolved.isNotEmpty()
    }

    override fun launchDirectSend(
        audioFile: File,
        mimeType: String,
        targetPackageName: String,
    ): Result<Unit> = runCatching {
        val sendIntent = AudioShareHelper.buildShareIntent(context, audioFile, mimeType).apply {
            setPackage(targetPackageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(sendIntent)
    }

    override fun launchChooser(
        audioFile: File,
        mimeType: String,
        chooserTitle: CharSequence,
    ): Result<Unit> = runCatching {
        val sendIntent = AudioShareHelper.buildShareIntent(context, audioFile, mimeType)
        val chooserIntent = Intent.createChooser(sendIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooserIntent)
    }
}

/**
 * Estrategia de envío de audio en cascada desde el teclado:
 * 1. `InputConnectionCompat.commitContent` si el `EditorInfo` acepta `audio/mp4` o wildcard de audio.
 * 2. `Intent.ACTION_SEND` dirigido directamente a `targetPackageName` si resuelve.
 * 3. `Intent.createChooser` como último fallback universal.
 */
class KeyboardAudioSender(
    private val imeConnection: ImeConnection,
    private val shareLauncher: AudioShareLauncher,
) {
    fun send(
        audioFile: File,
        description: String,
        targetPackageName: String?,
        editorInfo: EditorInfo?,
        chooserTitle: CharSequence = DEFAULT_CHOOSER_TITLE,
        mimeType: String = AudioShareHelper.MIME_TYPE_AUDIO_MP4,
    ): AudioSendResult {
        if (!audioFile.exists()) {
            return AudioSendResult.Failed(UiText.of(R.string.ime_error_audio_unavailable))
        }

        // Paso 1: Intentar commitContent si la app declara soporte para audio/mp4 o audio/*
        val acceptedMimeTypes = shareLauncher.getAcceptedMimeTypes(editorInfo)
        if (AndroidImeConnection.supportsAudioMimeType(acceptedMimeTypes, mimeType)) {
            val contentUri = runCatching { shareLauncher.getContentUri(audioFile) }.getOrNull()
            if (contentUri != null) {
                val committed = imeConnection.commitAudioContent(
                    contentUri = contentUri,
                    description = description,
                    mimeType = mimeType,
                    editorInfo = editorInfo,
                )
                if (committed) {
                    return AudioSendResult.CommittedInline
                }
            }
        }

        // Paso 2: Fallback a ACTION_SEND dirigido al paquete de la app activa
        val validTargetPackage = targetPackageName?.takeIf {
            it.isNotBlank() && it != shareLauncher.ownPackageName
        }
        if (validTargetPackage != null &&
            shareLauncher.canHandleDirectSend(audioFile, mimeType, validTargetPackage)
        ) {
            val directResult = shareLauncher.launchDirectSend(
                audioFile = audioFile,
                mimeType = mimeType,
                targetPackageName = validTargetPackage,
            )
            if (directResult.isSuccess) {
                return AudioSendResult.SharedToActiveApp(validTargetPackage)
            }
        }

        // Paso 3: Fallback universal al selector del sistema
        val chooserResult = shareLauncher.launchChooser(
            audioFile = audioFile,
            mimeType = mimeType,
            chooserTitle = chooserTitle,
        )
        return chooserResult.fold(
            onSuccess = { AudioSendResult.SharedViaChooser },
            onFailure = { error ->
                AudioSendResult.Failed(
                    error.message?.takeIf { it.isNotBlank() }?.let(UiText::DynamicString)
                        ?: UiText.of(R.string.ime_error_share_audio),
                )
            },
        )
    }

    companion object {
        const val DEFAULT_CHOOSER_TITLE = "Enviar audio con…"
    }
}
