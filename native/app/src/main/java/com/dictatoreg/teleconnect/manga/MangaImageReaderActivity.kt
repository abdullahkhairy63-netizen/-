package com.dictatoreg.teleconnect.manga

import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import coil.compose.AsyncImage
import com.dictatoreg.teleconnect.BuildConfig
import com.dictatoreg.teleconnect.telegram.TelegramSessionProvider
import com.dictatoreg.teleconnect.telegram.TelegramUserSession
import com.dictatoreg.teleconnect.telegram.fetchPlatformStorageChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File

private data class MangaImagePage(val chatId: Long, val messageId: Long, val pageNumber: Int)

class MangaImageReaderActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val chatIds = intent.getLongArrayExtra(EXTRA_PAGE_CHAT_IDS) ?: longArrayOf()
        val messageIds = intent.getLongArrayExtra(EXTRA_PAGE_MESSAGE_IDS) ?: longArrayOf()
        val pageNumbers = intent.getIntArrayExtra(EXTRA_PAGE_NUMBERS) ?: IntArray(messageIds.size) { it + 1 }
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        if (chatIds.isEmpty() || chatIds.size != messageIds.size || messageIds.any { it <= 0L }) {
            Toast.makeText(this, "قائمة صفحات المانجا غير صالحة.", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        val pages = messageIds.indices.map { index ->
            MangaImagePage(chatIds[index], messageIds[index], pageNumbers.getOrNull(index)?.takeIf { it > 0 } ?: index + 1)
        }
        val session = TelegramSessionProvider.get(this)
        lifecycleScope.launch {
            try {
                if (session.status.state == TelegramUserSession.AuthState.STOPPED && !session.startSavedSession()) {
                    error("سجّل الدخول بحساب تيليجرام أولًا.")
                }
                withTimeout(30_000L) {
                    while (session.status.state != TelegramUserSession.AuthState.READY) {
                        when (session.status.state) {
                            TelegramUserSession.AuthState.WAITING_FOR_PHONE,
                            TelegramUserSession.AuthState.WAITING_FOR_CODE,
                            TelegramUserSession.AuthState.WAITING_FOR_PASSWORD -> error("سجّل الدخول بحساب تيليجرام أولًا.")
                            TelegramUserSession.AuthState.FAILED -> error(session.status.detail ?: "تعذر الاتصال بتيليجرام.")
                            TelegramUserSession.AuthState.CLOSED,
                            TelegramUserSession.AuthState.STOPPED -> error("جلسة تيليجرام غير متاحة.")
                            else -> delay(200L)
                        }
                    }
                }
                val storage = withContext(Dispatchers.IO) {
                    fetchPlatformStorageChannel(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY)
                }
                check(pages.all { it.chatId == storage.chatId }) {
                    "بعض صفحات الفصل مرتبطة بقناة تخزين مختلفة."
                }
                withContext(Dispatchers.IO) {
                    session.ensurePrivateStorageChannelAccess(storage.chatId, storage.inviteLink)
                }
                setContent {
                    MaterialTheme {
                        Surface(Modifier.fillMaxSize(), color = Color(0xFF080D18), contentColor = Color.White) {
                            MangaImageReaderScreen(session, pages, title.ifBlank { "مانجا كونان" }, onBack = { finish() })
                        }
                    }
                }
            } catch (error: Exception) {
                Toast.makeText(this@MangaImageReaderActivity, error.message ?: "تعذر فتح صفحات المانجا.", Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    override fun onDestroy() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_TITLE = "com.dictatoreg.teleconnect.manga.image.TITLE"
        const val EXTRA_PAGE_CHAT_IDS = "com.dictatoreg.teleconnect.manga.image.PAGE_CHAT_IDS"
        const val EXTRA_PAGE_MESSAGE_IDS = "com.dictatoreg.teleconnect.manga.image.PAGE_MESSAGE_IDS"
        const val EXTRA_PAGE_NUMBERS = "com.dictatoreg.teleconnect.manga.image.PAGE_NUMBERS"
    }
}

@Composable
private fun MangaImageReaderScreen(
    session: TelegramUserSession,
    pages: List<MangaImagePage>,
    title: String,
    onBack: () -> Unit
) {
    var pageIndex by remember(pages) { mutableIntStateOf(0) }
    var pageFile by remember(pages) { mutableStateOf<File?>(null) }
    var loading by remember(pages) { mutableStateOf(false) }
    var error by remember(pages) { mutableStateOf<String?>(null) }
    var retryToken by remember(pages) { mutableIntStateOf(0) }
    var scale by remember(pageIndex) { mutableFloatStateOf(1f) }
    var translateX by remember(pageIndex) { mutableFloatStateOf(0f) }
    var translateY by remember(pageIndex) { mutableFloatStateOf(0f) }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        scale = (scale * zoomChange).coerceIn(1f, 5f)
        translateX += panChange.x
        translateY += panChange.y
    }

    LaunchedEffect(pageIndex, pages, retryToken) {
        loading = true
        error = null
        pageFile = null
        val page = pages[pageIndex]
        val result = withContext(Dispatchers.IO) {
            try {
                val remote = session.resolveApprovedMessage(page.chatId, page.messageId)
                val mime = remote.mimeType.orEmpty().lowercase()
                val extension = remote.fileName.orEmpty().substringAfterLast('.', "").lowercase()
                check(mime.startsWith("image/") || extension in setOf("jpg", "jpeg", "png", "webp", "gif")) {
                    "الرسالة المرتبطة بالصفحة ليست صورة."
                }
                val file = session.downloadApprovedMedia(remote)
                check(file.isFile && file.length() > 0L) { "ملف صفحة المانجا فارغ." }
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                check(bounds.outWidth > 0 && bounds.outHeight > 0) { "تعذر قراءة بيانات صورة الصفحة." }
                Result.success(file)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Result.failure(failure)
            }
        }
        result.onSuccess { pageFile = it }
            .onFailure { error = it.message ?: "تعذر تحميل صفحة المانجا." }
        loading = false
    }

    Column(
        Modifier.fillMaxSize().background(Color(0xFF080D18)).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("رجوع", color = Color(0xFF6FA0FF)) }
            Text(title, color = Color.White, maxLines = 1, style = MaterialTheme.typography.titleMedium)
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when {
                loading -> Text("جارٍ تحميل الصفحة ${pages[pageIndex].pageNumber}…", color = Color(0xFFB8C7DC))
                error != null -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(error.orEmpty(), color = Color(0xFFFF8A8A))
                    Button(onClick = { retryToken++ }) { Text("إعادة المحاولة") }
                }
                pageFile != null -> AsyncImage(
                    model = pageFile,
                    contentDescription = "صفحة المانجا ${pages[pageIndex].pageNumber}",
                    modifier = Modifier.fillMaxSize().clipToBounds().transformable(transformState).graphicsLayer(
                        scaleX = scale, scaleY = scale, translationX = translateX, translationY = translateY
                    ),
                    contentScale = ContentScale.Fit
                )
                else -> Text("لا توجد صفحة لعرضها.", color = Color(0xFFB8C7DC))
            }
        }
        Text(
            "صفحة ${pages[pageIndex].pageNumber} • ${pageIndex + 1} من ${pages.size}  |  تكبير: " + scale + "x",
            color = Color(0xFFB8C7DC),
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { pageIndex = (pageIndex - 1).coerceAtLeast(0) },
                enabled = pageIndex > 0,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp)
            ) { Text("السابق") }
            Button(
                onClick = { pageIndex = (pageIndex + 1).coerceAtMost(pages.lastIndex) },
                enabled = pageIndex < pages.lastIndex,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp)
            ) { Text("التالي") }
        }
    }
}
