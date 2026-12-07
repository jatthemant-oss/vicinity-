package com.vicinity.app

import android.content.Context
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import org.webrtc.IceCandidate
import org.webrtc.SessionDescription
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

class CallActivity : AppCompatActivity() {

    private var rtc: RtcClient? = null
    private lateinit var signaling: Signaling
    private lateinit var remote: SurfaceViewRenderer
    private lateinit var local: SurfaceViewRenderer
    private lateinit var timerText: TextView
    private lateinit var stateText: TextView
    private lateinit var avatarBox: View
    private lateinit var avatarText: TextView
    private lateinit var micButton: ImageView
    private lateinit var camButton: ImageView

    private val handler = Handler(Looper.getMainLooper())
    private var seconds = 0
    private var micOn = true
    private var camOn = true
    private var speakerOn = true
    private var connected = false
    private var mediaStarted = false
    private var isOwner = false
    private var wantVideo = true
    private var peerName = "Nearby phone"

    private val ticker = object : Runnable {
        override fun run() {
            seconds++
            timerText.text = String.format("%02d:%02d", seconds / 60, seconds % 60)
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            setContentView(R.layout.activity_call)
        } catch (error: Throwable) {
            finish()
            return
        }

        isOwner = intent.getBooleanExtra("owner", false)
        peerName = intent.getStringExtra("name") ?: "Nearby phone"
        wantVideo = intent.getBooleanExtra("video", true)

        remote = findViewById(R.id.remoteRenderer)
        local = findViewById(R.id.localRenderer)
        timerText = findViewById(R.id.timerText)
        stateText = findViewById(R.id.stateText)
        avatarBox = findViewById(R.id.avatarBox)
        avatarText = findViewById(R.id.avatarText)
        micButton = findViewById(R.id.micButton)
        camButton = findViewById(R.id.camButton)

        findViewById<TextView>(R.id.peerName).text = peerName
        findViewById<TextView>(R.id.callType).text =
            if (wantVideo) "VIDEO CALL" else "VOICE CALL"
        avatarText.text = peerName.firstOrNull()?.uppercase() ?: "?"
        stateText.text = "Connecting"
        setControlsEnabled(false)

        signaling = Signaling(
            onMessage = { message -> handleSignal(message) },
            onReady = {
                runOnUiThread { stateText.text = "Link open" }
                if (isOwner) {
                    send(JSONObject().put("type", "hello").put("video", wantVideo).put("name", peerName))
                    startMedia(wantVideo)
                } else {
                    handler.postDelayed({
                        if (!mediaStarted) startMedia(false)
                    }, 6000)
                }
            },
            onClosed = {
                runOnUiThread {
                    if (isFinishing) return@runOnUiThread
                    stateText.text = "Link lost"
                    handler.postDelayed({ finish() }, 1200)
                }
            }
        )

        if (isOwner) signaling.host() else signaling.join("192.168.49.1")

        micButton.setOnClickListener {
            micOn = !micOn
            rtc?.setMicEnabled(micOn)
            micButton.setImageResource(if (micOn) R.drawable.ic_mic else R.drawable.ic_mic_off)
            micButton.setBackgroundResource(
                if (micOn) R.drawable.bg_glass_circle else R.drawable.bg_glass_circle_on
            )
        }
        camButton.setOnClickListener {
            camOn = !camOn
            rtc?.setCameraEnabled(camOn)
            camButton.setBackgroundResource(
                if (camOn) R.drawable.bg_glass_circle else R.drawable.bg_glass_circle_on
            )
        }
        findViewById<View>(R.id.flipButton).setOnClickListener { rtc?.switchCamera() }
        findViewById<View>(R.id.speakerButton).setOnClickListener { view ->
            speakerOn = !speakerOn
            val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audio.isSpeakerphoneOn = speakerOn
            view.setBackgroundResource(
                if (speakerOn) R.drawable.bg_glass_circle_on else R.drawable.bg_glass_circle
            )
        }
        findViewById<View>(R.id.endButton).setOnClickListener {
            runCatching { send(JSONObject().put("type", "bye")) }
            finish()
        }
    }

    private fun send(message: JSONObject) {
        runCatching { signaling.send(message) }
    }

    /** Always runs on the UI thread: EGL and the camera must be created there. */
    private fun startMedia(withVideo: Boolean) {
        runOnUiThread { startMediaOnUi(withVideo) }
    }

    private fun startMediaOnUi(withVideo: Boolean) {
        if (mediaStarted || isFinishing) return
        mediaStarted = true
        try {
            val client = RtcClient(this, withVideo, object : RtcClient.Listener {
                override fun onLocalDescription(sdp: SessionDescription) {
                    send(JSONObject().put("type", sdp.type.canonicalForm()).put("sdp", sdp.description))
                }

                override fun onLocalIce(candidate: IceCandidate) {
                    send(
                        JSONObject()
                            .put("type", "ice")
                            .put("sdpMid", candidate.sdpMid)
                            .put("sdpMLineIndex", candidate.sdpMLineIndex)
                            .put("candidate", candidate.sdp)
                    )
                }

                override fun onRemoteTrack(track: VideoTrack) {
                    runOnUiThread {
                        runCatching {
                            remote.visibility = View.VISIBLE
                            track.addSink(remote)
                            avatarBox.visibility = View.GONE
                        }
                    }
                }

                override fun onState(text: String) {
                    runOnUiThread {
                        stateText.text = text
                        if (text == "Connected" && !connected) {
                            connected = true
                            setControlsEnabled(true)
                            handler.post(ticker)
                        }
                    }
                }
            })
            rtc = client

            client.eglContext()?.let { gl ->
                runCatching { remote.init(gl, null) }
            }

            client.init(if (withVideo) local else null)

            if (!client.hasVideo()) {
                local.visibility = View.GONE
                camButton.visibility = View.GONE
            }
            avatarBox.visibility = View.VISIBLE

            if (isOwner) client.startCall()
        } catch (error: Throwable) {
            stateText.text = "Could not start the call"
        }
    }

    private fun setControlsEnabled(enabled: Boolean) {
        listOf(micButton, camButton, findViewById<View>(R.id.flipButton),
            findViewById<View>(R.id.speakerButton)).forEach {
            it.alpha = if (enabled) 1f else 0.4f
            it.isEnabled = enabled
        }
    }

    private fun handleSignal(message: JSONObject) {
        when (message.optString("type")) {
            "hello" -> {
                val video = message.optBoolean("video", false)
                val name = message.optString("name", peerName)
                runOnUiThread {
                    peerName = name
                    findViewById<TextView>(R.id.peerName).text = name
                    avatarText.text = name.firstOrNull()?.uppercase() ?: "?"
                    findViewById<TextView>(R.id.callType).text =
                        if (video) "VIDEO CALL" else "VOICE CALL"
                }
                startMedia(video)
            }
            "offer", "answer" -> {
                val type = if (message.getString("type") == "offer")
                    SessionDescription.Type.OFFER else SessionDescription.Type.ANSWER
                rtc?.onRemoteDescription(SessionDescription(type, message.getString("sdp")))
            }
            "ice" -> {
                rtc?.onRemoteIce(
                    IceCandidate(
                        message.getString("sdpMid"),
                        message.getInt("sdpMLineIndex"),
                        message.getString("candidate")
                    )
                )
            }
            "bye" -> runOnUiThread { finish() }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        runCatching { signaling.close() }
        runCatching { rtc?.close() }
    }
}
