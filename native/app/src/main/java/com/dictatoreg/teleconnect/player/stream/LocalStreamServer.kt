// Adapted from Mahmud0808/TeleDrive's LocalStreamServer.kt (Apache-2.0); modified for this app's TDLib byte source.
package com.dictatoreg.teleconnect.player.stream

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * TeleDrive-style loopback HTTP bridge. External players can request byte ranges
 * directly from the viewer's Telegram TDLib session without downloading the whole file.
 */
class LocalStreamServer : AutoCloseable {
    private class Entry(
        val source: MediaByteSource,
        val mimeType: String
    ) {
        val lock = Mutex()
        @Volatile var closed = false
        fun close() {
            if (closed) return
            closed = true
            runCatching { source.close() }
        }
    }

    private data class Request(val method: String, val path: String, val range: String?)

    private val streams = ConcurrentHashMap<String, Entry>()
    private val executor = Executors.newCachedThreadPool { task ->
        Thread(task, "conan-local-stream").apply { isDaemon = true }
    }
    @Volatile private var server: ServerSocket? = null

    @Synchronized
    fun serve(fileName: String, mimeType: String, source: MediaByteSource): String {
        val socket = server ?: ServerSocket(0, 16, InetAddress.getByName(LOOPBACK)).also {
            server = it
            executor.execute { acceptLoop(it) }
        }
        val token = UUID.randomUUID().toString().replace("-", "")
        streams[token] = Entry(source, mimeType.ifBlank { "application/octet-stream" })
        val encodedName = URLEncoder.encode(fileName, StandardCharsets.UTF_8.name()).replace("+", "%20")
        return "http://$LOOPBACK:${socket.localPort}/$token/$encodedName"
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (!socket.isClosed) {
            val client = runCatching { socket.accept() }.getOrNull() ?: break
            executor.execute { handle(client) }
        }
    }

    private fun handle(client: Socket) {
        try {
            client.use { socket ->
                socket.soTimeout = READ_TIMEOUT_MS
                val input = BufferedInputStream(socket.getInputStream())
                val output = BufferedOutputStream(socket.getOutputStream())
                val request = readRequest(input) ?: return
                if (request.method != "GET" && request.method != "HEAD") {
                    writeHead(output, "405 Method Not Allowed", listOf("Content-Length" to "0"))
                    return
                }
                val token = request.path.trimStart('/').substringBefore('/').substringBefore('?')
                val entry = streams[token]
                if (entry == null || entry.closed) {
                    writeHead(output, "404 Not Found", listOf("Content-Length" to "0"))
                    return
                }
                val size = runBlocking { entry.lock.withLock { entry.source.size() } }
                val range = request.range?.let { parseRange(it, size) }
                if (request.range != null && range == null) {
                    writeHead(output, "416 Range Not Satisfiable", listOf(
                        "Content-Range" to "bytes */$size",
                        "Content-Length" to "0"
                    ))
                    return
                }
                val start = range?.first ?: 0L
                val end = range?.last ?: (size - 1L)
                val contentLength = (end - start + 1L).coerceAtLeast(0L)
                val headers = buildList {
                    add("Content-Type" to entry.mimeType)
                    add("Accept-Ranges" to "bytes")
                    add("Content-Length" to contentLength.toString())
                    add("Cache-Control" to "no-store")
                    if (range != null) add("Content-Range" to "bytes $start-$end/$size")
                }
                writeHead(output, if (range == null) "200 OK" else "206 Partial Content", headers)
                if (request.method == "HEAD" || contentLength == 0L) return

                var position = start
                while (position <= end && !entry.closed) {
                    val count = minOf(CHUNK.toLong(), end - position + 1L).toInt()
                    val bytes = runBlocking {
                        entry.lock.withLock { entry.source.read(position, count) }
                    }
                    if (bytes.isEmpty()) break
                    output.write(bytes)
                    position += bytes.size
                }
                output.flush()
            }
        } catch (_: Exception) {
            // A player may close a range connection after seeking or switching quality.
        }
    }

    private fun readRequest(input: BufferedInputStream): Request? {
        val line = readLine(input) ?: return null
        val parts = line.split(" ", limit = 3)
        if (parts.size < 2) return null
        var range: String? = null
        while (true) {
            val header = readLine(input) ?: break
            if (header.isEmpty()) break
            val colon = header.indexOf(':')
            if (colon > 0 && header.substring(0, colon).trim().equals("Range", ignoreCase = true)) {
                range = header.substring(colon + 1).trim()
            }
        }
        return Request(parts[0].uppercase(), parts[1], range)
    }

    private fun readLine(input: BufferedInputStream): String? {
        val bytes = ByteArrayOutputStream()
        while (true) {
            val next = input.read()
            if (next == -1) return if (bytes.size() == 0) null else bytes.toString("US-ASCII")
            if (next == '\n'.code) return bytes.toString("US-ASCII").trimEnd('\r')
            if (bytes.size() > MAX_LINE) return null
            bytes.write(next)
        }
    }

    private fun parseRange(header: String, size: Long): LongRange? {
        val spec = header.trim().takeIf { it.startsWith("bytes=") }
            ?.removePrefix("bytes=")?.substringBefore(',')?.trim() ?: return null
        if (size <= 0L) return null
        val dash = spec.indexOf('-')
        if (dash < 0) return null
        val first = spec.substring(0, dash)
        val last = spec.substring(dash + 1)
        if (first.isEmpty()) {
            val suffix = last.toLongOrNull()?.takeIf { it > 0L } ?: return null
            return (size - suffix).coerceAtLeast(0L)..(size - 1L)
        }
        val start = first.toLongOrNull()?.takeIf { it >= 0L && it < size } ?: return null
        val end = last.toLongOrNull()?.coerceAtMost(size - 1L) ?: (size - 1L)
        return if (end < start) null else start..end
    }

    private fun writeHead(output: BufferedOutputStream, status: String, headers: List<Pair<String, String>>) {
        val response = buildString {
            append("HTTP/1.1 ").append(status).append("\r\n")
            headers.forEach { (name, value) -> append(name).append(": ").append(value).append("\r\n") }
            append("Connection: close\r\n\r\n")
        }
        output.write(response.toByteArray(StandardCharsets.US_ASCII))
        output.flush()
    }

    @Synchronized
    override fun close() {
        runCatching { server?.close() }
        server = null
        streams.values.forEach { it.close() }
        streams.clear()
        executor.shutdownNow()
    }

    private companion object {
        const val LOOPBACK = "127.0.0.1"
        const val CHUNK = 256 * 1024
        const val MAX_LINE = 8 * 1024
        const val READ_TIMEOUT_MS = 90_000
    }
}
