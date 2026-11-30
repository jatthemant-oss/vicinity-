package com.vicinity.app

import android.content.Context
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import org.webrtc.IceCandidate
import org.webrtc.SessionDescription
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

class CallActivity : AppCompatActivity() {

    private lateinit var rtc: RtcClient
    private lateinit var signaling: Signaling
    private lateinit var remote: SurfaceViewRenderer
    private lateinit var local: SurfaceViewRenderer
    private lateinit var timerText: TextView
    private lateinit var stateText: TextView
    private lateinit var micButton: View
    private lateinit var camButton: View

    private val handler = Handler(Looper.getMainLooper())
    private var seconds = 0
    private var micOn = true
    private var camOn = true
    private var speakerOn = true
    private var started = false

    private val ticker = object : Runnable {
        override fun run() {
            seconds++
            timerText.text = String.format("%02d:%02d", seconds / 60, seconds % 60)
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_call)

        val isOwner = intent.getBooleanExtra("owner", false)
        val peerName = intent.getStringExtra("name") ?: "Nearby phone"
        val withVideo = intent.getBooleanExtra("video", true)

        findViewById<TextView>(R.id.peerName).text = peerName
        remote = findViewById(R.id.remoteRenderer)
        local = findViewById(R.id.localRenderer)
        timerText = findViewById(R.id.timerText)
        stateText = findViewById(R.id.stateText)
        micButton = findViewById(R.id.micButton)
        camButton = findViewById(R.id.camButton)

        rtc = RtcClient(this, withVideo, object : RtcClient.Listener {
            override fun onLocalDescription(sdp: SessionDescription) {
                signaling.send(
                    JSONObject().put("type", sdp.type.canonicalForm()).put("sdp", sdp.description)
                )
            }

            override fun onLocalIce(candidate: IceCandidate) {
                signaling.send(
                    JSONObject()
                        .put("type", "ice")
                        .put("sdpMid", candidate.sdpMid)
                        .put("sdpMLineIndex", candidate.sdpMLineIndex)
                        .put("candidate", candidate.sdp)
                )
            }

            override fun onRemoteTrack(track: VideoTrack) {
                runOnUiThread {
                    remote.visibility = View.VISIBLE
                    track.addSink(remote)
                }
            }

            override fun onState(text: String) {
                runOnUiThread {
                    stateText.text = text
                    if (text == "Connected" && !started) {
                        started = true
                        handler.post(ticker)
                    }
                }
            }
        })

        remote.init(rtc.egl().eglBaseContext, null)
        rtc.init(local)
        if (!rtc.hasVideo()) {
            local.visibility = View.GONE
            camButton.visibility = View.GONE
        }

        signaling = Signaling(
            onMessage = { message -> handleSignal(message) },
            onReady = {
                runOnUiThread { stateText.text = "Link open" }
                if (isOwner) rtc.startCall()
            },
            onClosed = {
                runOnUiThread {
                    stateText.text = "Link lost"
                    finish()
                }
            }
        )

        if (isOwner) signaling.host() else signaling.join("192.168.49.1")

        micButton.setOnClickListener {
            micOn = !micOn
            rtc.setMicEnabled(micOn)
            micButton.setBackgroundResource(if (micOn) R.drawable.bg_control else R.drawable.bg_control_on)
        }
        camButton.setOnClickListener {
            camOn = !camOn
            rtc.setCameraEnabled(camOn)
            camButton.setBackgroundResource(if (camOn) R.drawable.bg_control else R.drawable.bg_control_on)
        }
        findViewById<View>(R.id.flipButton).setOnClickListener { rtc.switchCamera() }
        findViewById<View>(R.id.speakerButton).setOnClickListener {
            speakerOn = !speakerOn
            val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audio.isSpeakerphoneOn = speakerOn
            it.setBackgroundResource(if (speakerOn) R.drawable.bg_control_on else R.drawable.bg_control)
        }
        findViewById<View>(R.id.endButton).setOnClickListener {
            runCatching { signaling.send(JSONObject().put("type", "bye")) }
            finish()
        }
    }

    private fun handleSignal(message: JSONObject) {
        when (message.optString("type")) {
            "offer", "answer" -> {
                val type = if (message.getString("type") == "offer")
                    SessionDescription.Type.OFFER else SessionDescription.Type.ANSWER
                rtc.onRemoteDescription(SessionDescription(type, message.getString("sdp")))
            }
            "ice" -> {
                rtc.onRemoteIce(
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
        runCatching { rtc.close() }
    }
}
