package com.example.ubicasure.models

import com.google.gson.annotations.SerializedName

data class Chat(
    val id: String = "",
    val users: List<String> = emptyList(),
    val stationId: Long? = null,
    val userName: String? = null,
    val lastMessage: LastMessage? = null,
    @SerializedName("ActiveUser") val activeUser: Boolean? = null,
    @SerializedName("ActiveStation") val activeStation: Boolean? = null
) {
    fun stationName(username: String): String =
        users.getOrNull(1)?.takeIf { it != username && it.isNotBlank() }
            ?: users.firstOrNull { it != username && it.isNotBlank() }
            ?: "Estación"

    fun preview(): String = when {
        lastMessage?.type.equals("Imagen", ignoreCase = true) -> "Imagen"
        else -> lastMessage?.data?.trim()?.replace(Regex("\\s+"), " ")
            ?.takeIf { it.isNotEmpty() } ?: "Abre la conversación"
    }
}

data class LastMessage(
    val id: String? = null,
    val sequence: Long? = null,
    val sender: String? = null,
    val senderName: String? = null,
    val type: String? = null,
    val timestamp: String? = null,
    val data: String? = null
)

data class Message(
    val id: String = "",
    val sender: String = "",
    val senderName: String = "",
    val data: String = "",
    val chatId: String = "",
    val timestamp: String = "",
    val type: String = "",
    val position: String = "",
    // El backend actual lo entrega en lastMessage. Los mensajes usan el sufijo del ID.
    val sequence: Long? = null,
    val transmissionStatus: String? = null,
    val transmissionExpiresAt: Long? = null
) {
    val isTransmission: Boolean
        get() = type.equals("transmision", ignoreCase = true)
}

data class ChatRequest(
    val sender: String,
    val stationId: Long,
    val senderName: String? = null
)

data class StationRegistration(val stationId: Long?, val canStartChat: Boolean)
