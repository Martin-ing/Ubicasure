package com.example.ubicasure.api

import android.content.Context
import com.example.ubicasure.viewModels.AlertCooldownStore

class SharedPreferencesAlertCooldownStore(context: Context) : AlertCooldownStore {
    private val preferences = context.applicationContext
        .getSharedPreferences("ubicasure_alert_cooldowns", Context.MODE_PRIVATE)

    override fun readUntil(userId: String): Long = preferences.getLong("until_$userId", 0L)

    override fun writeUntil(userId: String, untilMillis: Long) {
        preferences.edit().putLong("until_$userId", untilMillis).apply()
    }
}
