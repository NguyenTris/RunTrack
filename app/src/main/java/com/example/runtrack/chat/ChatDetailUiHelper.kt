package com.example.runtrack.chat

import android.content.Context
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.bumptech.glide.Glide
import com.example.runtrack.R
import com.example.runtrack.SessionManager
import com.example.runtrack.network.ApiClient
import com.example.runtrack.network.ApiConfig
import com.google.android.material.button.MaterialButton
import com.google.android.material.floatingactionbutton.FloatingActionButton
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

    suspend fun fetchAndCacheCurrentUserId(context: Context): Int {
        return try {
            val res = withContext(Dispatchers.IO) {
                ApiClient.getAuthenticatedService(context).getCurrentUser()
            }
            val userId = res.body()?.id ?: 0
            if (res.isSuccessful && userId > 0) {
                SessionManager.saveUserId(context, userId)
                userId
            } else 0
        } catch (_: Exception) {
            0
        }
    }

    fun applySystemInsets(root: View?) {
        root?.let {
            ViewCompat.setOnApplyWindowInsetsListener(it) { _, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
                val bottom = ChatKeyboardInsetHelper.computeBottomPadding(bars.bottom, ime.bottom)
                it.setPadding(bars.left, bars.top, bars.right, bottom)
                insets
            }
        }
    }

    fun disableChatForNonFriends(
        btnUnfriend: MaterialButton?,
        tvBanner: TextView?,
        etInput: EditText,
        btnSend: FloatingActionButton
    ) {
        btnUnfriend?.visibility = View.GONE
        tvBanner?.visibility = View.VISIBLE
        etInput.isEnabled = false
        etInput.hint = "Bạn cần kết bạn để nhắn tin..."
        btnSend.isEnabled = false
        btnSend.alpha = 0.5f
    }
}
