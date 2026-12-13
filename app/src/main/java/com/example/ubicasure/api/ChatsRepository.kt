package com.example.ubicasure.api

import com.example.ubicasure.models.Chat
import com.example.ubicasure.models.ChatRequest
import com.example.ubicasure.models.Station
import com.example.ubicasure.auth.FirebaseTokenProvider
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import java.util.concurrent.TimeUnit

interface ChatApiService {
    @GET("chats/getByUsername/{username}")
    suspend fun getChatsByUsername(@Header("Authorization") authorization: String,
        @Path("username") username: String): List<Chat>

    @POST("chats/")
    suspend fun createChat(@Header("Authorization") authorization: String, @Body body: ChatRequest): Chat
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
        api.getChatsByUsername(FirebaseTokenProvider.getAuthorizationHeader(), username)
            .filter { it.activeUser != false }
    } catch (error: HttpException) {
        if (error.code() == 404) emptyList() else throw error
    }

    suspend fun findOrCreate(sender: String, senderName: String?, station: Station): Chat {
        val stationId = station.stationId
        require(station.canStartChat == true && stationId != null && stationId in 1L..4294967295L) {
            "Esta estación todavía no tiene el chat habilitado."
        }
        // POST reutiliza el mismo historial y reactiva ActiveUser si estaba oculto.
        // La búsqueda por ambos usuarios no reactiva la conversación.
        return api.createChat(FirebaseTokenProvider.getAuthorizationHeader(), ChatRequest(sender, stationId,
            senderName?.trim()?.takeIf { it.isNotEmpty() && it != sender }))
            .also { check(it.id.isNotBlank()) { "El servidor no devolvió el identificador del chat." } }
    }
}
