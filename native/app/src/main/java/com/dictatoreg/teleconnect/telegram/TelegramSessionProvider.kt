package com.dictatoreg.teleconnect.telegram

import android.content.Context

object TelegramSessionProvider {
    @Volatile private var instance: TelegramOwnerSession? = null

    fun get(context: Context): TelegramOwnerSession =
        instance ?: synchronized(this) {
            instance ?: TelegramOwnerSession(context.applicationContext).also { instance = it }
        }
}
