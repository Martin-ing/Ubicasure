package com.example.ubicasure.viewModels

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed class UserChatAccessState {
    object Checking : UserChatAccessState()
    object Allowed : UserChatAccessState()
    object LowReliability : UserChatAccessState()
    data class Unavailable(val message: String) : UserChatAccessState()
}

/** Mismos cuartiles que el backend. Los usuarios antiguos sin puntaje comienzan en 30. */
internal fun userChatAccessFor(reliability: Int?): UserChatAccessState =
    if ((reliability ?: 30).coerceIn(0, 100) < 25) UserChatAccessState.LowReliability
    else UserChatAccessState.Allowed

class UserChatAccessController(
    private val scope: CoroutineScope,
    private val loadReliability: suspend () -> Int?
) {
    private val _state = MutableStateFlow<UserChatAccessState>(UserChatAccessState.Checking)
    val state: StateFlow<UserChatAccessState> = _state
    private var request: Job? = null
    private var generation = 0

    fun refresh() {
        request?.cancel()
        val current = ++generation
        _state.value = UserChatAccessState.Checking
        request = scope.launch { loadAndPublish(current) }
    }

    /** Volver a consultar al pulsar el botón para no usar un puntaje desactualizado. */
    suspend fun verify(): Boolean {
        request?.cancel()
        request = null
        return loadAndPublish(++generation)
    }

    private suspend fun loadAndPublish(current: Int): Boolean {
        val result = try {
            userChatAccessFor(loadReliability())
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            UserChatAccessState.Unavailable("No se pudo comprobar tu acceso al chat. Intenta de nuevo.")
        }
        if (current != generation) return false
        _state.value = result
        return result is UserChatAccessState.Allowed
    }

    fun clear() {
        generation++
        request?.cancel()
        request = null
        _state.value = UserChatAccessState.Checking
    }
}
