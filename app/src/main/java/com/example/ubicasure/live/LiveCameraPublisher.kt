package com.example.ubicasure.live

import android.content.Context
import com.example.ubicasure.auth.FirebaseTokenProvider
import com.example.ubicasure.models.Message
import com.example.ubicasure.tracking.TrackingViewerProtocol
import com.google.gson.Gson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.CameraVideoCapturer
import org.webrtc.IceCandidate
import org.webrtc.PeerConnection
import java.util.concurrent.TimeUnit

internal enum class LiveCameraPhase {
    IDLE, STARTING, WAITING_FOR_VIEWER, CONNECTING, LIVE
}

internal data class LiveCameraState(
    val phase: LiveCameraPhase = LiveCameraPhase.IDLE,
    val message: Message? = null,
    val preview: LivePreview? = null,
    val error: String? = null
)

internal class LiveCameraPublisher(context: Context, private val chatId: String) {
    private class Viewer {
        var peer: WebRtcSendPeer? = null
        var connected = false
    }

    private class Session {
        var authorization: String? = null
        var camera: WebRtcCamera? = null
        var hasFrame = false
        var socket: WebSocket? = null
        var startupTimeout: Job? = null
        var message: Message? = null
        var iceServers = emptyList<PeerConnection.IceServer>()
        val viewers = mutableMapOf<String, Viewer>()
    }

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(LiveCameraState())
    val state = _state.asStateFlow()
    private var current: Session? = null
    private var opening: Job? = null
    private var releasing: Job? = null

