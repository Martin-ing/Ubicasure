package com.example.ubicasure.tracking

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/** El llamador usa un único dispatcher, normalmente Main. No conserva posiciones en disco. */
class TrackingViewer(
    private val scope: CoroutineScope,
    private val repository: TrackingRepository,
    private val authorization: suspend (forceRefresh: Boolean) -> String,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val pollIntervalMs: Long = 15000L,
    private val checkIntervalMs: Long = 1000L
) {
    private val mutableState = MutableStateFlow(TrackingViewerState())
    val state: StateFlow<TrackingViewerState> = mutableState.asStateFlow()
    private var visible = false
    private var closed = false
    private var lookupAllowed = false
    private var sessionVersion = 0
    private var connectionVersion = 0
    private var desiredId: String? = null
    private var polling: Job? = null
    private var discovery: Job? = null
    private var connecting: Job? = null
    private var watchdog: Job? = null
    private var socket: WebSocket? = null
    private var ready = false
    private var readyAt = 0L
    private var lastTransportAt = 0L
    private var positionExpiresAt = 0L
    private var lastSequence = -1L
    private var locationTimeoutMs = 20000L
    private val retiredIds = mutableSetOf<String>()

    fun show(stationsLoaded: Boolean) {
        if (closed) return
        visible = true
        if (stationsLoaded) allowLookup()
    }

    fun allowLookup() {
        if (closed) return
        lookupAllowed = true
        if (!visible) return
        if (polling?.isActive != true) polling = scope.launch {
            while (visible) { refresh(); delay(pollIntervalMs) }
        } else refresh()
    }

    fun refresh(forceToken: Boolean = false) {
        if (!visible || !lookupAllowed || discovery?.isActive == true) return
        val version = sessionVersion
        mutableState.value = mutableState.value.copy(checking = true, discoveryError = null)
        discovery = scope.launch {
            try {
                val offers = try {
                    repository.active(authorization(forceToken))
                } catch (e: TrackingHttpException) {
                    if (e.statusCode !in setOf(401, 403) || forceToken) throw e
                    repository.active(authorization(true))
                }
                if (!visible || version != sessionVersion) return@launch
                val current = offers.filterNot { it.trackingId in retiredIds }
                mutableState.value = mutableState.value.copy(available = current, discoveryError = null)
                // Only reconnect the same viewing choice after a temporary screen pause.
                val wanted = desiredId
                if (mutableState.value.phase == ViewingPhase.IDLE && wanted != null) {
                    desiredId = null
                    current.firstOrNull { it.trackingId == wanted }?.let { watch(it.trackingId) }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (visible && version == sessionVersion) {
                    mutableState.value = mutableState.value.copy(discoveryError = when ((e as? TrackingHttpException)?.statusCode) {
                        401, 403 -> "Tu sesión no es válida. Vuelve a iniciar sesión para consultar el seguimiento."
                        else -> "No se pudieron consultar los seguimientos. Revisa tu conexión y vuelve a intentar."
                    })
                }
            } finally {
                if (version == sessionVersion) mutableState.value = mutableState.value.copy(checking = false)
            }
        }
    }

    fun watch(trackingId: String) {
        if (!visible) return
        val offer = mutableState.value.available.firstOrNull { it.trackingId == trackingId } ?: return
        if (mutableState.value.selected?.trackingId == trackingId && mutableState.value.phase in
            setOf(ViewingPhase.CONNECTING, ViewingPhase.WAITING_LOCATION, ViewingPhase.LIVE)) return
        disconnect()
        desiredId = trackingId
        mutableState.value = mutableState.value.copy(selected = offer.copy(location = null), location = null,
            phase = ViewingPhase.CONNECTING, message = "Conectando con la ubicación del miembro…")
        val version = connectionVersion
        lastTransportAt = nowMs()
        connecting = scope.launch {
            try {
                val header = authorization(false)
                if (!isCurrent(version)) return@launch
                socket = repository.watch(header, trackingId, object : WebSocketListener() {
                    override fun onMessage(webSocket: WebSocket, text: String) {
                        scope.launch { if (isCurrent(version) && socket === webSocket) receive(text) }
                    }
                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(code, reason)
                        scope.launch { if (isCurrent(version) && socket === webSocket) lost() }
                    }
                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        scope.launch { if (isCurrent(version) && socket === webSocket) lost() }
                    }
                    override fun onFailure(webSocket: WebSocket, error: Throwable, response: Response?) {
                        val status = response?.code
                        response?.close()
                        scope.launch {
                            if (!isCurrent(version) || socket !== webSocket) return@launch
                            when (status) {
                                401, 403 -> lost("No se pudo validar tu acceso. Actualiza el seguimiento o vuelve a iniciar sesión.")
                                404, 409 -> {
                                    retiredIds.add(trackingId)
                                    lost("Esta transmisión ya no está disponible. Busca de nuevo si el miembro vuelve a transmitir.")
                                    refresh()
                                }
                                else -> lost()
                            }
                        }
                    }
                })
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (isCurrent(version)) lost("No se pudo abrir el seguimiento. Revisa tu conexión y tu sesión.") }
        }
        watchdog = scope.launch {
            while (isCurrent(version)) {
                delay(checkIntervalMs)
                if (!isCurrent(version)) return@launch
                val time = nowMs()
                when {
                    !ready && time - lastTransportAt >= 15000L -> lost()
                    ready && time - lastTransportAt >= 35000L -> lost()
                    mutableState.value.location != null && time >= positionExpiresAt ->
                        lost("Conexión perdida. Dejaron de llegar posiciones recientes del miembro.")
                    ready && mutableState.value.phase == ViewingPhase.WAITING_LOCATION && time - readyAt >= locationTimeoutMs + 5000L ->
                        lost("Conexión perdida. No se recibió una ubicación reciente del miembro.")
                }
            }
        }
    }

    private fun isCurrent(version: Int): Boolean = visible && version == connectionVersion

    private fun receive(text: String) {
        try {
            val event = TrackingViewerProtocol.parseEvent(text)
            lastTransportAt = nowMs()
            val selectedId = mutableState.value.selected?.trackingId ?: return
            when (event) {
                is TrackingEvent.Ready -> {
                    require(!ready && event.offer.trackingId == selectedId)
                    ready = true
                    readyAt = nowMs()
                    locationTimeoutMs = event.timeoutMs
                    mutableState.value = mutableState.value.copy(selected = event.offer.copy(location = null),
                        phase = ViewingPhase.WAITING_LOCATION, message = "Esperando la ubicación del miembro…")
                    event.offer.location?.let { showPosition(it, event.serverTimeMs) }
                }
                is TrackingEvent.Position -> if (ready && event.trackingId == selectedId) showPosition(event.location, event.serverTimeMs)
                is TrackingEvent.Status -> if (event.trackingId == selectedId) {
                    retiredIds.add(selectedId)
                    when (event.status) {
                        "connection_lost" -> lost(event.message ?: "Conexión perdida.")
                        "stopped", "ended" -> {
                            disconnect()
                            desiredId = null
                            mutableState.value = mutableState.value.copy(phase = ViewingPhase.ENDED, location = null,
                                available = mutableState.value.available.filterNot { it.trackingId == selectedId },
                                message = event.message ?: "El miembro terminó de compartir su ubicación.")
                        }
                        else -> lost()
                    }
                }
                is TrackingEvent.Error -> lost(if (event.code == "token_expired")
                    "La sesión del seguimiento expiró. Busca de nuevo para renovar la conexión."
                    else event.message ?: "No se pudo continuar con el seguimiento.")
                TrackingEvent.Heartbeat -> Unit
            }
        } catch (_: Exception) { lost("No fue posible validar la ubicación recibida. Busca de nuevo el seguimiento.") }
    }

    private fun showPosition(point: MemberLocation, serverTimeMs: Long) {
        if (point.sequence <= lastSequence) return
        val remaining = TrackingViewerProtocol.remainingFreshnessMs(point, serverTimeMs, locationTimeoutMs)
        if (remaining <= 0) { lost("Conexión perdida. La última ubicación ya no está actualizada."); return }
        lastSequence = point.sequence
        positionExpiresAt = nowMs() + remaining
        mutableState.value = mutableState.value.copy(phase = ViewingPhase.LIVE, location = point,
            message = "Ubicación en tiempo real del miembro que atiende tu alerta.")
    }

    private fun lost(message: String = "Conexión perdida. Puedes buscar de nuevo el seguimiento.") {
        disconnect()
        desiredId = null
        mutableState.value = mutableState.value.copy(phase = ViewingPhase.CONNECTION_LOST, location = null, message = message,
            available = mutableState.value.available.filterNot { it.trackingId in retiredIds })
    }

    fun stopWatching() {
        disconnect()
        desiredId = null
        mutableState.value = mutableState.value.copy(phase = ViewingPhase.IDLE, selected = null, location = null, message = null)
    }

    fun hide() {
        if (!visible) return
        visible = false
        sessionVersion += 1
        polling?.cancel(); polling = null
        discovery?.cancel(); discovery = null
        disconnect()
        mutableState.value = TrackingViewerState()
    }

    fun resetSession(restart: Boolean = true) {
        val wasVisible = visible
        hide()
        // hide() can be called before the map has become visible.
        sessionVersion += 1
        desiredId = null
        retiredIds.clear()
        mutableState.value = TrackingViewerState()
        if (wasVisible && restart) show(stationsLoaded = lookupAllowed)
    }

    private fun disconnect() {
        connectionVersion += 1
        connecting?.cancel(); connecting = null
        watchdog?.cancel(); watchdog = null
        socket?.cancel(); socket = null
        ready = false
        lastSequence = -1L
        positionExpiresAt = 0L
        locationTimeoutMs = 20000L
    }

    fun close() {
        if (closed) return
        closed = true
        hide()
        disconnect()
        repository.close()
    }
}
