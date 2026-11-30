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
import org.webrtc.MediaStreamTrack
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

    private val eglBase: EglBase = EglBase.create()
    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null
    private var capturer: CameraVideoCapturer? = null
    private var surfaceHelper: SurfaceTextureHelper? = null
    private var frontCamera = true

    fun egl(): EglBase = eglBase

    fun init(localRenderer: SurfaceViewRenderer?) {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(context)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
        )
        val encoder = DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true)
        val decoder = DefaultVideoDecoderFactory(eglBase.eglBaseContext)
        val f = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(encoder)
            .setVideoDecoderFactory(decoder)
            .createPeerConnectionFactory()
        factory = f

        audioSource = f.createAudioSource(MediaConstraints())
        audioTrack = f.createAudioTrack("vicinity-audio", audioSource)

        if (withVideo) {
            val helper = SurfaceTextureHelper.create("vicinity-capture", eglBase.eglBaseContext)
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
            if (localRenderer != null) {
                localRenderer.init(eglBase.eglBaseContext, null)
                localRenderer.setMirror(true)
                track.addSink(localRenderer)
            }
        }
    }

    private fun createCapturer(): CameraVideoCapturer? {
        val enumerator = Camera2Enumerator(context)
        val names = enumerator.deviceNames
        for (name in names) {
            if (enumerator.isFrontFacing(name)) {
                return enumerator.createCapturer(name, null)
            }
        }
        for (name in names) {
            return enumerator.createCapturer(name, null)
        }
        return null
    }

    private fun buildPeerConnection() {
        val f = factory ?: return
        val config = PeerConnection.RTCConfiguration(emptyList()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            iceTransportsType = PeerConnection.IceTransportsType.ALL
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }
        val pc: PeerConnection = f.createPeerConnection(config, object : PeerConnection.Observer {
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
                val track = receiver.track()
                if (track is VideoTrack) listener.onRemoteTrack(track)
            }
            override fun onTrack(transceiver: RtpTransceiver) {
                val track = transceiver.receiver.track()
                if (track is VideoTrack) listener.onRemoteTrack(track)
            }
        }) ?: return
        peerConnection = pc
        audioTrack?.let { track -> pc.addTrack(track, listOf("vicinity-stream")) }
        videoTrack?.let { track -> pc.addTrack(track, listOf("vicinity-stream")) }
    }

    fun startCall() {
        buildPeerConnection()
        val pc = peerConnection ?: return
        pc.createOffer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(sdp: SessionDescription) {
                pc.setLocalDescription(SimpleSdpObserver(), sdp)
                listener.onLocalDescription(sdp)
            }
        }, MediaConstraints())
    }

    fun onRemoteDescription(sdp: SessionDescription) {
        val pc = peerConnection ?: run {
            buildPeerConnection()
            peerConnection
        } ?: return
        pc.setRemoteDescription(SimpleSdpObserver(), sdp)
        if (sdp.type == SessionDescription.Type.OFFER) {
            pc.createAnswer(object : SimpleSdpObserver() {
                override fun onCreateSuccess(answer: SessionDescription) {
                    pc.setLocalDescription(SimpleSdpObserver(), answer)
                    listener.onLocalDescription(answer)
                }
            }, MediaConstraints())
        }
    }

    fun onRemoteIce(candidate: IceCandidate) {
        peerConnection?.addIceCandidate(candidate)
    }

    fun setMicEnabled(enabled: Boolean) {
        audioTrack?.setEnabled(enabled)
    }

    fun setCameraEnabled(enabled: Boolean) {
        videoTrack?.setEnabled(enabled)
    }

    fun switchCamera() {
        (capturer as? CameraVideoCapturer)?.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
            override fun onCameraSwitchDone(isFrontFacing: Boolean) {
                frontCamera = isFrontFacing
            }
            override fun onCameraSwitchError(error: String) {
                Log.w(Config.TAG, "switch camera: $error")
            }
        })
    }

    fun hasVideo(): Boolean = videoTrack != null

    fun close() {
        runCatching { capturer?.stopCapture() }
        runCatching { capturer?.dispose() }
        runCatching { videoTrack?.dispose() }
        runCatching { videoSource?.dispose() }
        runCatching { surfaceHelper?.dispose() }
        runCatching { audioTrack?.dispose() }
        runCatching { audioSource?.dispose() }
        runCatching { peerConnection?.close() }
        runCatching { peerConnection?.dispose() }
        runCatching { factory?.dispose() }
        runCatching { eglBase.release() }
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
}
