package com.dictatoreg.teleconnect.telegram

/**
 * Converts the sequential message number stored by the Telegram Bot API webhook
 * into the channel-message identifier expected by TDLib.
 *
 * This conversion is for Bot API channel message IDs only; do not apply it to
 * identifiers already received from TDLib.
 */
internal object TelegramMessageIds {
    const val BOT_API_TO_TDLIB_MULTIPLIER = 1_048_576L
    private const val MAX_TDLIB_INT53 = 9_007_199_254_740_991L

    fun botApiToTdlib(botApiMessageId: Long): Long {
        require(botApiMessageId > 0L) { "Bot API message ID must be positive" }
        require(botApiMessageId <= MAX_TDLIB_INT53 / BOT_API_TO_TDLIB_MULTIPLIER) {
            "Bot API message ID exceeds TDLib's safe integer range"
        }
        return Math.multiplyExact(botApiMessageId, BOT_API_TO_TDLIB_MULTIPLIER)
    }
}
