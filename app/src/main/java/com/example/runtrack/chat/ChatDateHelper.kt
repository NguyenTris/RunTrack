package com.example.runtrack.chat

import com.example.runtrack.network.model.chat.ChatMessageDto
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object ChatDateHelper {

    private val vnTimeZone: TimeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")

    fun fromDto(dto: ChatMessageDto, currentUserId: Int = 0): ChatMessage {
        val isMine = dto.isFromMe || (currentUserId != 0 && dto.senderId == currentUserId)
        return ChatMessage(
            id = dto.id,
            text = dto.content,
            time = dto.time,
            isFromMe = isMine,
            senderAvatarUrl = dto.senderAvatarUrl,
            createdAt = dto.createdAt,
            isRead = dto.isRead
        )
    }

    fun attachDateHeaders(messages: List<ChatMessage>): List<ChatMessage> {
        var lastDayKey: String? = null
        return messages.map { msg ->
            val date = parseIsoTimestamp(msg.createdAt)
            if (date == null) {
                msg.copy(dateHeader = null)
            } else {
                val dayKey = formatDayKey(date)
                val header = if (dayKey != lastDayKey) {
                    lastDayKey = dayKey
                    formatDateLabel(date)
                } else {
                    null
                }
                msg.copy(dateHeader = header)
            }
        }
    }

    fun formatDateLabel(date: Date): String {
        val msgCal = Calendar.getInstance(vnTimeZone).apply { time = date }
        val todayCal = Calendar.getInstance(vnTimeZone)
        val yesterdayCal = Calendar.getInstance(vnTimeZone).apply { add(Calendar.DAY_OF_YEAR, -1) }

        return when {
            isSameDay(msgCal, todayCal) -> "Hôm nay"
            isSameDay(msgCal, yesterdayCal) -> "Hôm qua"
            else -> SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).apply {
                timeZone = vnTimeZone
            }.format(date)
        }
    }

    private fun formatDayKey(date: Date): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        sdf.timeZone = vnTimeZone
        return sdf.format(date)
    }

    private fun isSameDay(a: Calendar, b: Calendar): Boolean {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    }

    private fun parseIsoTimestamp(raw: String?): Date? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim().replace(Regex("\\.\\d+"), "")
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd HH:mm:ss"
        )
        for (pattern in patterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US)
                if (!pattern.contains("XXX")) {
                    sdf.timeZone = TimeZone.getTimeZone("UTC")
                }
                return sdf.parse(cleaned)
            } catch (_: Exception) {
            }
        }
        return null
    }
}
