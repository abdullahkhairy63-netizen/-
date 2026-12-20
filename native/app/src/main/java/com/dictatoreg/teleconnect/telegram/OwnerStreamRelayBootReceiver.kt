package com.dictatoreg.teleconnect.telegram

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/** Restores the owner's outbound relay after reboot when an encrypted relay ticket exists. */
class OwnerStreamRelayBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        if (TelegramCredentialsStore(context).loadRelayCredentials() == null) return
        val service = Intent(context, OwnerStreamRelayService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(service)
        } else {
            context.startService(service)
        }
    }
}
