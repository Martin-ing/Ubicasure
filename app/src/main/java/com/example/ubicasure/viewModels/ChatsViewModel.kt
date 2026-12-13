package com.example.ubicasure.viewModels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ubicasure.api.ChatsRepository
import com.example.ubicasure.models.Chat
import com.example.ubicasure.models.MessageTimeline
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class ChatViewModel : ViewModel() {
    private val repository = ChatsRepository()
    private val db = FirebaseFirestore.getInstance()
    private var listener: ListenerRegistration? = null
    private var request: Job? = null
    private var polling: Job? = null
    private var username: String? = null
    private var generation = 0
    private var refreshPending = false

    private val _chats = MutableStateFlow<List<Chat>>(emptyList())
    val chats: StateFlow<List<Chat>> = _chats
    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    fun loadChats(username: String) {
        stopListening()
        if (username.isBlank() || username == "sin usuario") {
            _chats.value = emptyList()
            return
        }
        // No volver a mostrar una conversación recién ocultada al regresar desde ella.
        _chats.value = emptyList()
        this.username = username
        val current = generation
        _loading.value = _chats.value.isEmpty()
        _error.value = null
        refreshChats()
        listener = db.collection("chats").whereArrayContains("users", username)
            .addSnapshotListener { snapshot, error ->
                if (current != generation) return@addSnapshotListener
                if (error != null) {
                    // El REST permite continuar cuando las reglas de Firestore impiden la lectura directa.
                    startPolling(current)
                    return@addSnapshotListener
                }
                // Firestore avisa de cambios. El REST aplica ActiveUser y no usa
                // caché local que pueda volver a mostrar conversaciones ocultas.
                if (snapshot != null && !snapshot.metadata.isFromCache) refreshChats()
            }
    }

    fun refreshChats() {
        val user = username ?: return
        if (request?.isActive == true) {
            refreshPending = true
            return
        }
        val current = generation
        _loading.value = _chats.value.isEmpty()
        _error.value = null
        request = viewModelScope.launch {
            do {
                refreshPending = false
                try {
                    val chats = repository.getChats(user)
                    if (current == generation) {
                        _chats.value = MessageTimeline.orderedChats(chats, user)
                        _error.value = null
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    if (current == generation) {
                        _error.value = "No se pudieron cargar los chats. Revisa tu conexión e intenta de nuevo."
                    }
                } finally {
                    if (current == generation) _loading.value = false
                }
            } while (refreshPending && current == generation)
        }
    }

    private fun startPolling(current: Int) {
        if (polling?.isActive == true) return
        polling = viewModelScope.launch {
            while (current == generation) {
                refreshChats()
                delay(10_000L)
            }
        }
    }

    fun stopListening() {
        generation++
        listener?.remove()
        listener = null
        request?.cancel()
        request = null
        polling?.cancel()
        polling = null
        username = null
        refreshPending = false
        _loading.value = false
    }

    override fun onCleared() {
        stopListening()
        super.onCleared()
    }
}
