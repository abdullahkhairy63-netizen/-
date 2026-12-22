package com.dictatoreg.teleconnect.catalog

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.dictatoreg.teleconnect.player.PlayerActivity
import com.dictatoreg.teleconnect.telegram.TelegramAccountLoginActivity
import com.dictatoreg.teleconnect.telegram.TelegramSessionProvider
import com.dictatoreg.teleconnect.telegram.TelegramUserSession

private val DetailInk = Color(0xFFF5F3EE)
private val DetailPanel = Color(0xFF17233A)
private val DetailMuted = Color(0xFF73757A)
private val DetailBlue = Color(0xFF263F73)
private val DetailGold = Color(0xFFA17C43)

/**
 * Full-screen episode detail. Qualities are supplied by the catalog/API layer;
 * no quality is fabricated locally. The player receives exactly one selected URI.
 */
@Composable
fun ConanItemDetailDialog(
    item: ConanCatalogItem,
    qualities: List<EpisodeQuality>,
    qualityMessage: String? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val video = item.kind.lowercase() in setOf("episode", "movie", "special", "ova", "video")
    val mangaChapter = item.kind.equals("manga_chapter", ignoreCase = true)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = DetailInk) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss) { Text("رجوع", color = DetailBlue, fontWeight = FontWeight.Bold) }
                    Spacer(Modifier.weight(1f))
                    Text("المتحري الصغير  /  عالم كونان", color = DetailGold, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                }
                if (item.imageUrl.isNotBlank()) {
                    AsyncImage(
                        model = item.imageUrl,
                        contentDescription = item.title,
                        modifier = Modifier.fillMaxWidth().height(250.dp),
                        contentScale = ContentScale.Crop
                    )
                }
                Text(item.title, color = Color(0xFF17191D), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
                if (item.subtitle.isNotBlank()) Text(item.subtitle, color = DetailBlue, fontWeight = FontWeight.SemiBold)
                if (item.kind.equals("news", ignoreCase = true)) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = Color(0xFFECE8DF),
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                "خبر من قناة تيليجرام",
                                color = DetailGold,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                item.description.ifBlank { "لا يوجد نص مرفق بهذا الخبر." },
                                color = Color(0xFF24262B),
                                style = MaterialTheme.typography.bodyLarge,
                                lineHeight = MaterialTheme.typography.bodyLarge.lineHeight * 1.35f
                            )
                        }
                    }
                } else {
                    Text(
                        item.description.ifBlank { "لا توجد تفاصيل إضافية لهذا العنصر حاليًا." },
                        color = DetailMuted,
                        style = MaterialTheme.typography.bodyMedium,
                        lineHeight = MaterialTheme.typography.bodyMedium.lineHeight
                    )
                }
                if (mangaChapter) {
                    val pdf = qualities.firstOrNull { it.label.equals("PDF", ignoreCase = true) && it.isPlayable }
                    Surface(
                        Modifier.fillMaxWidth(),
                        color = DetailPanel,
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("قارئ المانجا", color = Color.White, fontWeight = FontWeight.Bold)
                            Text(
                                if (pdf != null) "الفصل جاهز للقراءة داخل التطبيق."
                                else qualityMessage ?: "ملف PDF المعتمد للفصل لم يصبح جاهزًا بعد.",
                                color = Color(0xFFD5D9E2),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Button(
                                onClick = {
                                    val chatId = pdf?.telegramChatId ?: return@Button
                                    val messageId = pdf.telegramMessageId ?: return@Button
                                    if (TelegramSessionProvider.get(context).status.state != TelegramUserSession.AuthState.READY) {
                                        context.startActivity(Intent(context, TelegramAccountLoginActivity::class.java))
                                    } else {
                                        context.startActivity(
                                            Intent(context, MangaReaderActivity::class.java)
                                                .putExtra(MangaReaderActivity.EXTRA_CHAT_ID, chatId)
                                                .putExtra(MangaReaderActivity.EXTRA_MESSAGE_ID, messageId)
                                                .putExtra(MangaReaderActivity.EXTRA_TITLE, item.title)
                                        )
                                    }
                                },
                                enabled = pdf != null,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("اقرأ الفصل") }
                        }
                    }
                }
                if (video) {
                    Surface(Modifier.fillMaxWidth(), color = DetailPanel, shape = androidx.compose.foundation.shape.RoundedCornerShape(4.dp)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (item.playbackRoute == "legacy_bot") {
                                if (!item.legacyBotLink.isNullOrBlank()) {
                                    Button(
                                        onClick = {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.legacyBotLink)))
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text("فتح الحلقة في بوت تيليجرام") }
                                } else {
                                    Text("رابط الحلقة القديمة لم يضفه المشرف بعد.", color = Color(0xFFD5D9E2))
                                }
                            } else {
                                if (!item.externalPlaybackUrl.isNullOrBlank()) {
                                    Button(
                                        onClick = {
                                            context.startActivity(
                                                Intent(context, PlayerActivity::class.java)
                                                    .putExtra(PlayerActivity.EXTRA_MEDIA_URI, item.externalPlaybackUrl)
                                            )
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text("تشغيل المصدر الخارجي داخل التطبيق") }
                                }
                                if (qualities.isNotEmpty() || item.externalPlaybackUrl.isNullOrBlank()) {
                                    EpisodeQualitySelector(
                                    qualities = qualities,
                                onPlay = { quality ->
                                    val chatId = quality.telegramChatId
                                    val messageId = quality.telegramMessageId
                                    if (chatId != null && messageId != null) {
                                        val session = TelegramSessionProvider.get(context)
                                        if (session.status.state != TelegramUserSession.AuthState.READY) {
                                            context.startActivity(Intent(context, TelegramAccountLoginActivity::class.java))
                                            return@EpisodeQualitySelector
                                        }
                                        context.startActivity(
                                            Intent(context, PlayerActivity::class.java)
                                                .putExtra(PlayerActivity.EXTRA_TELEGRAM_CHAT_ID, chatId)
                                                .putExtra(PlayerActivity.EXTRA_TELEGRAM_MESSAGE_ID, messageId)
                                                .putExtra(PlayerActivity.EXTRA_MEDIA_TITLE, item.title + " — " + quality.label)
                                        )
                                    } else {
                                        val uri = quality.playbackUri ?: return@EpisodeQualitySelector
                                        context.startActivity(
                                            Intent(context, PlayerActivity::class.java)
                                                .putExtra(PlayerActivity.EXTRA_MEDIA_URI, uri)
                                        )
                                    }
                                    }
                                    )
                                    qualityMessage?.let { Text(it, color = Color(0xFFD5D9E2), style = MaterialTheme.typography.bodySmall) }
                                }
                            }
                        }
                    }
                }
                Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth(), shape = androidx.compose.foundation.shape.RoundedCornerShape(3.dp)) { Text("إغلاق التفاصيل") }
            }
        }
    }
}
