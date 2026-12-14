package com.example.ubicasure.api

import android.content.Context
import com.example.ubicasure.viewModels.AlertCooldownController
import com.example.ubicasure.viewModels.AlertCooldownStore

class SharedPreferencesAlertCooldownStore(context: Context) : AlertCooldownStore {
    private val preferences = context.applicationContext
        .getSharedPreferences("ubicasure_alert_cooldowns", Context.MODE_PRIVATE)

    override fun readUntil(userId: String): Long {
        val until = preferences.getLong("until_$userId", 0L)
        if (until == 0L) return 0L
        // Los plazos guardados antes de la actualización se calcularon con 20 minutos.
        val storedDuration = preferences.getLong("duration_$userId", LEGACY_DURATION_MILLIS)
        return until + (AlertCooldownController.DURATION_MILLIS - storedDuration)
    }

    override fun writeUntil(userId: String, untilMillis: Long) {
        preferences.edit()
            .putLong("until_$userId", untilMillis)
            .putLong("duration_$userId", AlertCooldownController.DURATION_MILLIS)
            .apply()
    }

    private companion object {
        const val LEGACY_DURATION_MILLIS = 20 * 60 * 1000L
    }
}
