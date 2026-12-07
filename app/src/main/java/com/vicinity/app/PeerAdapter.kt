package com.vicinity.app

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class PeerAdapter(
    private val onCall: (WifiDirectManager.Peer, Boolean) -> Unit
) : RecyclerView.Adapter<PeerAdapter.Holder>() {

    private var peers: List<WifiDirectManager.Peer> = emptyList()

    fun submit(list: List<WifiDirectManager.Peer>) {
        peers = list
        notifyDataSetChanged()
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val avatar: TextView = view.findViewById(R.id.avatar)
        val name: TextView = view.findViewById(R.id.name)
        val meta: TextView = view.findViewById(R.id.meta)
        val voice: ImageView = view.findViewById(R.id.voiceButton)
        val video: ImageView = view.findViewById(R.id.videoButton)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_peer, parent, false)
        return Holder(view)
    }

    override fun getItemCount(): Int = peers.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val peer = peers[position]
        holder.avatar.text = peer.name.firstOrNull()?.uppercase() ?: "?"
        holder.name.text = peer.name
        holder.meta.text = WifiDirectManager.statusLabel(peer.status)
        holder.voice.setOnClickListener { onCall(peer, false) }
        holder.video.setOnClickListener { onCall(peer, true) }
    }
}
