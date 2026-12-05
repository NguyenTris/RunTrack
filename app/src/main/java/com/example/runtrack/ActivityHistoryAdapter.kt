package com.example.runtrack

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.example.runtrack.network.model.dashboard.ActivityItem
import com.example.runtrack.network.model.dashboard.RoutePointDto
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
        val ivThumb: ImageView = itemView.findViewById(R.id.iv_history_thumb)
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

        if (item.activity_type.lowercase().contains("máy")) {
            holder.ivThumb.setImageResource(R.drawable.ic_nav_activity)
            holder.ivThumb.setPadding(16, 16, 16, 16)
        } else {
            holder.ivThumb.setPadding(0, 0, 0, 0)
            val routeBitmap = drawMiniRouteBitmap(item.route_points)
            if (routeBitmap != null) {
                holder.ivThumb.setImageBitmap(routeBitmap)
            } else {
                holder.ivThumb.setImageResource(R.drawable.ic_map_placeholder)
            }
        }

        holder.itemView.setOnClickListener { onItemClick(item) }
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

    private fun formatPace(paceSeconds: Int): String {
        if (paceSeconds <= 0) return "--'--"
        val mins = paceSeconds / 60
        val secs = paceSeconds % 60
        return String.format(Locale.US, "%d'%02d\"", mins, secs)
    }

    private fun drawMiniRouteBitmap(routePoints: List<RoutePointDto>?): Bitmap? {
        if (routePoints.isNullOrEmpty() || routePoints.size < 2) return null
        val width = 160
        val height = 160
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.parseColor("#1E293B"))

        var minLat = Double.MAX_VALUE
        var maxLat = -Double.MAX_VALUE
        var minLng = Double.MAX_VALUE
        var maxLng = -Double.MAX_VALUE

        for (pt in routePoints) {
            if (pt.lat < minLat) minLat = pt.lat
            if (pt.lat > maxLat) maxLat = pt.lat
            if (pt.lng < minLng) minLng = pt.lng
            if (pt.lng > maxLng) maxLng = pt.lng
        }

        val latDiff = if (maxLat - minLat == 0.0) 0.0001 else maxLat - minLat
        val lngDiff = if (maxLng - minLng == 0.0) 0.0001 else maxLng - minLng

        val paint = Paint().apply {
            color = Color.parseColor("#FF5722")
            strokeWidth = 6f
            style = Paint.Style.STROKE
            isAntiAlias = true
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        val padding = 20f
        val drawW = width - 2 * padding
        val drawH = height - 2 * padding

        val path = Path()
        for ((index, pt) in routePoints.withIndex()) {
            val x = (padding + ((pt.lng - minLng) / lngDiff) * drawW).toFloat()
            val y = (height - padding - ((pt.lat - minLat) / latDiff) * drawH).toFloat()
            if (index == 0) {
                path.moveTo(x, y)
            } else {
                path.lineTo(x, y)
            }
        }
        canvas.drawPath(path, paint)
        return bitmap
    }
}
