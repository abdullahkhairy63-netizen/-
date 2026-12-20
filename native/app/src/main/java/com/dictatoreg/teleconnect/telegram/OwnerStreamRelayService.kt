package com.dictatoreg.teleconnect.telegram

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import com.dictatoreg.teleconnect.player.stream.MediaByteSource
import java.nio.ByteBuffer
import java.util.UUID
import java.util.LinkedHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Keeps one authenticated owner-only WebSocket to Cloudflare.
 * Cloudflare forwards viewer byte-range requests; TDLib remains on this device.
 */
class OwnerStreamRelayService : Service() {
    private val credentials by lazy { TelegramCredentialsStore(this) }
    private val session by lazy { TelegramSessionProvider.get(this) }
    private val readMutex = Mutex()
    private data class CachedSource(val source: MediaByteSource, var lastAccessMs: Long)
    private val mediaSources = LinkedHashMap<Pair<Long, Long>, CachedSource>(8, 0.75f, true)
    private var serviceScope: CoroutineScope? = null
    private var socket: WebSocket? = null
    private var client: OkHttpClient? = null
    private var reconnectJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, notification("جارٍ تجهيز اتصال مكتبة تيليجرام"))
        serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        client = OkHttpClient.Builder()
            .pingInterval(20, TimeUnit.SECONDS)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()
        serviceScope?.launch {
            while (isActive) {
                delay(60_000)
                readMutex.withLock { evictIdleSources() }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (reconnectJob?.isActive != true) {
            reconnectJob = serviceScope?.launch { connectLoop() }
        }
        return START_STICKY
    }

    private suspend fun connectLoop() {
        val saved = credentials.loadRelayCredentials()
        if (saved == null) {
            stopSelf()
            return
        }
        if (session.status.state != TelegramOwnerSession.AuthState.READY) {
            session.startSavedSession()
            var attempts = 0
            while (attempts < 180 && session.status.state != TelegramOwnerSession.AuthState.READY) {
                delay(1_000)
                attempts++
            }
        }
        if (session.status.state != TelegramOwnerSession.AuthState.READY) {
            updateNotification("افتح إعدادات المالك وأكمل اتصال تيليجرام")
            stopSelf()
            return
        }

        val wsUrl = saved.workerUrl
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://") + "/v1/owner/stream-relay"

        while (serviceScope?.isActive == true) {
            val ended = CompletableDeferred<Unit>()
            val request = Request.Builder()
                .url(wsUrl)
                .header("Authorization", "Bearer " + saved.ownerBearerToken)
                .build()
            socket = client?.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    updateNotification("مكتبة تيليجرام متصلة وجاهزة لخدمة المشاهدين")
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val packet = runCatching { JSONObject(text) }.getOrNull() ?: return
                    if (packet.optString("type") == "read") {
                        serviceScope?.launch { handleRead(webSocket, packet) }
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    ended.complete(Unit)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    updateNotification("انقطع الاتصال؛ ستتم إعادة المحاولة تلقائيًا")
                    ended.complete(Unit)
                }
            })
            ended.await()
            socket = null
            if (serviceScope?.isActive == true) delay(3_000)
        }
    }

    private suspend fun handleRead(webSocket: WebSocket, packet: JSONObject) {
        val requestId = packet.optString("request_id")
        try {
            require(requestId.isNotBlank())
            val chatId = packet.getString("chat_id").toLong()
            val messageId = packet.getString("message_id").toLong()
            val offset = packet.getLong("offset")
            val length = packet.getInt("length")
            require(offset >= 0L && length in 1..(256 * 1024))

            val bytes = readMutex.withLock {
                val key = chatId to messageId
                var cached = mediaSources[key]
                if (cached == null) {
                    val remote = session.resolveApprovedMessage(chatId, messageId)
                    cached = CachedSource(session.openApprovedMediaByteSource(remote), System.currentTimeMillis())
                    mediaSources[key] = cached
                    evictExcessSources()
                }
                try {
                    val data = cached.source.read(offset, length)
                    check(data.size == length) { "TDLib returned an incomplete byte range" }
                    cached.lastAccessMs = System.currentTimeMillis()
                    data
                } catch (firstError: Throwable) {
                    mediaSources.remove(key)?.source?.close()
                    val refreshed = session.resolveApprovedMessage(chatId, messageId)
                    val replacement = CachedSource(
                        session.openApprovedMediaByteSource(refreshed),
                        System.currentTimeMillis()
                    )
                    mediaSources[key] = replacement
                    evictExcessSources()
                    val data = replacement.source.read(offset, length)
                    check(data.size == length) { "TDLib returned an incomplete byte range" }
                    replacement.lastAccessMs = System.currentTimeMillis()
                    data
                }
            }
            val uuid = UUID.fromString(requestId)
            val frame = ByteBuffer.allocate(16 + bytes.size)
                .putLong(uuid.mostSignificantBits)
                .putLong(uuid.leastSignificantBits)
                .put(bytes)
                .array()
            check(webSocket.send(ByteString.of(*frame))) { "WebSocket rejected media chunk" }
        } catch (error: Throwable) {
            val message = JSONObject()
                .put("type", "error")
                .put("request_id", requestId)
                .put("code", "owner_read_failed")
            webSocket.send(message.toString())
        }
    }

    private fun evictExcessSources() {
        while (mediaSources.size > MAX_CACHED_MEDIA_SOURCES) {
            val eldestKey = mediaSources.entries.firstOrNull()?.key ?: return
            mediaSources.remove(eldestKey)?.source?.close()
        }
    }

    private fun evictIdleSources() {
        val cutoff = System.currentTimeMillis() - SOURCE_IDLE_TTL_MS
        val expired = mediaSources.filterValues { it.lastAccessMs < cutoff }.keys.toList()
        expired.forEach { key -> mediaSources.remove(key)?.source?.close() }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "خدمة مكتبة تيليجرام",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun notification(message: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("كونان المتحري الصغير")
            .setContentText(message)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, notification(message))
    }

    override fun onDestroy() {
        reconnectJob?.cancel()
        socket?.close(1000, "service_stopped")
        serviceScope?.cancel()
        mediaSources.values.forEach { it.source.close() }
        mediaSources.clear()
        client?.dispatcher?.executorService?.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.dictatoreg.teleconnect.STREAM_RELAY_START"
        const val ACTION_STOP = "com.dictatoreg.teleconnect.STREAM_RELAY_STOP"
        private const val CHANNEL_ID = "telegram_stream_relay"
        private const val NOTIFICATION_ID = 7402
        private const val MAX_CACHED_MEDIA_SOURCES = 4
        private const val SOURCE_IDLE_TTL_MS = 3 * 60 * 1000L
    }
}
