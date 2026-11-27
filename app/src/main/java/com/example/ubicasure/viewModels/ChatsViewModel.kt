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
    private var previousUsername: String? = null
    private var generation = 0
    private var snapshotRevision = 0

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
        if (previousUsername != username) _chats.value = emptyList()
        previousUsername = username
        this.username = username
        snapshotRevision = 0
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
                if (snapshot != null) {
                    if (snapshot.metadata.isFromCache &&
                        (_chats.value.isNotEmpty() || snapshot.documents.isEmpty())) return@addSnapshotListener
                    val chats = snapshot.documents.mapNotNull { doc ->
                        runCatching { doc.toObject(Chat::class.java)?.copy(id = doc.id) }.getOrNull()
                    }
                    if (!snapshot.metadata.isFromCache) snapshotRevision++
                    _chats.value = MessageTimeline.orderedChats(chats, username)
                    _loading.value = false
                    _error.value = null
                }
            }
    }

    fun refreshChats() {
        val user = username ?: return
        if (request?.isActive == true) return
        val current = generation
        val revision = snapshotRevision
        _loading.value = _chats.value.isEmpty()
        _error.value = null
        request = viewModelScope.launch {
            try {
                val chats = repository.getChats(user)
                // No sobrescribir una actualización en vivo con una respuesta HTTP anterior.
                if (current == generation && revision == snapshotRevision) {
                    _chats.value = MessageTimeline.orderedChats(chats, user)
                    _error.value = null
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                if (current == generation && revision == snapshotRevision) {
                    _error.value = "No se pudieron cargar los chats. Revisa tu conexión e intenta de nuevo."
                }
            } finally {
                if (current == generation) _loading.value = false
            }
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
        polling?.cancel()
        username = null
        _loading.value = false
    }

    override fun onCleared() {
        stopListening()
        super.onCleared()
    }
}
