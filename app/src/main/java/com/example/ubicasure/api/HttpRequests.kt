package com.example.ubicasure.api

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class TextHttpResponse(val code: Int, val body: String, val bodyWasReadable: Boolean) {
    val isSuccessful: Boolean get() = code in 200..299
}

/** Conserva el código HTTP aunque se interrumpa la lectura del cuerpo. */
internal suspend fun Call.awaitTextResponse(): TextHttpResponse = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (continuation.isActive) continuation.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            val result = runCatching {
                response.use {
                    val body = runCatching { it.body?.string().orEmpty() }
                    TextHttpResponse(it.code, body.getOrDefault(""), body.isSuccess)
                }
            }
            if (continuation.isActive) result.fold(
                onSuccess = { continuation.resume(it) },
                onFailure = { continuation.resumeWithException(it) }
            )
        }
    })
}
