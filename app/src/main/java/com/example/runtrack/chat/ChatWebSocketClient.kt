package com.example.runtrack.chat

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.example.runtrack.SessionManager
import com.example.runtrack.network.ApiConfig
import com.example.runtrack.network.model.chat.ChatMessageDto
import com.google.gson.Gson
import com.google.gson.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

interface ChatWsListener {
    fun onConnected() {}
    fun onDisconnected() {}
    fun onNewMessage(conversationId: String, message: ChatMessageDto) {}
    fun onTyping(conversationId: String, userId: Int, userName: String, isTyping: Boolean) {}
    fun onReadReceipt(conversationId: String, readerId: Int) {}
    fun onPresence(userId: Int, isOnline: Boolean) {}
}

class ChatWebSocketClient(
    private val context: Context,
    private val listener: ChatWsListener
) {
    private val gson = Gson()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val okHttpClient = OkHttpClient.Builder()
        .pingInterval(25, TimeUnit.SECONDS)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private var webSocket: WebSocket? = null
    @Volatile private var connected = false
    @Volatile private var shouldReconnect = false

    private val reconnectRunnable = Runnable {
        if (shouldReconnect && !connected) {
            openSocket()
        }
    }

    fun connect() {
        shouldReconnect = true
        mainHandler.removeCallbacks(reconnectRunnable)
        if (!connected) {
            openSocket()
        }
    }

    fun disconnect() {
        shouldReconnect = false
        connected = false
        mainHandler.removeCallbacks(reconnectRunnable)
        webSocket?.close(1000, "Screen closed")
        webSocket = null
    }

    fun isConnected(): Boolean = connected

    fun sendMessage(
        conversationId: String?,
        receiverId: Int?,
        clubId: Int?,
        content: String
    ): Boolean {
        val payload = JsonObject().apply {
            addProperty("type", "message")
            conversationId?.let { addProperty("conversation_id", it) }
            receiverId?.let { addProperty("receiver_id", it) }
            clubId?.let { addProperty("club_id", it) }
            addProperty("content", content)
        }
        return sendJson(payload)
    }

    fun sendTyping(conversationId: String, isTyping: Boolean): Boolean {
        val payload = JsonObject().apply {
            addProperty("type", "typing")
            addProperty("conversation_id", conversationId)
            addProperty("is_typing", isTyping)
        }
        return sendJson(payload)
    }

    fun sendRead(conversationId: String): Boolean {
        val payload = JsonObject().apply {
            addProperty("type", "read")
            addProperty("conversation_id", conversationId)
        }
        return sendJson(payload)
    }

    private fun sendJson(payload: JsonObject): Boolean {
        val ws = webSocket ?: return false
        if (!connected) return false
        return ws.send(payload.toString())
    }

    private fun buildWsUrl(token: String): String {
        val trimmed = ApiConfig.BASE_URL.trimEnd('/')
        val wsBase = when {
            trimmed.startsWith("https://") -> "wss://" + trimmed.removePrefix("https://")
            trimmed.startsWith("http://") -> "ws://" + trimmed.removePrefix("http://")
            else -> "ws://$trimmed"
        }
        val encodedToken = URLEncoder.encode(token, "UTF-8")
        return "$wsBase/ws/chat?token=$encodedToken"
    }

    private fun openSocket() {
        val token = SessionManager.getAuthToken(context)
        if (token.isNullOrBlank()) return

        webSocket?.cancel()
        val request = Request.Builder().url(buildWsUrl(token)).build()
        webSocket = okHttpClient.newWebSocket(request, socketListener)
    }

    private fun scheduleReconnect() {
        if (!shouldReconnect) return
        mainHandler.removeCallbacks(reconnectRunnable)
        mainHandler.postDelayed(reconnectRunnable, 3000L)
    }

    private val socketListener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            connected = true
            mainHandler.post { listener.onConnected() }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            handleIncomingEvent(text)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            connected = false
            mainHandler.post { listener.onDisconnected() }
            if (code != 4001) scheduleReconnect()
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            connected = false
            mainHandler.post { listener.onDisconnected() }
            scheduleReconnect()
        }
    }

    private fun handleIncomingEvent(rawJson: String) {
        try {
            val root = gson.fromJson(rawJson, JsonObject::class.java) ?: return
            when (root.get("type")?.asString) {
                "new_message" -> parseNewMessage(root)
                "typing" -> parseTyping(root)
                "read_receipt" -> parseReadReceipt(root)
                "presence" -> parsePresence(root)
            }
        } catch (_: Exception) {
        }
    }

    private fun parseNewMessage(root: JsonObject) {
        val convId = root.get("conversation_id")?.asString ?: return
        val msgElement = root.get("message") ?: return
        val dto = gson.fromJson(msgElement, ChatMessageDto::class.java) ?: return
        mainHandler.post { listener.onNewMessage(convId, dto) }
    }

    private fun parseTyping(root: JsonObject) {
        val convId = root.get("conversation_id")?.asString ?: return
        val userId = root.get("user_id")?.asInt ?: return
        val userName = root.get("user_name")?.asString.orEmpty()
        val isTyping = root.get("is_typing")?.asBoolean ?: false
        mainHandler.post { listener.onTyping(convId, userId, userName, isTyping) }
    }

    private fun parseReadReceipt(root: JsonObject) {
        val convId = root.get("conversation_id")?.asString ?: return
        val readerId = root.get("reader_id")?.asInt ?: return
        mainHandler.post { listener.onReadReceipt(convId, readerId) }
    }

    private fun parsePresence(root: JsonObject) {
        val userId = root.get("user_id")?.asInt ?: return
        val isOnline = root.get("is_online")?.asBoolean ?: false
        mainHandler.post { listener.onPresence(userId, isOnline) }
    }
}
