package com.dictatoreg.teleconnect.telegram

import android.content.Context

object TelegramSessionProvider {
    @Volatile private var instance: TelegramUserSession? = null

    fun get(context: Context): TelegramUserSession =
        instance ?: synchronized(this) {
            instance ?: TelegramUserSession(context.applicationContext).also { instance = it }
        }
}
