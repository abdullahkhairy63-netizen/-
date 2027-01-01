package com.dictatoreg.teleconnect.player.stream

/** Parses a single RFC 7233 byte range against a known resource size. */
internal object HttpByteRangeParser {
    fun parse(header: String, size: Long): LongRange? {
        if (size <= 0L) return null
        val spec = header.trim().takeIf { it.startsWith("bytes=", ignoreCase = true) }
            ?.substringAfter('=')?.trim()
            ?.takeIf { it.isNotEmpty() && !it.contains(',') } ?: return null
        val dash = spec.indexOf('-')
        if (dash < 0 || spec.indexOf('-', dash + 1) >= 0) return null

        val first = spec.substring(0, dash).trim()
        val last = spec.substring(dash + 1).trim()
        if (first.isEmpty()) {
            val suffixLength = last.toLongOrNull()?.takeIf { it > 0L } ?: return null
            val start = (size - suffixLength).coerceAtLeast(0L)
            return start..(size - 1L)
        }

        val start = first.toLongOrNull()?.takeIf { it >= 0L && it < size } ?: return null
        val end = if (last.isEmpty()) size - 1L
            else last.toLongOrNull()?.coerceAtMost(size - 1L) ?: return null
        return if (end < start) null else start..end
    }
}
