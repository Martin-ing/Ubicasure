package com.example.ubicasure.api

import com.example.ubicasure.models.Chat
import com.example.ubicasure.models.ChatRequest
import com.example.ubicasure.models.MessageTimeline
import com.example.ubicasure.models.Station
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

interface ChatApiService {
    @GET("chats/getByUsername/{username}")
    suspend fun getChatsByUsername(@Path("username") username: String): List<Chat>

    @GET("chats/getByBothUsers/{user1}/{user2}")
    suspend fun getChatByBothUsers(@Path("user1") user1: String, @Path("user2") user2: String,
        @Query("stationId") stationId: Long): Chat

    @POST("chats/")
    suspend fun createChat(@Body body: ChatRequest): Chat
}

class ChatsRepository(
    baseUrl: String = "https://ubicasure-back-402661808663.us-central1.run.app/",
    client: OkHttpClient = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS).retryOnConnectionFailure(false).build()
) {
    private val api = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(client)
        .addConverterFactory(GsonConverterFactory.create()).build()
        .create(ChatApiService::class.java)

    suspend fun getChats(username: String): List<Chat> = try {
        api.getChatsByUsername(username)
    } catch (error: HttpException) {
        if (error.code() == 404) emptyList() else throw error
    }

    suspend fun findOrCreate(sender: String, senderName: String?, station: Station): Chat {
        val stationId = station.stationId
        require(station.canStartChat == true && stationId != null && stationId in 1L..4294967295L) {
            "Esta estación todavía no tiene el chat habilitado."
        }
        // El ID permite reutilizar el chat aunque el nombre de Google o de MySQL haya cambiado.
        val existing = MessageTimeline.orderedChats(getChats(sender), sender)
            .firstOrNull { it.stationId == stationId }
        if (existing != null) return existing

        // Conservar el filtro de estación para recuperar los documentos antiguos sin stationId.
        val legacy = try {
            api.getChatByBothUsers(sender, station.name, stationId)
        } catch (error: HttpException) {
            if (error.code() == 404) null else throw error
        }
        if (legacy != null) return legacy
        return api.createChat(ChatRequest(sender, stationId,
            senderName?.trim()?.takeIf { it.isNotEmpty() && it != sender }))
            .also { check(it.id.isNotBlank()) { "El servidor no devolvió el identificador del chat." } }
    }
}
