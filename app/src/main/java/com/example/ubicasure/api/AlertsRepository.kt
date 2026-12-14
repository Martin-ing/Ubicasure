package com.example.ubicasure.api

import com.example.ubicasure.models.AlertResponse
import com.example.ubicasure.models.AlertResponseParser
import com.example.ubicasure.models.AlertAnalysisResponse
import com.example.ubicasure.models.AlertAnalysisResponseParser
import kotlinx.coroutines.delay
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

data class AlertImageAttachment(val file: File, val mimeType: String)

data class ActiveAlert(val receipt: AlertResponse, val analysis: AlertAnalysisResponse?)

class AlertHttpException(val statusCode: Int) : IOException("HTTP $statusCode")

class AlertsRepository(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .callTimeout(240, TimeUnit.SECONDS)
        // POST crea un registro: no reintentarlo automáticamente.
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .followSslRedirects(false)
        .build(),
    private val endpoint: String =
        "https://ubicasure-back-402661808663.us-central1.run.app/alerts"
) {
    suspend fun sendAlert(
        authorization: String,
        latitude: Double,
        longitude: Double,
        image: AlertImageAttachment? = null
    ): AlertResponse {
        require(latitude.isFinite() && latitude in -90.0..90.0)
        require(longitude.isFinite() && longitude in -180.0..180.0)

        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("latitude", latitude.toString())
            .addFormDataPart("longitude", longitude.toString())

        image?.let {
            multipart.addFormDataPart(
                "images", // Nombre esperado por upload.array("images").
                "alerta.${it.file.extension.ifBlank { "jpg" }}",
                it.file.asRequestBody(it.mimeType.toMediaType())
            )
        }

        val payload = multipart.build()
        val singleAttemptBody = object : RequestBody() {
            override fun contentType() = payload.contentType()
            override fun contentLength() = payload.contentLength()
            override fun writeTo(sink: BufferedSink) = payload.writeTo(sink)
            // Evitar también repeticiones de POST por respuestas 408/503.
            override fun isOneShot() = true
        }
        val request = Request.Builder()
            .url(endpoint)
            .header("Authorization", authorization)
            .post(singleAttemptBody)
            .build()

        val response = client.newCall(request).awaitTextResponse()
        if (!response.isSuccessful) throw AlertHttpException(response.code)
        // Un 2xx ya confirmó el registro, aunque se interrumpa el cuerpo.
        return AlertResponseParser.parse(response.body, image != null)
    }

    suspend fun getActiveAlert(authorization: String): ActiveAlert? {
        val url = endpoint.toHttpUrl().newBuilder().addPathSegment("active").build()
        val request = Request.Builder().url(url).header("Authorization", authorization).build()
        val response = client.newCall(request).awaitTextResponse()
        if (response.code == 204) return null
        if (!response.isSuccessful) throw AlertHttpException(response.code)

        val receipt = AlertResponseParser.parse(response.body, imageWasAttached = false)
        val id = receipt.alertId
        if (!response.bodyWasReadable || !receipt.responseWasReadable || id == null || id <= 0 ||
            receipt.activeRemainingMillis == null) {
            throw IOException("No se pudo leer la última alerta.")
        }
        val analysis = receipt.analysis?.takeIf { it.isJsonArray && it.asJsonArray.size() > 0 }?.let {
            AlertAnalysisResponseParser.parse(response.body).also { result ->
                if (!result.responseWasReadable || result.alertId != id) {
                    throw IOException("No se pudo leer el análisis guardado.")
                }
            }
        }
        return ActiveAlert(receipt, analysis)
    }

    suspend fun analyzeAlert(authorization: String, alertId: Long): AlertAnalysisResponse {
        require(alertId > 0)
        val payload = "{}".toRequestBody("application/json".toMediaType())
        val oneShotBody = object : RequestBody() {
            override fun contentType() = payload.contentType()
            override fun contentLength() = payload.contentLength()
            override fun writeTo(sink: BufferedSink) = payload.writeTo(sink)
            // El endpoint también solicita notificaciones. No repetir el POST.
            override fun isOneShot() = true
        }
        val url = endpoint.toHttpUrl().newBuilder().addPathSegment(alertId.toString())
            .addPathSegment("analyze").build()
        val request = Request.Builder().url(url).header("Authorization", authorization)
            .post(oneShotBody).build()
        while (true) {
            val response = client.newCall(request).awaitTextResponse()
            if (response.code == 202) {
                // El backend ya está procesando esta alerta. Puede devolver el resultado en la próxima consulta.
                delay(3_000)
                continue
            }
            // El backend devuelve 502 con un resultado estructurado si fallan todas las imágenes.
            if (!response.isSuccessful && response.code != 502) throw AlertHttpException(response.code)
            val result = AlertAnalysisResponseParser.parse(response.body, response.code)
            if (!response.bodyWasReadable || !result.responseWasReadable || result.alertId != alertId) {
                if (!response.isSuccessful) throw AlertHttpException(response.code)
                throw IOException("No se pudo leer el resultado del análisis de esta alerta.")
            }
            return result
        }
    }
}
