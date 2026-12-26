package com.quantizity.stoodKeyboard.data.storage

import android.os.StatFs
import com.quantizity.stoodKeyboard.domain.storage.StorageSpaceChecker
import java.io.File

/**
 * Implementación Android de [StorageSpaceChecker] respaldada por [StatFs].
 */
class AndroidStorageSpaceChecker(
    private val directory: File,
) : StorageSpaceChecker {
    override fun getAvailableBytes(): Long {
        val existingDir = resolveExistingDirectory(directory) ?: return directory.usableSpace
        return try {
            StatFs(existingDir.absolutePath).availableBytes
        } catch (_: IllegalArgumentException) {
            existingDir.usableSpace
        }
    }

    private fun resolveExistingDirectory(start: File): File? {
        var current: File? = start
        while (current != null && !current.exists()) {
            current = current.parentFile
        }
        return current
    }
}
