package com.example.ubicasure.viewModels

import android.app.Application
import android.content.Context
import android.os.SystemClock
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.example.ubicasure.models.Station
import com.example.ubicasure.auth.FirebaseTokenProvider
import com.example.ubicasure.api.AlertHttpException
import com.example.ubicasure.api.AlertImageAttachment
import com.example.ubicasure.api.AlertsRepository
import com.example.ubicasure.api.StationRepository
import com.example.ubicasure.api.ChatsRepository
import com.example.ubicasure.navigation.ChatNavigation
import com.example.ubicasure.api.SharedPreferencesAlertCooldownStore
import com.example.ubicasure.api.UserProfileRepository
import com.google.firebase.auth.FirebaseAuth
import com.example.ubicasure.models.AlertResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.io.IOException
import java.io.File
import java.util.Locale

sealed class AlertSendState {
    object Idle : AlertSendState()
    object Sending : AlertSendState()
    data class Success(val response: AlertResponse) : AlertSendState()
    data class Error(val message: String, val deliveryUncertain: Boolean = false) : AlertSendState()
}

enum class AlertRecoveryState { Idle, Loading, Unavailable }

class MapViewModel(application: Application) : AndroidViewModel(application) {

    private val auth = FirebaseAuth.getInstance()
    private val cooldown = AlertCooldownController(
        viewModelScope, SharedPreferencesAlertCooldownStore(application),
        elapsedNow = SystemClock::elapsedRealtime
    )
    val alertCooldownRemaining = cooldown.remaining
    override fun onCleared() {
        auth.removeAuthStateListener(cooldownAuthListener)
        super.onCleared()
    }

    private val repository = StationRepository()
    private val alertsRepository = AlertsRepository()
    private val analysisController = AlertAnalysisController(viewModelScope) { alertId ->
        alertsRepository.analyzeAlert(FirebaseTokenProvider.getAuthorizationHeader(), alertId)
    }
    val lastAlertResult = analysisController.state
    private val detailsController = StationDetailsController(viewModelScope, repository::getDetails)
    val stationDetails = detailsController.state
    private val userProfiles = UserProfileRepository()
    private val chatAccessController = UserChatAccessController(viewModelScope) {
        userProfiles.currentProfile().reliability
    }
    val chatAccess = chatAccessController.state

    fun selectStation(station: Station) {
        detailsController.select(station)
        chatAccessController.refresh()
    }
    fun retryStationDetails() = detailsController.retry()
    fun refreshChatAccess() = chatAccessController.refresh()
    fun dismissStationDetails() {
        detailsController.dismiss()
        chatAccessController.clear()
    }

    private val _alertState = MutableStateFlow<AlertSendState>(AlertSendState.Idle)
    val alertState: StateFlow<AlertSendState> = _alertState

    private val _alertRecovery = MutableStateFlow(AlertRecoveryState.Idle)
    val alertRecovery: StateFlow<AlertRecoveryState> = _alertRecovery
    private var alertUserId = auth.currentUser?.uid
    private var recoveryJob: Job? = null
    private var recoveryGeneration = 0
    private var sendAlertJob: Job? = null
    private val cooldownAuthListener = FirebaseAuth.AuthStateListener {
        val uid = it.currentUser?.uid
        if (uid != alertUserId) {
            selectAlertUser(uid)
            refreshLatestAlert()
        }
    }

    init {
        cooldown.setUser(alertUserId)
        auth.addAuthStateListener(cooldownAuthListener)
    }

    private fun selectAlertUser(uid: String?) {
        if (uid == alertUserId) return
        alertUserId = uid
        cancelAlertRecovery()
        sendAlertJob?.cancel()
        cooldown.setUser(uid)
        analysisController.clear()
        _alertState.value = AlertSendState.Idle
    }

    private fun cancelAlertRecovery() {
        recoveryGeneration++
        recoveryJob?.cancel()
        _alertRecovery.value = AlertRecoveryState.Idle
    }