    fun start() {
        if (current != null) return
        val session = Session()
        val previousOpening = opening
        val previousRelease = releasing
        current = session
        _state.value = _state.value.copy(phase = LiveCameraPhase.STARTING, error = null)
        session.startupTimeout = scope.launch {
            delay(25_000)
            finish(session, "No se pudo iniciar la transmisión. Revisa la cámara y la conexión.")
        }
        opening = scope.launch {
            try {
                previousOpening?.join()
                previousRelease?.join()
                if (current !== session) return@launch
                session.authorization = withTimeout(10_000) { FirebaseTokenProvider.getAuthorizationHeader() }
                if (current !== session) return@launch
                // Even if the chat closes during allocation, release the native resources.
                withContext(NonCancellable) {
                    val camera = withContext(Dispatchers.IO) { WebRtcCamera.open(appContext, cameraEvents(session)) }
                    if (current === session) {
                        session.camera = camera
                        connectWhenReady(session)
                    } else {
                        withContext(Dispatchers.IO) { camera.release() }
                    }
                }
            } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                finish(session, "No se pudo verificar tu sesión. Intenta de nuevo.")
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                finish(session, "No se pudo abrir la cámara o conectar con el chat.")
            } catch (_: LinkageError) {
                finish(session, "El video en vivo no está disponible en este teléfono.")
            }
        }
    }

    fun stop() {
        current?.let { finish(it, notifyServer = true) }
    }

    fun close() {
        stop()
        scope.cancel()
    }

    fun clearError() {
        _state.value = _state.value.copy(error = null)
    }

    private fun cameraEvents(session: Session) = object : CameraVideoCapturer.CameraEventsHandler {
        override fun onFirstFrameAvailable() = dispatch(session) {
            session.hasFrame = true
            connectWhenReady(session)
        }
        override fun onCameraError(error: String) = cameraUnavailable()
        override fun onCameraDisconnected() = cameraUnavailable()
        override fun onCameraFreezed(error: String) = cameraUnavailable()
        override fun onCameraOpening(name: String) = Unit
        override fun onCameraClosed() = Unit

        private fun cameraUnavailable() = dispatch(session) {
            finish(session, "La cámara se desconectó. Puedes volver a transmitir.")
        }
    }

    private fun connectWhenReady(session: Session) {
        val authorization = session.authorization ?: return
        if (!session.hasFrame || session.camera == null || session.socket != null) return
        val url = TrackingViewerProtocol.BASE_URL.toHttpUrl().newBuilder()
            .addPathSegment("chats").addPathSegment(chatId).addPathSegment("live")
            .addQueryParameter("role", "publisher").addQueryParameter("multipleViewers", "1").build()
        val request = Request.Builder().url(url).header("Authorization", authorization).build()
        session.authorization = null
        session.socket = websocketClient.newWebSocket(request, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) = dispatch(session) {
                try {
                    handleSignal(session, JSONObject(text))
                } catch (_: Exception) {
                    finish(session, "No se pudo procesar la conexión de video.")
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                dispatch(session) { finish(session, "La conexión de video se cerró.") }
            }

            override fun onFailure(webSocket: WebSocket, error: Throwable, response: Response?) {
                val status = response?.code
                response?.close()
                dispatch(session) {
                    finish(session, when (status) {
                        401, 403 -> "Tu sesión no tiene acceso a esta transmisión."
                        404 -> "El chat o el servicio de video no está disponible."
                        else -> "Se perdió la conexión de video. Puedes volver a transmitir."
                    })
                }
            }
        })
    }

    private fun handleSignal(session: Session, signal: JSONObject) {
        val viewerId = signal.optString("viewerId")
        when (signal.getString("type")) {
            "live.ready" -> {
                if (session.message != null) return
                val message = gson.fromJson(signal.getJSONObject("message").toString(), Message::class.java)
                check(message.chatId == chatId && message.isTransmission && message.id.isNotBlank())
                session.message = message
                session.iceServers = parseIceServers(signal.getJSONArray("iceServers"))
                session.startupTimeout?.cancel()
                _state.value = LiveCameraState(LiveCameraPhase.WAITING_FOR_VIEWER, message, session.camera?.preview)
            }
            "live.viewer_joined" -> if (viewerId.isNotEmpty()) connectViewer(session, viewerId)
            "live.viewer_left" -> disconnectViewer(session, viewerId)
            "live.answer" -> applyViewerSignal(session, viewerId) { peer ->
                peer.acceptAnswer(signal.getString("sdp"))
            }
            "live.ice" -> applyViewerSignal(session, viewerId) { peer ->
                val mid = if (signal.isNull("sdpMid")) null else signal.getString("sdpMid")
                peer.addRemoteIce(IceCandidate(mid, signal.getInt("sdpMLineIndex"), signal.getString("candidate")))
            }
            "live.ended" -> finish(session)
            "live.error" -> finish(session, signal.optString("message", "No se pudo abrir la transmisión."))
        }
    }

    private fun connectViewer(session: Session, viewerId: String) {
        val camera = session.camera ?: return
        if (session.viewers.containsKey(viewerId)) return
        val viewer = Viewer()
        session.viewers[viewerId] = viewer
        updatePhase(session)
        try {
            viewer.peer = WebRtcSendPeer(camera, session.iceServers,
                sendOffer = { send(session, event("live.offer", viewerId).put("sdp", it)) },
                sendIce = { candidate ->
                    send(session, event("live.ice", viewerId)
                        .put("candidate", candidate.sdp)
                        .put("sdpMid", candidate.sdpMid ?: JSONObject.NULL)
                        .put("sdpMLineIndex", candidate.sdpMLineIndex))
                },
                onState = { state ->
                    when (state) {
                        PeerConnection.PeerConnectionState.CONNECTED,
                        PeerConnection.PeerConnectionState.DISCONNECTED -> {
                            viewer.connected = state == PeerConnection.PeerConnectionState.CONNECTED
                            updatePhase(session)
                        }
                        PeerConnection.PeerConnectionState.FAILED -> failViewer(session, viewerId)
                        else -> Unit
                    }
                },
                onError = { failViewer(session, viewerId) }
            )
            viewer.peer?.start()
        } catch (_: Exception) {
            failViewer(session, viewerId)
        }
    }

    private fun applyViewerSignal(session: Session, viewerId: String, apply: (WebRtcSendPeer) -> Unit) {
        val peer = session.viewers[viewerId]?.peer ?: return
        try {
            apply(peer)
        } catch (_: Exception) {
            failViewer(session, viewerId)
        }
    }

    private fun failViewer(session: Session, viewerId: String) {
        if (current === session && disconnectViewer(session, viewerId)) {
            send(session, event("live.viewer_failed", viewerId))
        }
    }

    private fun disconnectViewer(session: Session, viewerId: String): Boolean {
        val viewer = session.viewers.remove(viewerId) ?: return false
        viewer.peer?.close()
        updatePhase(session)
        return true
    }

    private fun updatePhase(session: Session) {
        val phase = when {
            session.viewers.values.any { it.connected } -> LiveCameraPhase.LIVE
            session.viewers.isNotEmpty() -> LiveCameraPhase.CONNECTING
            else -> LiveCameraPhase.WAITING_FOR_VIEWER
        }
        _state.value = _state.value.copy(phase = phase)
    }

    private fun event(type: String, viewerId: String) =
        JSONObject().put("type", type).put("viewerId", viewerId)

    private fun send(session: Session, signal: JSONObject) {
        if (current === session && session.socket?.send(signal.toString()) != true) {
            finish(session, "Se perdió la conexión de video.")
        }
    }

    private fun dispatch(session: Session, action: () -> Unit) {
        scope.launch { if (current === session) action() }
    }

    private fun finish(session: Session, error: String? = null, notifyServer: Boolean = false) {
        if (current !== session) return
        current = null
        session.startupTimeout?.cancel()
        session.socket?.let { socket ->
            if (notifyServer) socket.send(JSONObject().put("type", "live.stop").toString())
            socket.close(1000, "transmission_ended")
        }
        session.viewers.values.forEach { it.peer?.close() }
        session.viewers.clear()
        session.camera?.let { camera ->
            camera.preview.close()
            releasing = scope.launch(NonCancellable + Dispatchers.IO) { camera.release() }
        }
        val message = session.message?.copy(data = "Transmisión finalizada", transmissionStatus = "finalizada")
            ?: _state.value.message
        _state.value = LiveCameraState(message = message, error = error)
    }

    private fun parseIceServers(array: JSONArray): List<PeerConnection.IceServer> =
        (0 until array.length()).map { index ->
            val entry = array.getJSONObject(index)
            val urls = entry.getJSONArray("urls")
            PeerConnection.IceServer.builder((0 until urls.length()).map(urls::getString))
                .setUsername(entry.optString("username"))
                .setPassword(entry.optString("credential"))
                .createIceServer()
        }

    companion object {
        private val gson = Gson()
        private val websocketClient = OkHttpClient.Builder().pingInterval(10, TimeUnit.SECONDS).build()
    }
}
