package com.vicinity.app

import android.content.Context
import android.util.Log
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack

/**
 * One peer connection between the two phones. ICE servers are intentionally
 * empty: both devices sit on the same Wi-Fi Direct subnet, so host candidates
 * are enough and nothing ever leaves the local link.
 */
class RtcClient(
    private val context: Context,
    private val withVideo: Boolean,
    private val listener: Listener
) {

    interface Listener {
        fun onLocalDescription(sdp: SessionDescription)
        fun onLocalIce(candidate: IceCandidate)
        fun onRemoteTrack(track: VideoTrack)
        fun onState(text: String)
    }

    private var eglBase: EglBase? = null
    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null
    private var capturer: CameraVideoCapturer? = null
    private var surfaceHelper: SurfaceTextureHelper? = null
    private var localRenderer: SurfaceViewRenderer? = null

    /** Returns null instead of throwing when the GPU context cannot be created. */
    fun eglContext(): EglBase.Context? {
        if (eglBase == null) eglBase = runCatching { EglBase.create() }.getOrNull()
        return eglBase?.eglBaseContext
    }

    fun hasVideo(): Boolean = videoTrack != null

    /** Never throws: a failed camera or factory falls back to voice only. */
    fun init(renderer: SurfaceViewRenderer?) {
        try {
            ensureFactory(context)
            val glContext = eglContext() ?: run {
                listener.onState("Display unavailable")
                return
            }
            val f = PeerConnectionFactory.builder()
                .setVideoEncoderFactory(
                    DefaultVideoEncoderFactory(glContext, true, true)
                )
                .setVideoDecoderFactory(DefaultVideoDecoderFactory(glContext))
                .createPeerConnectionFactory()
            factory = f

            audioSource = f.createAudioSource(MediaConstraints())
            audioTrack = f.createAudioTrack("vicinity-audio", audioSource)

            if (withVideo) startVideo(f, renderer, glContext)
        } catch (error: Throwable) {
            Log.w(Config.TAG, "media init failed, falling back to audio", error)
            listener.onState("Voice only — camera unavailable")
            videoTrack = null
        }
    }

    private fun startVideo(f: PeerConnectionFactory, renderer: SurfaceViewRenderer?, glContext: EglBase.Context) {
        try {
            val helper = SurfaceTextureHelper.create("vicinity-capture", glContext)
            surfaceHelper = helper
            val cam = createCapturer() ?: run {
                listener.onState("No camera found — starting voice only")
                return
            }
            capturer = cam
            val source = f.createVideoSource(cam.isScreencast)
            videoSource = source
            cam.initialize(helper, context, source.capturerObserver)
            cam.startCapture(1280, 720, 30)
            val track = f.createVideoTrack("vicinity-video", source)
            videoTrack = track
            if (renderer != null) {
                renderer.init(glContext, null)
                renderer.setMirror(true)
                localRenderer = renderer
                track.addSink(renderer)
            }
        } catch (error: Throwable) {
            Log.w(Config.TAG, "camera start failed", error)
            listener.onState("Camera busy — starting voice only")
            videoTrack = null
        }
    }

    private fun createCapturer(): CameraVideoCapturer? {
        return try {
            val enumerator = Camera2Enumerator(context)
            val names = enumerator.deviceNames
            names.firstOrNull { enumerator.isFrontFacing(it) }
                ?.let { enumerator.createCapturer(it, null) }
                ?: names.firstOrNull()?.let { enumerator.createCapturer(it, null) }
        } catch (error: Throwable) {
            Log.w(Config.TAG, "camera enumeration failed", error)
            null
        }
    }

    private fun buildPeerConnection(): PeerConnection? {
        val f = factory ?: return null
        val config = PeerConnection.RTCConfiguration(emptyList()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            iceTransportsType = PeerConnection.IceTransportsType.ALL
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }
        val pc = f.createPeerConnection(config, object : PeerConnection.Observer {
            override fun onIceCandidate(candidate: IceCandidate) = listener.onLocalIce(candidate)
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) = Unit
            override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
                listener.onState(
                    when (state) {
                        PeerConnection.IceConnectionState.CONNECTED -> "Connected"
                        PeerConnection.IceConnectionState.COMPLETED -> "Connected"
                        PeerConnection.IceConnectionState.DISCONNECTED -> "Link lost"
                        PeerConnection.IceConnectionState.FAILED -> "Connection failed"
                        else -> state.name
                    }
                )
            }
            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = Unit
            override fun onAddStream(stream: MediaStream) = Unit
            override fun onRemoveStream(stream: MediaStream) = Unit
            override fun onDataChannel(channel: DataChannel) = Unit
            override fun onRenegotiationNeeded() = Unit
            override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) {
                (receiver.track() as? VideoTrack)?.let { listener.onRemoteTrack(it) }
            }
            override fun onTrack(transceiver: RtpTransceiver) {
                (transceiver.receiver.track() as? VideoTrack)?.let { listener.onRemoteTrack(it) }
            }
        }) ?: return null

        audioTrack?.let { pc.addTrack(it, listOf("vicinity-stream")) }
        videoTrack?.let { pc.addTrack(it, listOf("vicinity-stream")) }
        peerConnection = pc
        return pc
    }

    fun startCall() {
        try {
            val pc = buildPeerConnection() ?: run {
                listener.onState("Could not start media")
                return
            }
            pc.createOffer(object : SimpleSdpObserver() {
                override fun onCreateSuccess(sdp: SessionDescription) {
                    pc.setLocalDescription(SimpleSdpObserver(), sdp)
                    listener.onLocalDescription(sdp)
                }
            }, MediaConstraints())
        } catch (error: Throwable) {
            Log.w(Config.TAG, "startCall failed", error)
            listener.onState("Could not start call")
        }
    }

    fun onRemoteDescription(sdp: SessionDescription) {
        try {
            val pc = peerConnection ?: buildPeerConnection() ?: return
            pc.setRemoteDescription(SimpleSdpObserver(), sdp)
            if (sdp.type == SessionDescription.Type.OFFER) {
                pc.createAnswer(object : SimpleSdpObserver() {
                    override fun onCreateSuccess(answer: SessionDescription) {
                        pc.setLocalDescription(SimpleSdpObserver(), answer)
                        listener.onLocalDescription(answer)
                    }
                }, MediaConstraints())
            }
        } catch (error: Throwable) {
            Log.w(Config.TAG, "remote description failed", error)
        }
    }

    fun onRemoteIce(candidate: IceCandidate) {
        runCatching { peerConnection?.addIceCandidate(candidate) }
    }

    fun setMicEnabled(enabled: Boolean) {
        runCatching { audioTrack?.setEnabled(enabled) }
    }

    fun setCameraEnabled(enabled: Boolean) {
        runCatching { videoTrack?.setEnabled(enabled) }
    }

    fun switchCamera() {
        runCatching {
            (capturer as? CameraVideoCapturer)?.switchCamera(
                object : CameraVideoCapturer.CameraSwitchHandler {
                    override fun onCameraSwitchDone(isFrontFacing: Boolean) = Unit
                    override fun onCameraSwitchError(error: String) {
                        Log.w(Config.TAG, "switch camera: $error")
                    }
                }
            )
        }
    }

    fun close() {
        runCatching { capturer?.stopCapture() }
        runCatching { capturer?.dispose() }
        runCatching { localRenderer?.let { videoTrack?.removeSink(it) } }
        runCatching { videoTrack?.dispose() }
        runCatching { videoSource?.dispose() }
        runCatching { surfaceHelper?.dispose() }
        runCatching { audioTrack?.dispose() }
        runCatching { audioSource?.dispose() }
        runCatching { peerConnection?.close() }
        runCatching { peerConnection?.dispose() }
        runCatching { factory?.dispose() }
        runCatching { eglBase?.release() }
    }

    open class SimpleSdpObserver : SdpObserver {
        override fun onCreateSuccess(sdp: SessionDescription) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String) {
            Log.w(Config.TAG, "create failure: $error")
        }
        override fun onSetFailure(error: String) {
            Log.w(Config.TAG, "set failure: $error")
        }
    }

    companion object {
        @Volatile private var initialized = false
        private val lock = Any()

        /** PeerConnectionFactory.initialize must run exactly once per process. */
        fun ensureFactory(context: Context) {
            synchronized(lock) {
                if (initialized) return
                PeerConnectionFactory.initialize(
                    PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                        .setEnableInternalTracer(false)
                        .createInitializationOptions()
                )
                initialized = true
            }
        }
    }
}
