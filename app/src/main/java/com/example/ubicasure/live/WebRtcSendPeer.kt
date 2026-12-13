package com.example.ubicasure.live

import android.os.Handler
import android.os.Looper
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.RtpParameters
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription

internal class WebRtcSendPeer(
    private val camera: WebRtcCamera,
    iceServers: List<PeerConnection.IceServer>,
    private val sendOffer: (String) -> Unit,
    private val sendIce: (IceCandidate) -> Unit,
    private val onState: (PeerConnection.PeerConnectionState) -> Unit,
    private val onError: () -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    private var disposed = false
    private var offerSent = false
    private var answerReceived = false
    private var remoteReady = false
    private val pendingLocal = mutableListOf<IceCandidate>()
    private val pendingRemote = mutableListOf<IceCandidate>()
    private val config = PeerConnection.RTCConfiguration(iceServers).apply {
        sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
    }
    private val observer = object : PeerConnection.Observer {
        override fun onIceCandidate(candidate: IceCandidate) = dispatch {
            if (offerSent) sendIce(candidate) else pendingLocal.add(candidate)
        }
        override fun onConnectionChange(state: PeerConnection.PeerConnectionState) = dispatch { onState(state) }
        override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) = Unit
        override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = Unit
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) = Unit
        override fun onAddStream(stream: MediaStream) = Unit
        override fun onRemoveStream(stream: MediaStream) = Unit
        override fun onDataChannel(channel: DataChannel) = Unit
        override fun onRenegotiationNeeded() = Unit
    }
    private val peer = requireNotNull(camera.factory.createPeerConnection(config, observer))

    fun start() {
        val encoding = RtpParameters.Encoding(null, true, 1.0).apply {
            maxBitrateBps = 600_000
            maxFramerate = LIVE_FPS
        }
        val transceiver = RtpTransceiver.RtpTransceiverInit(
            RtpTransceiver.RtpTransceiverDirection.SEND_ONLY, listOf("ubicasure-live"), listOf(encoding)
        )
        checkNotNull(peer.addTransceiver(camera.track, transceiver))
        peer.createOffer(sdpObserver(created = { offer ->
            peer.setLocalDescription(sdpObserver(applied = {
                sendOffer(offer.description)
                offerSent = true
                pendingLocal.forEach(sendIce)
                pendingLocal.clear()
            }), offer)
        }), MediaConstraints())
    }

    fun acceptAnswer(sdp: String) {
        if (answerReceived) return
        answerReceived = true
        peer.setRemoteDescription(sdpObserver(applied = {
            remoteReady = true
            pendingRemote.forEach { peer.addIceCandidate(it) }
            pendingRemote.clear()
        }), SessionDescription(SessionDescription.Type.ANSWER, sdp))
    }

    fun addRemoteIce(candidate: IceCandidate) {
        if (remoteReady) peer.addIceCandidate(candidate)
        else if (pendingRemote.size < 128) pendingRemote.add(candidate)
    }

    fun close() {
        if (disposed) return
        disposed = true
        peer.dispose()
    }

    private fun dispatch(action: () -> Unit) {
        main.post { if (!disposed) action() }
    }

    private fun sdpObserver(
        created: (SessionDescription) -> Unit = {},
        applied: () -> Unit = {}
    ) = object : SdpObserver {
        override fun onCreateSuccess(description: SessionDescription) = dispatch { created(description) }
        override fun onSetSuccess() = dispatch(applied)
        override fun onCreateFailure(error: String) = dispatch(onError)
        override fun onSetFailure(error: String) = dispatch(onError)
    }
}
