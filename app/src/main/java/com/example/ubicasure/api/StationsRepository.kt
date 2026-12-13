package com.example.ubicasure.api

import com.example.ubicasure.models.Station
import com.example.ubicasure.models.StationResponseParser
import com.example.ubicasure.models.StationRegistration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

class StationHttpException(val statusCode: Int) : IOException("HTTP $statusCode")

class StationRepository(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS).build(),
    private val endpoint: String = "https://ubicasure-back-402661808663.us-central1.run.app/stations"
) {
    suspend fun getStations(lat: Double, lon: Double, searchRadius: Int): List<Station> {
        val url = endpoint.toHttpUrl().newBuilder()
            .addQueryParameter("guatemalaCityLocation", "$lat,$lon")
            .addQueryParameter("searchRadius", searchRadius.toString()).build()
        val response = client.newCall(Request.Builder().url(url).build()).awaitTextResponse()
        if (!response.isSuccessful) throw StationHttpException(response.code)
        if (!response.bodyWasReadable) throw IOException("No se pudo leer la lista de estaciones.")
        return StationResponseParser.parseNearby(response.body)
    }

    /** Compatibilidad con el backend que todavía no incluye el registro en GET /stations. */
    suspend fun resolveRegistrations(
        markers: List<Station>,
        onResolved: (String, StationRegistration) -> Unit
    ) = coroutineScope {
        val requests = Semaphore(4)
        markers.filter { it.stationId == null && it.canStartChat == null }
            .mapNotNull { it.place_id?.takeIf(String::isNotBlank) }
            .distinct()
            .forEach { placeId ->
                launch {
                    requests.withPermit {
                        try {
                            onResolved(placeId, getRegistration(placeId))
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            // Los marcadores siguen disponibles aunque no se pueda verificar su registro.
                        }
                    }
                }
            }
    }

    suspend fun getDetails(marker: Station): Station {
        val placeId = marker.place_id?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("La estación no incluye un identificador para consultar sus detalles.")
        val url = endpoint.toHttpUrl().newBuilder().addPathSegment("details").addPathSegment(placeId).build()
        val response = client.newCall(Request.Builder().url(url).build()).awaitTextResponse()
        if (!response.isSuccessful) throw StationHttpException(response.code)
        if (!response.bodyWasReadable) throw IOException("No se pudieron leer los detalles de la estación.")
        val details = StationResponseParser.parseDetails(response.body, marker)
        return try {
            val registration = getRegistration(placeId)
            details.copy(stationId = registration.stationId, canStartChat = registration.canStartChat,
                chatAvailabilityError = null)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Una falla temporal de MySQL no oculta el teléfono ni los detalles de Google.
            details.copy(stationId = null, canStartChat = null,
                chatAvailabilityError = "No se pudo comprobar si esta estación tiene chat. Intenta de nuevo.")
        }
    }

    suspend fun getRegistration(placeId: String): StationRegistration {
        val url = endpoint.toHttpUrl().newBuilder().addPathSegment("byPlace").addPathSegment(placeId).build()
        val response = client.newCall(Request.Builder().url(url).build()).awaitTextResponse()
        if (!response.isSuccessful) throw StationHttpException(response.code)
        if (!response.bodyWasReadable) throw IOException("No se pudo comprobar la disponibilidad del chat.")
        return StationResponseParser.parseRegistration(response.body)
    }
}
