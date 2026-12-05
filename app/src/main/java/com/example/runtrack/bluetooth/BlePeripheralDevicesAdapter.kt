package com.example.runtrack.bluetooth

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.example.runtrack.R

class BlePeripheralDevicesAdapter(
    private val devices: MutableList<BlePeripheralDevice>,
    private val isActiveConnectedMode: Boolean,
    private val onActionClick: (BlePeripheralDevice, Int) -> Unit
) : RecyclerView.Adapter<BlePeripheralDevicesAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val ivIcon: ImageView = view.findViewById(R.id.iv_device_icon)
        val tvName: TextView = view.findViewById(R.id.tv_device_name)
        val tvDetails: TextView = view.findViewById(R.id.tv_device_details)
        val tvMetrics: TextView = view.findViewById(R.id.tv_device_metrics)
        val tvLastConnected: TextView = view.findViewById(R.id.tv_device_last_connected)
        val btnAction: TextView = view.findViewById(R.id.btn_action_device)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_ble_device, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val device = devices[position]
        val context = holder.itemView.context

        holder.tvName.text = device.name
        holder.tvDetails.text = "${device.categoryLabel} · MAC: ${device.id}"

        if (isActiveConnectedMode) {
            holder.tvMetrics.visibility = View.VISIBLE
            holder.tvLastConnected.visibility = View.GONE

            val metricsStr = if (device.liveMetricsText.isNotEmpty()) {
                "PIN: ${device.batteryLevel}% · RSSI: ${device.rssi} dBm · ${device.liveMetricsText}"
            } else {
                "PIN: ${device.batteryLevel}% · RSSI: ${device.rssi} dBm · ĐANG KẾT NỐI"
            }
            holder.tvMetrics.text = metricsStr

            holder.btnAction.text = "NGẮT KẾT NỐI"
            val orangeColor = ContextCompat.getColor(context, R.color.text_accent_orange)
            holder.btnAction.setTextColor(orangeColor)
            holder.ivIcon.setBackgroundResource(R.drawable.bg_badge_orange)
        } else {
            holder.tvMetrics.visibility = View.GONE
            holder.tvLastConnected.visibility = View.VISIBLE

            holder.tvLastConnected.text = "Lần cuối: ${device.lastConnectedTime}"

            holder.btnAction.text = "KẾT NỐI"
            val cyanColor = ContextCompat.getColor(context, R.color.text_accent_cyan)
            holder.btnAction.setTextColor(cyanColor)
            holder.ivIcon.setBackgroundResource(R.drawable.bg_badge_dark)
        }

        holder.btnAction.setOnClickListener {
            val currentPos = holder.bindingAdapterPosition
            if (currentPos != RecyclerView.NO_POSITION) {
                onActionClick(devices[currentPos], currentPos)
            }
        }
    }

    override fun getItemCount(): Int = devices.size

    fun removeAt(position: Int): BlePeripheralDevice {
        val item = devices.removeAt(position)
        notifyItemRemoved(position)
        return item
    }

    fun addItem(device: BlePeripheralDevice) {
        devices.add(0, device)
        notifyItemInserted(0)
    }

    fun updateData(newDevices: List<BlePeripheralDevice>) {
        devices.clear()
        devices.addAll(newDevices)
        notifyDataSetChanged()
    }
}