    fun refreshLatestAlert() {
        val uid = auth.currentUser?.uid
        selectAlertUser(uid)
        cooldown.remainingNow()
        if (uid == null || recoveryJob?.isActive == true || _alertState.value is AlertSendState.Sending) return

        val generation = ++recoveryGeneration
        _alertRecovery.value = AlertRecoveryState.Loading
        recoveryJob = viewModelScope.launch {
            try {
                val latest = alertsRepository.getActiveAlert(FirebaseTokenProvider.getAuthorizationHeader())
                if (generation != recoveryGeneration || uid != auth.currentUser?.uid) return@launch
                if (latest != null) {
                    cooldown.onAlertAccepted(uid, latest.receipt.activeRemainingMillis)
                    analysisController.restore(latest.receipt, latest.analysis)
                }
                _alertRecovery.value = AlertRecoveryState.Idle
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                if (generation == recoveryGeneration) _alertRecovery.value = AlertRecoveryState.Unavailable
            }
        }
    }

    private val chatsRepository = ChatsRepository()
    private val _chatStarting = MutableStateFlow(false)
    val chatStarting: StateFlow<Boolean> = _chatStarting

    private val _stations = MutableStateFlow<List<Station>>(emptyList())
    val stations: StateFlow<List<Station>> = _stations

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading

    private val _stationsLoadVersion = MutableStateFlow(0)
    val stationsLoadVersion: StateFlow<Int> = _stationsLoadVersion

    private val _stationsError = MutableStateFlow<String?>(null)
    val stationsError: StateFlow<String?> = _stationsError

    private var stationsJob: Job? = null
    private var stationsGeneration = 0

    fun obtenerEstaciones(lat: Double, lon: Double, searchRadius: Int) {
        stationsJob?.cancel()
        val current = ++stationsGeneration
        stationsJob = viewModelScope.launch {
            _isLoading.value = true
            try {
                _stations.value = repository.getStations(lat, lon, searchRadius)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _stationsError.value = "No se pudieron cargar las estaciones. Revisa tu conexión."
                return@launch
            } finally {
                if (current == stationsGeneration) {
                    _isLoading.value = false
                    _stationsLoadVersion.value += 1
                }
            }
            if (current != stationsGeneration) return@launch
            repository.resolveRegistrations(_stations.value) { placeId, registration ->
                if (current == stationsGeneration) {
                    _stations.value = _stations.value.map { station ->
                        if (station.place_id == placeId) station.copy(
                            stationId = registration.stationId,
                            canStartChat = registration.canStartChat
                        ) else station
                    }
                }
            }
        }
    }

    fun clearStationsError() {
        _stationsError.value = null
    }

    fun sendPanicAlert(context: Context, lat: Double, lon: Double, imageUri: Uri? = null) {
        // Bloquear pulsaciones dobles antes de lanzar la corrutina.
        if (_alertState.value is AlertSendState.Sending ||
            _alertState.value is AlertSendState.Success) return

        val senderUid = auth.currentUser?.uid
        selectAlertUser(senderUid)
        val remaining = cooldown.remainingNow()
        if (remaining > 0L) {
            _alertState.value = AlertSendState.Error(
                "Puedes enviar otra alerta en ${formatAlertCooldown(remaining)}."
            )
            return
        }

        if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) {
            _alertState.value = AlertSendState.Error("No hay una ubicación válida para enviar la alerta.")
            return
        }

