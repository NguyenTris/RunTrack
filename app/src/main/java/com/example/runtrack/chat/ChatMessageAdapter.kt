package com.example.runtrack.chat

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.example.runtrack.R
import com.example.runtrack.network.ApiConfig
import com.google.android.material.imageview.ShapeableImageView

class ChatMessageAdapter(
    private val messagesList: MutableList<ChatMessage>
) : RecyclerView.Adapter<ChatMessageAdapter.MessageViewHolder>() {

    class MessageViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val tvDateHeader: TextView = itemView.findViewById(R.id.tv_date_header)
        val ivReceivedAvatar: ShapeableImageView? = itemView.findViewById(R.id.iv_received_avatar)
        val layoutReceived: LinearLayout = itemView.findViewById(R.id.layout_received_message)
        val tvReceivedText: TextView = itemView.findViewById(R.id.tv_received_text)
        val tvReceivedTime: TextView = itemView.findViewById(R.id.tv_received_time)

        val layoutSent: LinearLayout = itemView.findViewById(R.id.layout_sent_message)
        val tvSentText: TextView = itemView.findViewById(R.id.tv_sent_text)
        val tvSentTime: TextView = itemView.findViewById(R.id.tv_sent_time)
        val tvReadStatus: TextView = itemView.findViewById(R.id.tv_read_status)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MessageViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_chat_bubble, parent, false)
        return MessageViewHolder(view)
    }

    override fun onBindViewHolder(holder: MessageViewHolder, position: Int) {
        val message = messagesList[position]

        if (!message.dateHeader.isNullOrBlank()) {
            holder.tvDateHeader.visibility = View.VISIBLE
            holder.tvDateHeader.text = message.dateHeader
        } else {
            holder.tvDateHeader.visibility = View.GONE
        }

        if (message.isFromMe) {
            bindSentMessage(holder, message, position)
        } else {
            bindReceivedMessage(holder, message)
        }
    }

    private fun bindSentMessage(holder: MessageViewHolder, message: ChatMessage, position: Int) {
        holder.layoutSent.visibility = View.VISIBLE
        holder.layoutReceived.visibility = View.GONE
        holder.ivReceivedAvatar?.visibility = View.GONE
        holder.tvSentText.text = message.text
        holder.tvSentTime.text = message.time

        val isLastItem = position == messagesList.size - 1
        if (isLastItem) {
            holder.tvReadStatus.visibility = View.VISIBLE
            holder.tvReadStatus.text = if (message.isRead) "Đã xem" else "Đã gửi"
        } else {
            holder.tvReadStatus.visibility = View.GONE
        }
    }

    private fun bindReceivedMessage(holder: MessageViewHolder, message: ChatMessage) {
        holder.layoutReceived.visibility = View.VISIBLE
        holder.layoutSent.visibility = View.GONE
        holder.tvReadStatus.visibility = View.GONE
        holder.ivReceivedAvatar?.visibility = View.VISIBLE
        holder.tvReceivedText.text = message.text
        holder.tvReceivedTime.text = message.time

        val avatarUrl = message.senderAvatarUrl
        if (!avatarUrl.isNullOrBlank() && holder.ivReceivedAvatar != null) {
            val fullUrl = if (avatarUrl.startsWith("http://") || avatarUrl.startsWith("https://")) {
                avatarUrl
            } else {
                ApiConfig.BASE_URL.trimEnd('/') + "/" + avatarUrl.trimStart('/')
            }
            Glide.with(holder.itemView.context)
                .load(fullUrl)
                .placeholder(R.drawable.ic_person_chat)
                .error(R.drawable.ic_person_chat)
                .circleCrop()
                .into(holder.ivReceivedAvatar)
        } else {
            holder.ivReceivedAvatar?.setImageResource(R.drawable.ic_person_chat)
        }
    }

    override fun getItemCount(): Int = messagesList.size

    fun addOrUpdateMessage(message: ChatMessage): Boolean {
        val existingIdx = messagesList.indexOfFirst { it.id == message.id }
        val updatedRaw = messagesList.toMutableList()
        if (existingIdx >= 0) {
            updatedRaw[existingIdx] = message
        } else {
            updatedRaw.add(message)
        }
        val withHeaders = ChatDateHelper.attachDateHeaders(updatedRaw)
        messagesList.clear()
        messagesList.addAll(withHeaders)
        notifyDataSetChanged()
        return existingIdx < 0
    }

    fun markAllMineAsRead() {
        var changed = false
        for (i in messagesList.indices) {
            val msg = messagesList[i]
            if (msg.isFromMe && !msg.isRead) {
                messagesList[i] = msg.copy(isRead = true)
                changed = true
            }
        }
        if (changed) {
            notifyDataSetChanged()
        }
    }

    fun updateList(newList: List<ChatMessage>) {
        val withHeaders = ChatDateHelper.attachDateHeaders(newList)
        if (withHeaders != messagesList) {
            messagesList.clear()
            messagesList.addAll(withHeaders)
            notifyDataSetChanged()
        }
    }
}
