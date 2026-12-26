package com.dictatoreg.teleconnect.player.stream

import com.dictatoreg.teleconnect.telegram.TelegramUserSession
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/** Loopback-only HTTP byte-range bridge. Telegram access is preflighted before VLC opens. */
class TelegramLocalMediaServer(
    private val session: TelegramUserSession,
    private val chatId: Long,
    private val messageId: Long,
    private val onError: (Throwable) -> Unit = {}
) : AutoCloseable {
    private val closed = AtomicBoolean(false)
    private val workers = Executors.newCachedThreadPool()
    @Volatile private var preparedMedia: TelegramUserSession.RemoteMedia? = null
    private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    private val acceptThread = Thread({ acceptLoop() }, "telegram-local-media").apply {
        isDaemon = true
        start()
    }

    val playbackUrl: String = "http://127.0.0.1:${server.localPort}/media"

    suspend fun prepare() = withContext(Dispatchers.IO) {
        check(!closed.get()) { "خادم تشغيل الحلقة مغلق." }
        val remote = session.resolveApprovedMessage(chatId, messageId)
        val source = session.openApprovedMediaByteSource(remote)
        try {
            val size = source.size()
            check(size > 0L) { "تيليجرام لم يُرجع حجمًا صالحًا للفيديو." }
            val probe = source.read(0L, minOf(64L * 1024L, size).toInt())
            check(probe.isNotEmpty()) { "تعذر قراءة بداية الفيديو من تيليجرام." }
            val mimeType = remote.mimeType?.lowercase()?.takeIf { it.startsWith("video/") }
                ?: when (remote.fileName?.substringAfterLast('.', "")?.lowercase()) {
                    "mp4", "m4v" -> "video/mp4"
                    "mkv" -> "video/x-matroska"
                    "webm" -> "video/webm"
                    "mov" -> "video/quicktime"
                    "avi" -> "video/x-msvideo"
                    "mpeg", "mpg" -> "video/mpeg"
                    "ts" -> "video/mp2t"
                    "3gp" -> "video/3gpp"
                    else -> null
                }
            check(mimeType != null) { "الملف ليس فيديو مدعومًا للتشغيل المباشر." }
            preparedMedia = remote.copy(sizeBytes = size, mimeType = mimeType)
        } finally {
            source.close()
        }
    }

    private fun acceptLoop() {
        while (!closed.get()) {
            try {
                val socket = server.accept()
                workers.execute { handle(socket) }
            } catch (_: Exception) {
                if (!closed.get()) continue
            }
        }
    }

    private fun handle(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 90_000
            val input = BufferedInputStream(client.getInputStream())
            val output = BufferedOutputStream(client.getOutputStream())
            var responseHeadersSent = false
            try {
                val requestLine = input.readAsciiLine() ?: return
                val parts = requestLine.split(' ')
                if (parts.size < 2 || (parts[0] != "GET" && parts[0] != "HEAD")) {
                    respond(output, 405, "Method Not Allowed", "Allow: GET, HEAD\r\n")
                    return
                }
                val headers = linkedMapOf<String, String>()
                while (true) {
                    val line = input.readAsciiLine() ?: break
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) headers[line.substring(0, colon).trim().lowercase()] =
                        line.substring(colon + 1).trim()
                }
                val remote = preparedMedia ?: error("لم يتم تجهيز ملف تيليجرام قبل تشغيل الفيديو.")
                val source = session.openApprovedMediaByteSource(remote)
                try {
                    val size = runBlocking { source.size() }
                    check(size > 0L) { "حجم الفيديو غير صالح." }
                    val range = try {
                        parseRange(headers["range"], size)
                    } catch (_: IllegalArgumentException) {
                        respond(output, 416, "Range Not Satisfiable", "Content-Range: bytes */$size\r\n")
                        return
                    }
                    val start = range?.first ?: 0L
                    val end = range?.last ?: (size - 1L)
                    val length = (end - start + 1L).coerceAtLeast(0L)
                    val status = if (range == null) 200 else 206
                    val reason = if (status == 206) "Partial Content" else "OK"
                    val contentType = remote.mimeType?.replace(Regex("[\\r\\n]"), "")
                        ?.takeIf { it.length <= 120 && it.contains('/') } ?: "application/octet-stream"
                    output.write("HTTP/1.1 $status $reason\r\n".toByteArray())
                    output.write("Accept-Ranges: bytes\r\n".toByteArray())
                    output.write("Content-Type: $contentType\r\n".toByteArray())
                    output.write("Content-Length: $length\r\n".toByteArray())
                    output.write("Cache-Control: no-store\r\n".toByteArray())
                    if (range != null) output.write("Content-Range: bytes $start-$end/$size\r\n".toByteArray())
                    output.write("Connection: close\r\n\r\n".toByteArray())
                    output.flush()
                    responseHeadersSent = true
                    if (parts[0] == "HEAD") return
                    var position = start
                    while (position <= end && !closed.get()) {
                        val count = minOf(128L * 1024L, end - position + 1L).toInt()
                        val bytes = runBlocking { source.read(position, count) }
                        if (bytes.isEmpty()) error("انقطع تدفق بيانات الفيديو من تيليجرام.")
                        output.write(bytes)
                        output.flush()
                        position += bytes.size
                    }
                } finally {
                    source.close()
                }
            } catch (error: Throwable) {
                runCatching { onError(error) }
                if (!responseHeadersSent) runCatching { respond(output, 502, "Bad Gateway", "") }
            }
        }
    }

    private fun parseRange(value: String?, size: Long): LongRange? {
        if (value.isNullOrBlank()) return null
        require(size > 0L) { "Media size is unavailable" }
        require(value.startsWith("bytes=") && !value.contains(',')) { "Unsupported byte range" }
        val pair = value.removePrefix("bytes=").split('-', limit = 2)
        require(pair.size == 2)
        val start: Long
        val end: Long
        if (pair[0].isBlank()) {
            val suffix = pair[1].toLongOrNull() ?: throw IllegalArgumentException("Invalid suffix range")
            require(suffix > 0)
            start = (size - suffix).coerceAtLeast(0L)
            end = size - 1L
        } else {
            start = pair[0].toLongOrNull() ?: throw IllegalArgumentException("Invalid range start")
            end = if (pair[1].isBlank()) size - 1L else pair[1].toLongOrNull() ?: throw IllegalArgumentException("Invalid range end")
        }
        require(start >= 0L && start < size && end >= start)
        return start..minOf(end, size - 1L)
    }

    private fun respond(output: BufferedOutputStream, code: Int, reason: String, extra: String) {
        output.write("HTTP/1.1 $code $reason\r\n${extra}Content-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
        output.flush()
    }

    private fun BufferedInputStream.readAsciiLine(): String? {
        val bytes = ArrayList<Byte>(128)
        while (bytes.size < 8192) {
            val value = read()
            if (value < 0) return if (bytes.isEmpty()) null else bytes.toByteArray().toString(Charsets.US_ASCII)
            if (value == 10) break
            if (value != 13) bytes.add(value.toByte())
        }
        return bytes.toByteArray().toString(Charsets.US_ASCII)
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { server.close() }
        workers.shutdownNow()
        acceptThread.interrupt()
    }
}
