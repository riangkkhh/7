package com.wificontrol.app

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

data class WifiNet(
    val ssid: String,
    val level: Int,
    val percent: Int,
    val bars: Int,
    val secure: Boolean,
    val sae: Boolean,
    val wep: Boolean,
    val security: String,
    val band: String,
    val connected: Boolean
)

class NetworkAdapter(private val onClick: (WifiNet) -> Unit) :
    RecyclerView.Adapter<NetworkAdapter.VH>() {

    private var items: List<WifiNet> = emptyList()

    fun submit(list: List<WifiNet>) {
        items = list
        notifyDataSetChanged()
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val signal: SignalView = v.findViewById(R.id.signal)
        val name: TextView = v.findViewById(R.id.name)
        val detail: TextView = v.findViewById(R.id.detail)
        val tag: TextView = v.findViewById(R.id.tag)
        val lock: View = v.findViewById(R.id.lock)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_network, parent, false))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(h: VH, position: Int) {
        val n = items[position]
        h.signal.bars = n.bars
        h.name.text = n.ssid
        val parts = mutableListOf(n.security)
        if (n.band.isNotEmpty()) parts.add(n.band)
        parts.add("${n.percent}%")
        h.detail.text = parts.joinToString("  ·  ")
        h.tag.visibility = if (n.connected) View.VISIBLE else View.GONE
        h.lock.visibility = if (n.secure) View.VISIBLE else View.GONE
        h.itemView.setOnClickListener { onClick(n) }
    }
}
