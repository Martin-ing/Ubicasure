package com.example.ubicasure.live

import android.content.Context
import org.webrtc.Camera1Enumerator
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.PeerConnectionFactory
import org.webrtc.RendererCommon
import org.webrtc.SurfaceTextureHelper
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack

internal const val LIVE_WIDTH = 640
internal const val LIVE_HEIGHT = 360
internal const val LIVE_FPS = 15

internal class LivePreview(
    private val context: EglBase.Context,
    private val track: VideoTrack,
    private val mirror: Boolean
) {
    private var renderer: SurfaceViewRenderer? = null
    private var closed = false

    fun attach(view: SurfaceViewRenderer) {
        if (closed) return
        renderer?.let(::detach)
        view.init(context, null)
        view.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
        view.setMirror(mirror)
        renderer = view
        track.addSink(view)
    }

    fun detach(view: SurfaceViewRenderer) {
        if (renderer !== view) return
        renderer = null
        track.removeSink(view)
        view.release()
    }

    fun close() {
        closed = true
        renderer?.let(::detach)
    }
}

internal class WebRtcCamera private constructor(
    val factory: PeerConnectionFactory,
    val track: VideoTrack,
    val preview: LivePreview,
    private val egl: EglBase,
    private val capturer: CameraVideoCapturer,
    private val texture: SurfaceTextureHelper,
    private val source: VideoSource,
) {
    // The preview is detached on the UI thread before the worker releases the camera.
    fun release() {
        runCatching { capturer.stopCapture() }
        dispose(capturer, track, source, texture, factory, egl)
    }

    companion object {
        private val initializationLock = Any()
        private var initialized = false

        fun open(context: Context, events: CameraVideoCapturer.CameraEventsHandler): WebRtcCamera {
            synchronized(initializationLock) {
                if (!initialized) {
                    PeerConnectionFactory.initialize(
                        PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions()
                    )
                    initialized = true
                }
            }
            val cameras = if (Camera2Enumerator.isSupported(context)) Camera2Enumerator(context)
                else Camera1Enumerator(true)
            val names = cameras.deviceNames
            val device = names.firstOrNull { cameras.isBackFacing(it) } ?: names.firstOrNull()
                ?: error("No hay una cámara disponible.")
            val egl = EglBase.create()
            var capturer: CameraVideoCapturer? = null
            var factory: PeerConnectionFactory? = null
            var source: VideoSource? = null
            var texture: SurfaceTextureHelper? = null
            var track: VideoTrack? = null
            try {
                capturer = requireNotNull(cameras.createCapturer(device, events))
                factory = PeerConnectionFactory.builder()
                    .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
                    .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
                    .createPeerConnectionFactory()
                source = factory.createVideoSource(false)
                source.adaptOutputFormat(LIVE_WIDTH, LIVE_HEIGHT, LIVE_FPS)
                texture = requireNotNull(SurfaceTextureHelper.create("UbicasureCamera", egl.eglBaseContext))
                track = factory.createVideoTrack("ubicasure-live-video", source)
                capturer.initialize(texture, context, source.capturerObserver)
                capturer.startCapture(LIVE_WIDTH, LIVE_HEIGHT, LIVE_FPS)
                return WebRtcCamera(factory, track, LivePreview(egl.eglBaseContext, track,
                    cameras.isFrontFacing(device)), egl, capturer, texture, source)
            } catch (error: Throwable) {
                runCatching { capturer?.stopCapture() }
                dispose(capturer, track, source, texture, factory, egl)
                throw error
            }
        }

        private fun dispose(capturer: CameraVideoCapturer?, track: VideoTrack?, source: VideoSource?,
            texture: SurfaceTextureHelper?, factory: PeerConnectionFactory?, egl: EglBase) {
            runCatching { capturer?.dispose() }
            runCatching { track?.dispose() }
            runCatching { source?.dispose() }
            runCatching { texture?.dispose() }
            runCatching { factory?.dispose() }
            runCatching { egl.release() }
        }
    }
}
