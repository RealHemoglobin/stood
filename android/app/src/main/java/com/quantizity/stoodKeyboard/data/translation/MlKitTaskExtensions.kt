package com.quantizity.stoodKeyboard.data.translation

import com.google.android.gms.tasks.Task
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Suspende hasta que un [Task] de Google Play Services / ML Kit se complete,
 * sin añadir la dependencia `kotlinx-coroutines-play-services`.
 */
suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { continuation ->
    addOnCompleteListener { task ->
        if (task.isCanceled) {
            continuation.cancel()
            return@addOnCompleteListener
        }
        val exception = task.exception
        if (exception != null) {
            continuation.resumeWithException(exception)
        } else {
            @Suppress("UNCHECKED_CAST")
            continuation.resume(task.result as T)
        }
    }
}
