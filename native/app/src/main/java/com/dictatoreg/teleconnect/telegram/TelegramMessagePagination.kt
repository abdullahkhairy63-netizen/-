package com.dictatoreg.teleconnect.telegram

internal class TelegramMessagePagination {
    private val visited = mutableSetOf<Long>()
    var fromMessageId: Long = 0L
        private set

    fun advance(nextFromMessageId: Long): Boolean {
        if (nextFromMessageId <= 0L || nextFromMessageId == fromMessageId) return false
        if (!visited.add(nextFromMessageId)) return false
        fromMessageId = nextFromMessageId
        return true
    }
}
