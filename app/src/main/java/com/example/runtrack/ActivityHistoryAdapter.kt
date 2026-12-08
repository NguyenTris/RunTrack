package com.example.runtrack

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.example.runtrack.network.model.dashboard.ActivityItem
import com.google.android.gms.maps.MapView
import java.text.SimpleDateFormat
import java.util.Locale

class ActivityHistoryAdapter(
    private val items: ArrayList<ActivityItem>,
    private val onItemClick: (ActivityItem) -> Unit
) : RecyclerView.Adapter<ActivityHistoryAdapter.ViewHolder>() {

    class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val tvTitle: TextView = itemView.findViewById(R.id.tv_history_title)
        val tvTypeBadge: TextView = itemView.findViewById(R.id.tv_history_type_badge)
        val tvDateTime: TextView = itemView.findViewById(R.id.tv_history_date_time)
        val tvDistance: TextView = itemView.findViewById(R.id.tv_history_distance)
        val tvUnitLabel: TextView? = itemView.findViewById(R.id.tv_history_unit_label)
        val tvDuration: TextView = itemView.findViewById(R.id.tv_history_duration)
        val tvPace: TextView = itemView.findViewById(R.id.tv_history_pace)
        val tvExtraStats: TextView = itemView.findViewById(R.id.tv_history_extra_stats)
        val mapView: MapView = itemView.findViewById(R.id.map_history_thumb)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_activity_history, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        val context = holder.itemView.context

        holder.tvTitle.text = item.title.ifBlank { "Buổi chạy bộ" }
        holder.tvTypeBadge.text = item.activity_type.ifBlank { "Ngoài trời" }

        val dateStr = if (!item.start_time.isNullOrBlank()) item.start_time else (item.run_date ?: "")
        holder.tvDateTime.text = formatDateTime(dateStr)

        holder.tvDistance.text = com.example.runtrack.util.UnitUtils.formatDistanceValue(context, item.distance_km.toDouble())
        holder.tvUnitLabel?.text = com.example.runtrack.util.UnitUtils.getDistanceUnit(context, uppercase = true)
        val durationSec = if (item.duration_seconds > 0) item.duration_seconds else item.duration_minutes * 60
        holder.tvDuration.text = formatDuration(durationSec)
        holder.tvPace.text = com.example.runtrack.util.UnitUtils.formatPaceValue(context, item.avg_pace_seconds)
        holder.tvExtraStats.text = "${item.avg_heart_rate} bpm • ${item.calories_burned} kcal"

        val fallbackLatLng = RealMapThumbnailHelper.resolveFallbackLatLng(context)
        RealMapThumbnailHelper.renderLiteMap(
            mapView = holder.mapView,
            points = item.route_points,
            strokeColor = Color.parseColor("#FF5722"),
            fallbackLatLng = fallbackLatLng,
            paddingPx = 12
        ) {
            onItemClick(item)
        }

        holder.itemView.setOnClickListener { onItemClick(item) }
    }

    override fun onViewRecycled(holder: ViewHolder) {
        super.onViewRecycled(holder)
        RealMapThumbnailHelper.clearLiteMap(holder.mapView)
    }

    override fun getItemCount(): Int = items.size

    fun updateList(newItems: List<ActivityItem>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    private fun formatDateTime(dateStr: String): String {
        if (dateStr.isBlank()) return "--:-- • --/--/----"
        try {
            val sdfIso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.getDefault())
            val date = sdfIso.parse(dateStr) ?: return dateStr
            val sdfOut = SimpleDateFormat("HH:mm • dd/MM/yyyy", Locale.getDefault())
            return sdfOut.format(date)
        } catch (_: Exception) {
            return dateStr
        }
    }

    private fun formatDuration(seconds: Int): String {
        val hrs = seconds / 3600
        val mins = (seconds % 3600) / 60
        val secs = seconds % 60
        return if (hrs > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }
}
