package com.dictatoreg.teleconnect.catalog

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * A quality is selectable only after bot approval and publication. Telegram message coordinates are resolved by the viewer's own TDLib session.
 * [playbackUri] must be a Worker-issued public byte-range URL or app-local content URI,
 * never a Telegram bot token, session credential or raw Telegram file path.
 */
data class EpisodeQuality(
    val id: String,
    val label: String,
    val height: Int,
    val fileSizeBytes: Long?,
    val playbackUri: String?,
    val isApproved: Boolean,
    val isReady: Boolean,
    val telegramChatId: Long? = null,
    val telegramMessageId: Long? = null
) {
    val isPlayable: Boolean
        get() = isApproved && isReady && (
            (telegramChatId != null && telegramChatId != 0L && telegramMessageId != null && telegramMessageId > 0L) ||
                !playbackUri.isNullOrBlank()
        )
}

@Composable
fun EpisodeQualitySelector(
    qualities: List<EpisodeQuality>,
    onPlay: (EpisodeQuality) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "اختار جودة المشاهدة",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
        if (qualities.isEmpty()) {
            Text(
                text = "لا توجد جودات متاحة لهذه الحلقة حاليًا.",
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFF9EA3AE)
            )
        } else {
            qualities.sortedBy { it.height }.forEach { quality ->
                val playable = quality.isPlayable
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (playable) Modifier.clickable { onPlay(quality) }
                            else Modifier
                        ),
                    shape = RoundedCornerShape(14.dp),
                    color = if (playable) Color(0xFF191C23) else Color(0xFF111318)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = quality.label,
                                color = if (playable) Color.White else Color(0xFF858B98),
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = quality.fileSizeBytes?.let(::formatFileSize)
                                    ?: if (quality.isApproved) "الحجم غير محدد" else "بانتظار الاعتماد",
                                color = Color(0xFF9EA3AE),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Text(
                            text = when {
                                playable && quality.telegramChatId != null -> "تشغيل من تيليجرام"
                                playable -> "تشغيل"
                                !quality.isApproved -> "غير معتمدة"
                                !quality.isReady -> "قيد التجهيز"
                                quality.playbackUri.isNullOrBlank() -> "البث العام غير جاهز"
                                else -> "غير متاحة"
                            },
                            color = if (playable) Color(0xFFFF6478) else Color(0xFF858B98),
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "الحجم غير معروف"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) {
        "%.2f GB".format(mb / 1024.0)
    } else {
        "%.0f MB".format(mb)
    }
}
