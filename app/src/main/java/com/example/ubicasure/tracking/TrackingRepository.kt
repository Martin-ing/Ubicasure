package com.example.ubicasure.tracking

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class TrackingHttpException(val statusCode: Int) : IOException("No fue posible consultar el seguimiento ($statusCode).")

class TrackingRepository(
    private val baseUrl: String = TrackingViewerProtocol.BASE_URL,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
) {
    private val socketClient = client.newBuilder().callTimeout(0, TimeUnit.MILLISECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS).pingInterval(10, TimeUnit.SECONDS).retryOnConnectionFailure(false).build()

    suspend fun active(authorization: String): List<TrackingOffer> = suspendCancellableCoroutine { continuation ->
        val request = Request.Builder().url(TrackingViewerProtocol.activeUrl(baseUrl))
            .header("Authorization", authorization).header("Cache-Control", "no-store").build()
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, error: IOException) {
                if (continuation.isActive) continuation.resumeWithException(error)
            }
            override fun onResponse(call: Call, response: Response) {
                val result = runCatching {
                    response.use {
                        if (!it.isSuccessful) throw TrackingHttpException(it.code)
                        TrackingViewerProtocol.parseOffers(it.body?.string().orEmpty())
                    }
                }
                if (continuation.isActive) result.fold(continuation::resume, continuation::resumeWithException)
            }
        })
    }

    fun watch(authorization: String, trackingId: String, listener: WebSocketListener): WebSocket =
        socketClient.newWebSocket(Request.Builder().url(TrackingViewerProtocol.watchUrl(baseUrl, trackingId))
            .header("Authorization", authorization).build(), listener)

    fun close() {
        client.dispatcher.cancelAll()
        client.connectionPool.evictAll()
        client.dispatcher.executorService.shutdown()
    }
}
