package com.example.runtrack.chat

import android.graphics.Color
import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.example.runtrack.R
import com.example.runtrack.network.ApiConfig
import com.google.android.material.imageview.ShapeableImageView

class ChatAdapter(
    private var chatList: List<ChatItem>,
    private val onItemClick: (ChatItem) -> Unit
) : RecyclerView.Adapter<ChatAdapter.ChatViewHolder>() {

    inner class ChatViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val ivAvatar: ShapeableImageView = itemView.findViewById(R.id.iv_avatar)
        val ivGroupIcon: ImageView = itemView.findViewById(R.id.iv_group_icon)
        val viewOnlineDot: View = itemView.findViewById(R.id.view_online_dot)
        val tvName: TextView = itemView.findViewById(R.id.tv_chat_name)
        val tvLastMessage: TextView = itemView.findViewById(R.id.tv_last_message)
        val tvTime: TextView = itemView.findViewById(R.id.tv_chat_time)
        val tvUnreadBadge: TextView = itemView.findViewById(R.id.tv_unread_badge)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ChatViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_chat_message, parent, false)
        return ChatViewHolder(view)
    }

    override fun onBindViewHolder(holder: ChatViewHolder, position: Int) {
        val item = chatList[position]
        holder.tvName.text = item.name
        holder.tvLastMessage.text = item.lastMessage
        holder.tvTime.text = item.time

        bindAvatarAndOnline(holder, item)
        bindUnreadState(holder, item)

        holder.itemView.setOnClickListener { onItemClick(item) }
    }

    private fun bindAvatarAndOnline(holder: ChatViewHolder, item: ChatItem) {
        if (item.isGroup) {
            holder.ivGroupIcon.visibility = View.VISIBLE
            holder.ivAvatar.visibility = View.GONE
            holder.viewOnlineDot.visibility = View.GONE
            return
        }

        holder.ivGroupIcon.visibility = View.GONE
        holder.ivAvatar.visibility = View.VISIBLE
        if (!item.avatarUrl.isNullOrBlank()) {
            val fullUrl = if (item.avatarUrl.startsWith("http://") || item.avatarUrl.startsWith("https://")) {
                item.avatarUrl
            } else {
                ApiConfig.BASE_URL.trimEnd('/') + "/" + item.avatarUrl.trimStart('/')
            }
            Glide.with(holder.itemView.context)
                .load(fullUrl)
                .placeholder(R.drawable.ic_person_chat)
                .error(R.drawable.ic_person_chat)
                .circleCrop()
                .into(holder.ivAvatar)
        } else if (item.avatarResId != null) {
            holder.ivAvatar.setImageResource(item.avatarResId)
        } else {
            holder.ivAvatar.setImageResource(R.drawable.ic_person_chat)
        }
        holder.viewOnlineDot.visibility = if (item.isOnline) View.VISIBLE else View.GONE
    }

    private fun bindUnreadState(holder: ChatViewHolder, item: ChatItem) {
        if (item.unreadCount > 0) {
            holder.tvUnreadBadge.visibility = View.VISIBLE
            holder.tvUnreadBadge.text = if (item.unreadCount > 99) "99+" else item.unreadCount.toString()
            holder.tvTime.setTextColor(Color.parseColor("#FC4C02"))
            holder.tvLastMessage.setTextColor(Color.parseColor("#F4F4F6"))
            holder.tvLastMessage.setTypeface(null, Typeface.BOLD)
        } else {
            holder.tvUnreadBadge.visibility = View.GONE
            holder.tvTime.setTextColor(Color.parseColor("#9CA3AF"))
            holder.tvLastMessage.setTextColor(Color.parseColor("#9CA3AF"))
            holder.tvLastMessage.setTypeface(null, Typeface.NORMAL)
        }
    }

    override fun getItemCount(): Int = chatList.size

    fun updateList(newList: List<ChatItem>) {
        chatList = newList
        notifyDataSetChanged()
    }
}
