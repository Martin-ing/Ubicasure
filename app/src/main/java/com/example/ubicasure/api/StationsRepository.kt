package com.example.ubicasure.api

import com.example.ubicasure.models.Station
import com.example.ubicasure.models.StationResponseParser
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

    suspend fun getDetails(marker: Station): Station {
        val placeId = marker.place_id?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("La estación no incluye un identificador para consultar sus detalles.")
        val url = endpoint.toHttpUrl().newBuilder().addPathSegment("details").addPathSegment(placeId).build()
        val response = client.newCall(Request.Builder().url(url).build()).awaitTextResponse()
        if (!response.isSuccessful) throw StationHttpException(response.code)
        if (!response.bodyWasReadable) throw IOException("No se pudieron leer los detalles de la estación.")
        return StationResponseParser.parseDetails(response.body, marker)
    }
}
