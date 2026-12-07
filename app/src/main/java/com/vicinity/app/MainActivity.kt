package com.vicinity.app

import android.content.Intent
import android.net.wifi.p2p.WifiP2pInfo
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var wifi: WifiDirectManager
    private lateinit var adapter: PeerAdapter
    private lateinit var statusText: TextView
    private lateinit var emptyText: TextView
    private lateinit var emptyIcon: View

    private var discoveryStarted = false
    private var pendingVideo = true
    private var pendingName = "Nearby phone"
    private var callInFlight = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusText = findViewById(R.id.statusText)
        emptyText = findViewById(R.id.emptyText)
        emptyIcon = findViewById(R.id.emptyIcon)

        val list = findViewById<RecyclerView>(R.id.deviceList)
        adapter = PeerAdapter { peer, video ->
            if (callInFlight) return@PeerAdapter
            callInFlight = true
            pendingVideo = video
            pendingName = peer.name
            statusText.text = "Connecting to ${peer.name}"
            try {
                wifi.connect(peer)
            } catch (error: Throwable) {
                callInFlight = false
                statusText.text = "Could not start: ${error.message ?: error.javaClass.simpleName}"
            }
        }
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter

        findViewById<View>(R.id.scanButton).setOnClickListener {
            adapter.submit(emptyList())
            emptyText.visibility = View.VISIBLE
            emptyIcon.visibility = View.VISIBLE
            wifi.discover()
        }

        wifi = WifiDirectManager(this).apply {
            listener = object : WifiDirectManager.Listener {
                override fun onPeers(peers: List<WifiDirectManager.Peer>) {
                    adapter.submit(peers)
                    val empty = peers.isEmpty()
                    emptyText.visibility = if (empty) View.VISIBLE else View.GONE
                    emptyIcon.visibility = if (empty) View.VISIBLE else View.GONE
                }

                override fun onStatus(text: String) {
                    statusText.text = text
                }

                override fun onConnected(info: WifiP2pInfo) {
                    if (isFinishing) return
                    try {
                        startActivity(
                            Intent(this@MainActivity, CallActivity::class.java).apply {
                                putExtra("owner", info.isGroupOwner)
                                putExtra("name", pendingName)
                                putExtra("video", pendingVideo)
                            }
                        )
                    } catch (error: Throwable) {
                        callInFlight = false
                        statusText.text = "Could not open call: ${error.message ?: error.javaClass.simpleName}"
                    }
                }
            }
        }

        if (!Requirements.ready(this)) {
            startActivity(Intent(this, SetupActivity::class.java))
        }

        showLastCrashIfAny()
    }

    override fun onResume() {
        super.onResume()
        callInFlight = false
        if (Requirements.ready(this) && !discoveryStarted) startDiscovery()
    }

    private fun startDiscovery() {
        if (discoveryStarted) return
        discoveryStarted = true
        wifi.start()
    }

    override fun onDestroy() {
        super.onDestroy()
        runCatching { wifi.stop() }
    }

    /** A crash from the previous run is shown as readable text, not a silent close. */
    private fun showLastCrashIfAny() {
        val file = File(filesDir, VicinityApp.CRASH_FILE)
        if (!file.exists()) return
        val report = runCatching { file.readText() }.getOrNull() ?: return
        runCatching { file.delete() }
        AlertDialog.Builder(this)
            .setTitle("Vicinity stopped last time")
            .setMessage(report.take(1200))
            .setPositiveButton("Copy") { _, _ ->
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("crash", report))
            }
            .setNegativeButton("Dismiss", null)
            .show()
    }
}