        val appContext = context.applicationContext
        cancelAlertRecovery()
        _alertState.value = AlertSendState.Sending
        sendAlertJob = viewModelScope.launch {
            var attachment: AlertImageAttachment? = null
            var requestStarted = false
            try {
                withContext(Dispatchers.IO) {
                    attachment = imageUri?.let { copyAlertImage(appContext, it) }
                }
                val authorization = FirebaseTokenProvider.getAuthorizationHeader()
                requestStarted = true
                val response = alertsRepository.sendAlert(authorization, lat, lon, attachment)
                if (senderUid != auth.currentUser?.uid) return@launch
                senderUid?.let { cooldown.onAlertAccepted(it, response.activeRemainingMillis) }
                _alertState.value = AlertSendState.Success(response)
                analysisController.onAlertRegistered(response)
            } catch (e: CancellationException) {
                throw e
            } catch (e: AlertHttpException) {
                // Un error posterior al INSERT puede dejar incierto el registro.
                // El análisis posterior tiene un estado independiente.
                val uncertain = e.statusCode >= 500 || e.statusCode == 408
                val message = when (e.statusCode) {
                    401, 403 -> "Tu sesión no es válida. Vuelve a iniciar sesión."
                    404 -> "No se encontró tu usuario. Revisa tu sesión."
                    413 -> "La imagen es demasiado grande. Selecciona una más pequeña."
                    400, 415, 422 -> "No se pudo aceptar la alerta. Revisa la imagen y tu ubicación."
                    429 -> "Hay demasiadas solicitudes. Espera un momento antes de enviar otra alerta."
                    else -> if (uncertain) {
                        "No pudimos confirmar el resultado. La alerta podría haberse registrado; " +
                            "enviarla de nuevo podría duplicarla."
                    } else {
                        "No se pudo enviar la alerta (error ${e.statusCode})."
                    }
                }
                _alertState.value = AlertSendState.Error(message, uncertain)
            } catch (e: Exception) {
                _alertState.value = if (requestStarted) {
                    AlertSendState.Error(
                        "Se perdió la conexión o se agotó el tiempo de espera. La alerta podría " +
                            "haberse registrado; enviarla de nuevo podría duplicarla.",
                        deliveryUncertain = true
                    )
                } else {
                    AlertSendState.Error(
                        when (e) {
                            is IOException -> "No se pudo leer la imagen o conectar. Revisa tu conexión o selecciona otra imagen."
                            is SecurityException -> "No se puede acceder a la imagen. Vuelve a seleccionarla."
                            is IllegalArgumentException -> e.message ?: "La imagen no es válida."
                            else -> "No se pudo preparar la alerta. Revisa tu conexión y tu sesión."
                        }
                    )
                }
            } finally {
                // La imagen se transmite desde disco; no se carga entera en RAM.
                attachment?.file?.delete()
                if (senderUid == auth.currentUser?.uid &&
                    (_alertState.value as? AlertSendState.Error)?.deliveryUncertain == true) {
                    refreshLatestAlert()
                }
            }
        }
    }

    fun clearAlertResult() {
        if (_alertState.value !is AlertSendState.Sending) {
            _alertState.value = AlertSendState.Idle
        }
    }

    private fun copyAlertImage(context: Context, uri: Uri): AlertImageAttachment {
        val resolver = context.contentResolver
        val mimeType = resolver.getType(uri)?.lowercase(Locale.ROOT)
        require(mimeType != null && mimeType.startsWith("image/")) {
            "No se pudo reconocer la imagen. Selecciona otra imagen."
        }
        val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType) ?: "img"
        val file = File.createTempFile("alert_", ".$extension", context.cacheDir)
        try {
            val input = resolver.openInputStream(uri)
                ?: throw IOException("No se pudo abrir la imagen")
            input.use { source -> file.outputStream().use { target -> source.copyTo(target) } }
            require(file.length() > 0L) { "La imagen está vacía. Selecciona otra imagen." }
            return AlertImageAttachment(file, mimeType)
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }

    fun createChat(
        sender: String,
        senderName: String?,
        station: Station,
        navController: NavController,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        if (_chatStarting.value) return
        _chatStarting.value = true
        viewModelScope.launch {
            try {
                if (!chatAccessController.verify()) {
                    onError(when (val access = chatAccess.value) {
                        UserChatAccessState.LowReliability -> "El inicio de chats no está disponible con confiabilidad baja."
                        is UserChatAccessState.Unavailable -> access.message
                        else -> "No se pudo comprobar tu acceso al chat. Intenta de nuevo."
                    })
                    return@launch
                }
                val chat = chatsRepository.findOrCreate(sender, senderName, station)
                check(chat.id.isNotBlank()) { "No se pudo obtener el chat." }
                onSuccess()
                navController.navigate(ChatNavigation.messages(chat.id, sender, chat.stationName(sender))) {
                    launchSingleTop = true
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: HttpException) {
                onError(when (error.code()) {
                    404 -> "La estación ya no está registrada. Vuelve a abrir sus detalles."
                    409 -> "No se pudo identificar la estación. Vuelve a abrir sus detalles."
                    else -> "No se pudo abrir el chat. Revisa tu conexión e intenta de nuevo."
                })
            } catch (e: Exception) {
                onError(e.message ?: "No se pudo abrir el chat.")
            } finally {
                _chatStarting.value = false
            }
        }
    }
}
