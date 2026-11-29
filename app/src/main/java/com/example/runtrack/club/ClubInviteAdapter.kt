package com.example.runtrack.club

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.example.runtrack.R
import com.example.runtrack.network.ApiConfig
import com.google.android.material.imageview.ShapeableImageView

class ClubInviteAdapter(
    private var inviteList: List<ClubInviteFriend>,
    private val onInviteClick: (ClubInviteFriend) -> Unit
) : RecyclerView.Adapter<ClubInviteAdapter.InviteViewHolder>() {

    class InviteViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val ivAvatar: ShapeableImageView = itemView.findViewById(R.id.iv_invite_avatar)
        val tvName: TextView = itemView.findViewById(R.id.tv_invite_name)
        val tvSub: TextView = itemView.findViewById(R.id.tv_invite_sub)
        val btnAction: TextView = itemView.findViewById(R.id.btn_invite_action)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): InviteViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_club_invite, parent, false)
        return InviteViewHolder(view)
    }

    override fun onBindViewHolder(holder: InviteViewHolder, position: Int) {
        val item = inviteList[position]
        holder.tvName.text = item.name
        holder.tvSub.text = item.location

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
        } else {
            holder.ivAvatar.setImageResource(R.drawable.ic_person_chat)
        }

        val context = holder.itemView.context
        if (item.isInvited) {
            holder.btnAction.text = "Đã mời"
            holder.btnAction.background = ContextCompat.getDrawable(context, R.drawable.bg_search_btn_action_joined)
            holder.btnAction.setTextColor(Color.parseColor("#8E8E93"))
        } else {
            holder.btnAction.text = "Mời"
            holder.btnAction.background = ContextCompat.getDrawable(context, R.drawable.bg_search_btn_action)
            holder.btnAction.setTextColor(Color.parseColor("#121212"))
        }

        holder.btnAction.setOnClickListener { onInviteClick(item) }
    }

    override fun getItemCount(): Int = inviteList.size

    fun updateList(newList: List<ClubInviteFriend>) {
        inviteList = newList
        notifyDataSetChanged()
    }
}
