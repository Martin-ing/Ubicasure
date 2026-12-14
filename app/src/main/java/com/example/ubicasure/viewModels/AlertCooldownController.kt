package com.example.ubicasure.viewModels

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.Locale

interface AlertCooldownStore {
    fun readUntil(userId: String): Long
    fun writeUntil(userId: String, untilMillis: Long)
}

/** El plazo se persiste por usuario. Dentro de la sesión se usa un reloj monotónico. */
class AlertCooldownController(
    private val scope: CoroutineScope,
    private val store: AlertCooldownStore,
    private val wallNow: () -> Long = System::currentTimeMillis,
    private val elapsedNow: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    companion object { const val DURATION_MILLIS = 30 * 60 * 1000L }

    private val _remaining = MutableStateFlow(0L)
    val remaining: StateFlow<Long> = _remaining
    private var userId: String? = null
    private var untilElapsed = 0L
    private var timer: Job? = null

    fun setUser(id: String?) {
        if (id == userId) return
        timer?.cancel()
        userId = id
        val remaining = id?.let {
            (runCatching { store.readUntil(it) }.getOrDefault(0L) - wallNow()).coerceIn(0L, DURATION_MILLIS)
        } ?: 0L
        untilElapsed = elapsedNow() + remaining
        remainingNow()
        startTimer()
    }

    /** Solo se llama después de que POST /alerts haya respondido con éxito. */
    fun onAlertAccepted(id: String, activeRemainingMillis: Long? = null) {
        val remaining = (activeRemainingMillis ?: DURATION_MILLIS).coerceIn(0L, DURATION_MILLIS)
        if (id == userId) {
            timer?.cancel()
            untilElapsed = elapsedNow() + remaining
            remainingNow()
            startTimer()
        }
        // Un fallo del almacenamiento local no debe convertir un 2xx en un error de envío.
        runCatching { store.writeUntil(id, wallNow() + remaining) }
    }

    fun remainingNow(): Long {
        val value = if (userId == null) 0L else (untilElapsed - elapsedNow()).coerceIn(0L, DURATION_MILLIS)
        _remaining.value = value
        return value
    }

    private fun startTimer() {
        if (remainingNow() <= 0) return
        timer = scope.launch {
            while (true) {
                val left = remainingNow()
                if (left <= 0) break
                delay(minOf(1000L, left))
            }
        }
    }
}

fun formatAlertCooldown(remainingMillis: Long): String {
    val seconds = (remainingMillis.coerceIn(0L, AlertCooldownController.DURATION_MILLIS) + 999L) / 1000L
    return String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
}
