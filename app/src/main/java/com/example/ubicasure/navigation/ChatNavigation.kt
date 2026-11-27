package com.example.ubicasure.navigation

import android.net.Uri

object ChatNavigation {
    const val MESSAGES_ROUTE = "messages/{chatId}/{usuario}?stationName={stationName}"

    fun messages(chatId: String, username: String, stationName: String): String =
        "messages/${Uri.encode(chatId)}/${Uri.encode(username)}?stationName=${Uri.encode(stationName)}"
}
