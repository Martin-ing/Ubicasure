package com.example.ubicasure.viewModels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ubicasure.models.Message
import com.example.ubicasure.models.MessageTimeline
import com.example.ubicasure.api.MessagesApiService
import com.example.ubicasure.api.MessageRequest
import com.example.ubicasure.api.ChatVisibilityRequest
import com.example.ubicasure.auth.FirebaseTokenProvider
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.File
import java.util.concurrent.TimeUnit

class MessagesViewModel : ViewModel() {
    private val api = Retrofit.Builder()
        .baseUrl("https://ubicasure-back-402661808663.us-central1.run.app/")
        .client(OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS).writeTimeout(90, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false).build())
        .addConverterFactory(GsonConverterFactory.create()).build()
        .create(MessagesApiService::class.java)
    private val db = FirebaseFirestore.getInstance()
    private var messagesListener: ListenerRegistration? = null
    private var polling: Job? = null
    private var historyRequest: Job? = null
    private var generation = 0
    private var snapshotRevision = 0
    private var activeChatId: String? = null
    private var previousChatId: String? = null
    private val confirmedMessages = linkedMapOf<String, Message>()

    private val _messages = MutableStateFlow<List<Message>>(emptyList())
    val messages: StateFlow<List<Message>> = _messages
    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading
    private val _errorMsg = MutableStateFlow<String?>(null)
    val errorMsg: StateFlow<String?> = _errorMsg
    private val _isSending = MutableStateFlow(false)
    val isSending: StateFlow<Boolean> = _isSending
    private val _isHiding = MutableStateFlow(false)
    val isHiding: StateFlow<Boolean> = _isHiding

    fun loadMessages(chatId: String) {
        stopListening()
        if (chatId.isBlank()) return
        if (previousChatId != chatId) {
            _messages.value = emptyList()
            confirmedMessages.clear()
        }
        previousChatId = chatId
        activeChatId = chatId
        snapshotRevision = 0
        val current = generation
        _isLoading.value = _messages.value.isEmpty()
        _errorMsg.value = null
        refreshMessages()
        // timestamp es texto es-GT. orderBy(timestamp) ordena letras, no fechas,
        // y además obliga a crear un índice compuesto. Ordenamos en memoria.
        messagesListener = db.collection("messages").whereEqualTo("chatId", chatId)
            .addSnapshotListener { snapshot, error ->
                if (current != generation) return@addSnapshotListener
                if (error != null) {
                    startPolling(chatId, current)
                    return@addSnapshotListener
                }
                if (snapshot != null) {
                    if (snapshot.metadata.isFromCache &&
                        (_messages.value.isNotEmpty() || snapshot.documents.isEmpty())) return@addSnapshotListener
                    val messages = snapshot.documents.mapNotNull { doc ->
                        runCatching { doc.toObject(Message::class.java)?.copy(id = doc.id) }.getOrNull()
                    }
                    if (!snapshot.metadata.isFromCache) snapshotRevision++
                    publish(messages)
                }
            }
    }

    private fun publish(messages: List<Message>) {
        messages.forEach { confirmedMessages.remove(it.id) }
        _messages.value = MessageTimeline.ordered(messages + confirmedMessages.values)
        _isLoading.value = false
        _errorMsg.value = null
    }

    private fun startPolling(chatId: String, current: Int) {
        if (polling?.isActive == true) return
        polling = viewModelScope.launch {
            while (current == generation) {
                if (activeChatId == chatId) refreshMessages()
                delay(10_000L)
            }
        }
    }

    fun refreshMessages() {
        val chatId = activeChatId ?: return
        if (historyRequest?.isActive == true) return
        val current = generation
        val revision = snapshotRevision
        _isLoading.value = _messages.value.isEmpty()
        _errorMsg.value = null
        historyRequest = viewModelScope.launch {
            try {
                val messages = api.getMessagesByChat(FirebaseTokenProvider.getAuthorizationHeader(), chatId)
                if (current == generation && revision == snapshotRevision) publish(messages)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                if (current == generation && revision == snapshotRevision) {
                    _errorMsg.value = "No se pudieron actualizar los mensajes. Revisa tu conexión."
                }
            } finally {
                if (current == generation) _isLoading.value = false
            }
        }
    }

    fun stopListening() {
        generation++
        messagesListener?.remove()
        messagesListener = null
        polling?.cancel()
        historyRequest?.cancel()
        activeChatId = null
        _isLoading.value = false
    }

    override fun onCleared() {
        stopListening()
        super.onCleared()
    }

    fun sendMessage(chatId: String, sender: String, senderName: String, text: String,
        onSuccess: () -> Unit, onError: (String) -> Unit) {
        if (text.isBlank()) return
        send(chatId, onSuccess, onError) {
            api.sendMessage(FirebaseTokenProvider.getAuthorizationHeader(),
                MessageRequest(chatId, sender, senderName.trim().ifBlank { sender }, data = text.trim()))
        }
    }

    fun sendImage(chatId: String, sender: String, senderName: String, imageFile: File,
        onSuccess: () -> Unit, onError: (String) -> Unit, mimeType: String = "image/jpeg") {
        if (_isSending.value || _isHiding.value) {
            imageFile.delete()
            return
        }
        send(chatId, onSuccess, onError, cleanup = { imageFile.delete() }) {
            val image = MultipartBody.Part.createFormData("data", imageFile.name,
                imageFile.asRequestBody(mimeType.toMediaType()))
            fun part(value: String) = value.toRequestBody("text/plain".toMediaType())
            api.sendImageMessage(FirebaseTokenProvider.getAuthorizationHeader(), image, part(chatId), part(sender),
                part(senderName.trim().ifBlank { sender }), part("Imagen"), part("right"))
        }
    }

    private fun send(chatId: String, onSuccess: () -> Unit, onError: (String) -> Unit,
        cleanup: () -> Unit = {}, action: suspend () -> Message) {
        if (_isSending.value || _isHiding.value) return
        _isSending.value = true
        viewModelScope.launch {
            try {
                val message = action()
                if (message.id.isNotBlank() && message.chatId == chatId && activeChatId == chatId) {
                    if (_messages.value.none { it.id == message.id }) confirmedMessages[message.id] = message
                    _messages.value = MessageTimeline.ordered(_messages.value.filterNot { it.id == message.id } + message)
                }
                onSuccess()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                onError(when {
                    error is HttpException && error.code() == 404 -> "Este chat ya no está disponible."
                    error is HttpException && error.code() == 413 -> "La imagen es demasiado grande."
                    else -> "No se pudo confirmar el envío. Revisa la conversación antes de intentarlo de nuevo."
                })
            } finally {
                cleanup()
                _isSending.value = false
            }
        }
    }

    fun hideChat(chatId: String, onSuccess: () -> Unit, onError: (String) -> Unit) {
        if (_isHiding.value || _isSending.value) return
        _isHiding.value = true
        viewModelScope.launch {
            try {
                api.setVisibility(FirebaseTokenProvider.getAuthorizationHeader(), chatId, ChatVisibilityRequest(false)).close()
                stopListening()
                onSuccess()
            } catch (error: CancellationException) {
                throw error
            } catch (error: HttpException) {
                if (error.code() == 404) {
                    stopListening()
                    onSuccess()
                } else onError("No se pudo ocultar el chat. Intenta de nuevo.")
            } catch (_: Exception) {
                onError("No se pudo ocultar el chat. Revisa tu conexión.")
            } finally {
                _isHiding.value = false
            }
        }
    }
}
