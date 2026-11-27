package com.example.ubicasure.api

import com.example.ubicasure.models.Message
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path

interface MessagesApiService {
    @GET("messages/getByChat/{chatId}")
    suspend fun getMessagesByChat(@Path("chatId") chatId: String): List<Message>

    @POST("messages/")
    suspend fun sendMessage(@Body body: MessageRequest): Message

    // DELETE /chats responde texto, no un objeto con success y message.
    @DELETE("chats/{chatId}")
    suspend fun deleteChat(@Path("chatId") chatId: String): ResponseBody

    @Multipart
    @POST("messages/")
    suspend fun sendImageMessage(
        @Part image: MultipartBody.Part,
        @Part("chatId") chatId: RequestBody,
        @Part("sender") sender: RequestBody,
        @Part("senderName") senderName: RequestBody,
        @Part("type") type: RequestBody,
        @Part("position") position: RequestBody
    ): Message
}

data class MessageRequest(
    val chatId: String,
    val sender: String,
    val senderName: String,
    val type: String = "Texto",
    val position: String = "right",
    val data: String
)
