package com.vicinity.app

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.util.Log

/**
 * Wraps Wi-Fi Direct: discovery, group formation and connection info.
 * No router, no internet, no SIM involved.
 */
class WifiDirectManager(private val context: Context) {

    interface Listener {
        fun onPeers(peers: List<Peer>)
        fun onStatus(text: String)
        fun onConnected(info: WifiP2pInfo)
    }

    data class Peer(val name: String, val address: String, val status: Int)

    var listener: Listener? = null

    private val manager: WifiP2pManager? =
        context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
    private var channel: WifiP2pManager.Channel? = null
    private var receiver: BroadcastReceiver? = null

    fun start() {
        val m = manager ?: run {
            listener?.onStatus("Wi-Fi Direct is not available on this phone")
            return
        }
        channel = m.initialize(context, context.mainLooper) { }
        val filter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
        }
        receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                when (intent.action) {
                    WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> requestPeers()
                    WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> requestConnectionInfo()
                    WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                        val enabled = intent.getIntExtra(
                            WifiP2pManager.EXTRA_WIFI_STATE, -1
                        ) == WifiP2pManager.WIFI_P2P_STATE_ENABLED
                        if (!enabled) listener?.onStatus("Turn Wi-Fi on to find nearby phones")
                    }
                }
            }
        }
        context.registerReceiver(receiver, filter)
        discover()
    }

    fun stop() {
        receiver?.let { runCatching { context.unregisterReceiver(it) } }
        receiver = null
        channel?.let { ch -> runCatching { manager?.removeGroup(ch, null) } }
        channel?.let { ch -> runCatching { manager?.stopPeerDiscovery(ch, null) } }
    }

    @SuppressLint("MissingPermission")
    fun discover() {
        val m = manager ?: return
        val ch = channel ?: return
        listener?.onStatus("Looking for nearby phones")
        m.discoverPeers(ch, object : WifiP2pManager.ActionListener {
            override fun onSuccess() = Unit
            override fun onFailure(reason: Int) {
                listener?.onStatus("Could not start discovery ($reason)")
            }
        })
    }

    @SuppressLint("MissingPermission")
    private fun requestPeers() {
        val m = manager ?: return
        val ch = channel ?: return
        m.requestPeers(ch) { list ->
            val peers = list.deviceList.map {
                Peer(it.deviceName ?: "Unknown device", it.deviceAddress, it.status)
            }
            listener?.onPeers(peers)
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestConnectionInfo() {
        val m = manager ?: return
        val ch = channel ?: return
        m.requestConnectionInfo(ch) { info ->
            if (info != null && info.groupFormed) {
                listener?.onStatus(
                    if (info.isGroupOwner) "Linked — you are hosting" else "Linked to the other phone"
                )
                listener?.onConnected(info)
            }
        }
    }

    /** Connects to a peer. The phone that receives the invitation becomes group owner. */
    @SuppressLint("MissingPermission")
    fun connect(peer: Peer) {
        val m = manager ?: return
        val ch = channel ?: return
        val config = WifiP2pConfig().apply {
            deviceAddress = peer.address
            groupOwnerIntent = 0
        }
        listener?.onStatus("Connecting to ${peer.name}")
        m.connect(ch, config, object : WifiP2pManager.ActionListener {
            override fun onSuccess() = Unit
            override fun onFailure(reason: Int) {
                Log.w(Config.TAG, "connect failed: $reason")
                listener?.onStatus("Could not connect ($reason). Try again.")
            }
        })
    }

    companion object {
        fun statusLabel(status: Int): String = when (status) {
            WifiP2pDevice.AVAILABLE -> "Ready"
            WifiP2pDevice.INVITED -> "Invited"
            WifiP2pDevice.CONNECTED -> "Connected"
            WifiP2pDevice.FAILED -> "Failed"
            WifiP2pDevice.UNAVAILABLE -> "Out of range"
            else -> "Unknown"
        }
    }
}
