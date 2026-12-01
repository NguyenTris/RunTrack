package com.example.runtrack.chat

import android.content.Context
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.bumptech.glide.Glide
import com.example.runtrack.R
import com.example.runtrack.network.ApiClient
import com.example.runtrack.network.ApiConfig
import com.google.android.material.imageview.ShapeableImageView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object ChatDetailUiHelper {

    fun loadAvatar(context: Context, imageView: ShapeableImageView?, avatarUrl: String?) {
        if (avatarUrl.isNullOrBlank() || imageView == null) {
            imageView?.setImageResource(R.drawable.ic_person_chat)
            return
        }
        val fullUrl = if (avatarUrl.startsWith("http://") || avatarUrl.startsWith("https://")) {
            avatarUrl
        } else {
            ApiConfig.BASE_URL.trimEnd('/') + "/" + avatarUrl.trimStart('/')
        }
        Glide.with(context)
            .load(fullUrl)
            .placeholder(R.drawable.ic_person_chat)
            .error(R.drawable.ic_person_chat)
            .circleCrop()
            .into(imageView)
    }

    fun showUnfriendDialog(
        context: Context,
        scope: CoroutineScope,
        targetUserId: Int,
        partnerName: String,
        onUnfriended: () -> Unit
    ) {
        AlertDialog.Builder(context)
            .setTitle("Hủy kết bạn")
            .setMessage("Bạn có chắc chắn muốn hủy kết bạn với $partnerName?")
            .setPositiveButton("Hủy kết bạn") { dialog, _ ->
                dialog.dismiss()
                performUnfriend(context, scope, targetUserId, partnerName, onUnfriended)
            }
            .setNegativeButton("Quay lại", null)
            .show()
    }

    private fun performUnfriend(
        context: Context,
        scope: CoroutineScope,
        targetUserId: Int,
        partnerName: String,
        onUnfriended: () -> Unit
    ) {
        scope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    ApiClient.getAuthenticatedService(context).removeFriendship(targetUserId)
                }
                if (res.isSuccessful) {
                    Toast.makeText(context, "Đã hủy kết bạn với $partnerName", Toast.LENGTH_SHORT).show()
                    onUnfriended()
                } else {
                    Toast.makeText(context, "Hủy kết bạn thất bại", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Lỗi kết nối: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
