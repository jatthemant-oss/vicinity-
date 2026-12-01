package com.vicinity.app

import android.content.Intent
import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

class MainActivity : AppCompatActivity() {

    private lateinit var wifi: WifiDirectManager
    private lateinit var adapter: PeerAdapter
    private lateinit var statusText: TextView
    private lateinit var emptyText: TextView

    private var discoveryStarted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusText = findViewById(R.id.statusText)
        emptyText = findViewById(R.id.emptyText)
        val list = findViewById<RecyclerView>(R.id.deviceList)
        adapter = PeerAdapter { peer -> wifi.connect(peer) }
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter

        findViewById<android.view.View>(R.id.scanButton).setOnClickListener { wifi.discover() }

        wifi = WifiDirectManager(this).apply {
            listener = object : WifiDirectManager.Listener {
                override fun onPeers(peers: List<WifiDirectManager.Peer>) {
                    adapter.submit(peers)
                    emptyText.visibility =
                        if (peers.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE
                }

                override fun onStatus(text: String) {
                    statusText.text = text
                }

                override fun onConnected(info: android.net.wifi.p2p.WifiP2pInfo) {
                    val intent = Intent(this@MainActivity, CallActivity::class.java).apply {
                        putExtra("owner", info.isGroupOwner)
                        putExtra("name", "Nearby phone")
                        putExtra("video", true)
                    }
                    startActivity(intent)
                }
            }
        }

        if (!Requirements.ready(this)) {
            startActivity(Intent(this, SetupActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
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
}
