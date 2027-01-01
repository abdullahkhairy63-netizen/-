package com.dictatoreg.teleconnect.catalog

import android.content.Intent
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import java.io.File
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

private val DetailInk = Color(0xFF080D18)
private val DetailPanel = Color(0xFF111A2A)
private val DetailMuted = Color(0xFF9BA8BC)
private val DetailBlue = Color(0xFF3478F6)
private val DetailGold = Color(0xFFE34B55)

/**
 * Full-screen episode detail. Qualities are supplied by the catalog/API layer;
 * no quality is fabricated locally. The player receives exactly one selected URI.
 */
@Composable
fun ConanItemDetailDialog(
    item: ConanCatalogItem,
    qualities: List<EpisodeQuality>,
    qualityMessage: String? = null,
    mangaMedia: List<PublicCatalogClient.MangaMediaAsset> = emptyList(),
    mangaMessage: String? = null,
    mangaLoading: Boolean = false,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var chosenAnswer by remember(item.id) { mutableStateOf<Int?>(null) }
    val telegramSession = remember { TelegramSessionProvider.get(context) }
    val newsFiles = remember(item.id) { mutableStateMapOf<String, File>() }
    val newsLoading = remember(item.id) { mutableStateMapOf<String, Boolean>() }
    val newsErrors = remember(item.id) { mutableStateMapOf<String, String>() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(item.id, telegramSession.status.state) {
        if (item.kind == "news" && telegramSession.status.state == TelegramUserSession.AuthState.READY) {
            item.newsMedia.filter { it.mediaKind == "image" }.forEach { asset ->
                if (newsFiles[asset.id] == null && newsLoading[asset.id] != true) {
                    newsLoading[asset.id] = true
                    runCatching {
                        val remote = telegramSession.resolveApprovedMessage(asset.telegramChatId, asset.telegramMessageId)
                        telegramSession.downloadApprovedMedia(remote)
                    }.onSuccess { newsFiles[asset.id] = it }
                     .onFailure { newsErrors[asset.id] = it.message ?: "تعذر تحميل الصورة من تيليجرام." }
                    newsLoading[asset.id] = false
                }
            }
        }
    }
    val video = item.kind.lowercase() in setOf("episode", "movie", "special", "ova", "ona", "video")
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
                    Text("تفاصيل المحتوى  /  DETECTIVE CONAN", color = DetailGold, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                }
                if (item.imageUrl.isNotBlank()) {
                    AsyncImage(
                        model = item.imageUrl,
                        contentDescription = item.title,
                        modifier = Modifier.fillMaxWidth().height(250.dp),
                        contentScale = ContentScale.Crop
                    )
                }
                Text(item.title, color = Color(0xFFF4F7FC), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
                if (item.subtitle.isNotBlank()) Text(item.subtitle, color = DetailBlue, fontWeight = FontWeight.SemiBold)
                Text(item.description.ifBlank { "لا توجد تفاصيل إضافية لهذا العنصر حاليًا." }, color = DetailMuted, style = MaterialTheme.typography.bodyMedium, lineHeight = MaterialTheme.typography.bodyMedium.lineHeight)
                if (item.kind == "news" && item.newsMedia.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("مرفقات الخبر", color = Color(0xFFF4F7FC), fontWeight = FontWeight.Bold)
                        item.newsMedia.forEachIndexed { index, asset ->
                            Column(
                                Modifier.fillMaxWidth()
                                    .background(DetailPanel, androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                when (asset.mediaKind) {
                                    "image" -> {
                                        val file = newsFiles[asset.id]
                                        if (file != null && file.isFile) {
                                            AsyncImage(
                                                model = file,
                                                contentDescription = asset.caption ?: item.title,
                                                modifier = Modifier.fillMaxWidth().height(230.dp),
                                                contentScale = ContentScale.Fit
                                            )
                                        } else {
                                            Button(
                                                onClick = {
                                                    if (telegramSession.status.state != TelegramUserSession.AuthState.READY) {
                                                        context.startActivity(Intent(context, TelegramAccountLoginActivity::class.java))
                                                    } else {
                                                        scope.launch {
                                                            newsLoading[asset.id] = true
                                                            runCatching {
                                                                val remote = telegramSession.resolveApprovedMessage(asset.telegramChatId, asset.telegramMessageId)
                                                                telegramSession.downloadApprovedMedia(remote)
                                                            }.onSuccess { newsFiles[asset.id] = it }
                                                             .onFailure { newsErrors[asset.id] = it.message ?: "تعذر تحميل الصورة من تيليجرام." }
                                                            newsLoading[asset.id] = false
                                                        }
                                                    }
                                                },
                                                enabled = newsLoading[asset.id] != true,
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(if (newsLoading[asset.id] == true) "جارٍ تحميل الصورة…" else "تحميل الصورة ${index + 1}")
                                            }
                                            newsErrors[asset.id]?.let { Text(it, color = Color(0xFFFF9B9B)) }
                                        }
                                    }
                                    "video", "animation" -> Button(
                                        onClick = {
                                            if (telegramSession.status.state != TelegramUserSession.AuthState.READY) {
                                                context.startActivity(Intent(context, TelegramAccountLoginActivity::class.java))
                                            } else {
                                                context.startActivity(
                                                    Intent(context, PlayerActivity::class.java)
                                                        .putExtra(PlayerActivity.EXTRA_TELEGRAM_CHAT_ID, asset.telegramChatId)
                                                        .putExtra(PlayerActivity.EXTRA_TELEGRAM_MESSAGE_ID, asset.telegramMessageId)
                                                        .putExtra(PlayerActivity.EXTRA_MEDIA_TITLE, item.title)
                                                        .putExtra(PlayerActivity.EXTRA_CATALOG_ITEM_ID, item.id)
                                                )
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text(if (asset.mediaKind == "animation") "تشغيل الحركة" else "تشغيل الفيديو") }
                                    else -> Text(
                                        "مرفق: " + (asset.fileName ?: asset.mimeType ?: asset.mediaKind),
                                        color = DetailMuted,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                asset.caption?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, color = DetailMuted, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
                if (item.kind == "trivia" && item.quizOptions.size == 4 && item.correctOption != null && item.correctOption in 0..3) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("اختر الإجابة الصحيحة", color = Color(0xFFF4F7FC), fontWeight = FontWeight.Bold)
                        item.quizOptions.forEachIndexed { index, option ->
                            val answered = chosenAnswer != null
                            val isCorrect = index == item.correctOption
                            val optionColor = when { answered && isCorrect -> Color(0xFF176B4A); answered && chosenAnswer == index -> DetailGold; else -> DetailPanel }
                            Surface(modifier = Modifier.fillMaxWidth(), color = optionColor, shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp), onClick = { if (!answered) chosenAnswer = index }) {
                                Text((index + 1).toString() + ". " + option, modifier = Modifier.padding(14.dp), color = Color(0xFFF4F7FC), fontWeight = FontWeight.SemiBold)
                            }
                        }
                        chosenAnswer?.let { answer ->
                            val correct = item.correctOption ?: 0
                            Text(if (answer == correct) "إجابة صحيحة! أحسنت." else "إجابة غير صحيحة. الإجابة الصحيحة: " + item.quizOptions[correct], color = if (answer == correct) Color(0xFF66D6A2) else Color(0xFFFF9B9B), fontWeight = FontWeight.Bold)
                            if (item.description.isNotBlank()) Text(item.description, color = DetailMuted)
                        }
                    }
                }
                if (video) {
                    Surface(Modifier.fillMaxWidth(), color = DetailPanel, shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                        val fallbacks = qualities
                                            .filter { it.isPlayable && it.telegramChatId != null && it.telegramMessageId != null && it.id != quality.id }
                                            .sortedWith(
                                                compareBy<EpisodeQuality> { if (it.height < quality.height) 0 else 1 }
                                                    .thenBy { if (it.height < quality.height) -it.height else it.height }
                                            )
                                        context.startActivity(
                                            Intent(context, PlayerActivity::class.java)
                                                .putExtra(PlayerActivity.EXTRA_TELEGRAM_CHAT_ID, chatId)
                                                .putExtra(PlayerActivity.EXTRA_TELEGRAM_MESSAGE_ID, messageId)
                                                .putExtra(PlayerActivity.EXTRA_MEDIA_TITLE, item.title + " — " + quality.label)
                                                .putExtra(PlayerActivity.EXTRA_CATALOG_ITEM_ID, item.id)
                                                .putExtra(PlayerActivity.EXTRA_FALLBACK_TELEGRAM_CHAT_IDS, fallbacks.mapNotNull { it.telegramChatId }.toLongArray())
                                                .putExtra(PlayerActivity.EXTRA_FALLBACK_TELEGRAM_MESSAGE_IDS, fallbacks.mapNotNull { it.telegramMessageId }.toLongArray())
                                                .putExtra(PlayerActivity.EXTRA_FALLBACK_TELEGRAM_LABELS, fallbacks.map { it.label }.toTypedArray())
                                        )
                                    } else {
                                        val uri = quality.playbackUri ?: return@EpisodeQualitySelector
                                        context.startActivity(
                                            Intent(context, PlayerActivity::class.java)
                                                .putExtra(PlayerActivity.EXTRA_MEDIA_URI, uri)
                                                .putExtra(PlayerActivity.EXTRA_CATALOG_ITEM_ID, item.id)
                                                .putExtra(PlayerActivity.EXTRA_MEDIA_TITLE, item.title)
                                        )
                                    }
                                }
                            )
                            qualityMessage?.let { Text(it, color = Color(0xFFD3DCEB), style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }

                if (item.kind.lowercase() == "chapter") {
                    val pdf = mangaMedia.firstOrNull { it.mediaKind == "manga_pdf" }
                    val imagePages = mangaMedia.filter { it.mediaKind == "manga_page" }
                        .sortedWith(compareBy<PublicCatalogClient.MangaMediaAsset> { it.pageNumber ?: Int.MAX_VALUE }
                            .thenBy { it.telegramMessageId })
                    Surface(Modifier.fillMaxWidth(), color = DetailPanel, shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("قراءة الفصل", color = Color(0xFFF4F7FC), fontWeight = FontWeight.Bold)
                            if (mangaLoading) {
                                Text("جارٍ تحميل بيانات الفصل…", color = DetailMuted)
                            } else {
                                if (imagePages.isNotEmpty()) {
                                    Button(
                                        onClick = {
                                            val session = TelegramSessionProvider.get(context)
                                            if (session.status.state != TelegramUserSession.AuthState.READY) {
                                                context.startActivity(Intent(context, TelegramAccountLoginActivity::class.java))
                                            } else {
                                                context.startActivity(
                                                    Intent(context, com.dictatoreg.teleconnect.manga.MangaImageReaderActivity::class.java)
                                                        .putExtra(com.dictatoreg.teleconnect.manga.MangaImageReaderActivity.EXTRA_TITLE, item.title)
                                                        .putExtra(com.dictatoreg.teleconnect.manga.MangaImageReaderActivity.EXTRA_PAGE_CHAT_IDS, imagePages.map { it.telegramChatId }.toLongArray())
                                                        .putExtra(com.dictatoreg.teleconnect.manga.MangaImageReaderActivity.EXTRA_PAGE_MESSAGE_IDS, imagePages.map { it.telegramMessageId }.toLongArray())
                                                        .putExtra(com.dictatoreg.teleconnect.manga.MangaImageReaderActivity.EXTRA_PAGE_NUMBERS, imagePages.map { it.pageNumber ?: 0 }.toIntArray())
                                                )
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
                                    ) { Text("قراءة صفحات الصور (${imagePages.size})") }
                                }
                                if (pdf != null) {
                                    Button(
                                        onClick = {
                                            val session = TelegramSessionProvider.get(context)
                                            if (session.status.state != TelegramUserSession.AuthState.READY) {
                                                context.startActivity(Intent(context, TelegramAccountLoginActivity::class.java))
                                            } else {
                                                context.startActivity(
                                                    Intent(context, com.dictatoreg.teleconnect.manga.MangaPdfReaderActivity::class.java)
                                                        .putExtra(com.dictatoreg.teleconnect.manga.MangaPdfReaderActivity.EXTRA_TELEGRAM_CHAT_ID, pdf.telegramChatId)
                                                        .putExtra(com.dictatoreg.teleconnect.manga.MangaPdfReaderActivity.EXTRA_TELEGRAM_MESSAGE_ID, pdf.telegramMessageId)
                                                        .putExtra(com.dictatoreg.teleconnect.manga.MangaPdfReaderActivity.EXTRA_TITLE, item.title)
                                                )
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
                                    ) { Text("فتح ملف PDF داخل التطبيق") }
                                }
                                if (pdf == null && imagePages.isEmpty()) {
                                    Text(mangaMessage ?: "لا توجد صفحات أو ملفات PDF منشورة لهذا الفصل.", color = DetailMuted)
                                }
                            }
                        }
                    }
                }
                Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth(), shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)) { Text("إغلاق التفاصيل") }
            }
        }
    }
}
