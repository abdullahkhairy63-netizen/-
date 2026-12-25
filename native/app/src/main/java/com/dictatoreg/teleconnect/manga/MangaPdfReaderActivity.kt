package com.dictatoreg.teleconnect.manga

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.dictatoreg.teleconnect.BuildConfig
import com.dictatoreg.teleconnect.telegram.fetchPlatformStorageInvite
import com.dictatoreg.teleconnect.telegram.TelegramSessionProvider
import com.dictatoreg.teleconnect.telegram.TelegramUserSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

class MangaPdfReaderActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val chatId = intent.getLongExtra(EXTRA_TELEGRAM_CHAT_ID, 0L)
        val messageId = intent.getLongExtra(EXTRA_TELEGRAM_MESSAGE_ID, 0L)
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        if (chatId == 0L || messageId <= 0L) { finish(); return }
        val session = TelegramSessionProvider.get(this)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize(), color = Color(0xFF080D18), contentColor = Color.White) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("جارٍ الاتصال بتيليجرام وتنزيل ملف الفصل…", color = Color(0xFFB8C7DC))
                    }
                }
            }
        }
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
                val remote = withContext(Dispatchers.IO) {
                    try {
                        session.resolveApprovedMessage(chatId, messageId)
                    } catch (firstError: Throwable) {
                        // The PDF reader must recover the same way as video playback:
                        // a restored TDLib session may not have joined the private channel yet.
                        val invite = fetchPlatformStorageInvite(
                            BuildConfig.SUPABASE_URL,
                            BuildConfig.SUPABASE_PUBLISHABLE_KEY
                        )
                        val joinError = runCatching {
                            session.joinPrivateStorageChannel(invite)
                        }.exceptionOrNull()
                        if (joinError != null) {
                            val code = joinError.message.orEmpty().uppercase()
                            if (code.contains("INVITE_REQUEST_SENT")) {
                                throw IllegalStateException(
                                    "تم إرسال طلب الانضمام لقناة التخزين، لكن تيليجرام لم يمنح الحساب الوصول بعد.",
                                    firstError
                                )
                            }
                            if (!code.contains("ALREADY") && !code.contains("PARTICIPANT")) {
                                throw IllegalStateException(
                                    "تعذر الانضمام لقناة التخزين: ${joinError.message ?: "خطأ غير معروف"}",
                                    firstError
                                )
                            }
                        }
                        try {
                            session.resolveApprovedMessage(chatId, messageId)
                        } catch (retryError: Throwable) {
                            throw IllegalStateException(
                                "فشل فتح ملف الفصل بعد محاولة الانضمام لقناة التخزين. ${retryError.message ?: "تحقق من عضوية الحساب والرسالة المسجلة."}",
                                retryError
                            )
                        }
                    }
                }
                check(remote.mimeType.equals("application/pdf", ignoreCase = true) ||
                    remote.fileName.orEmpty().endsWith(".pdf", ignoreCase = true)) { "الملف المرتبط بالفصل ليس PDF صالحًا." }
                val file = withTimeout(5 * 60_000L) {
                    withContext(Dispatchers.IO) { session.downloadApprovedMedia(remote) }
                }
                check(file.isFile && file.length() > 0L) { "تعذر تنزيل ملف الفصل من تيليجرام." }
                setContent {
                    MaterialTheme {
                        Surface(Modifier.fillMaxSize(), color = Color(0xFF080D18), contentColor = Color.White) {
                            MangaPdfReaderScreen(file, title.ifBlank { remote.fileName ?: "مانجا كونان" }, onBack = { finish() })
                        }
                    }
                }
            } catch (error: Exception) {
                Toast.makeText(this@MangaPdfReaderActivity, error.message ?: "تعذر فتح ملف المانجا.", Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    override fun onDestroy() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_TELEGRAM_CHAT_ID = "com.dictatoreg.teleconnect.manga.TELEGRAM_CHAT_ID"
        const val EXTRA_TELEGRAM_MESSAGE_ID = "com.dictatoreg.teleconnect.manga.TELEGRAM_MESSAGE_ID"
        const val EXTRA_TITLE = "com.dictatoreg.teleconnect.manga.TITLE"
    }
}

private data class RenderedPdfPage(val pageCount: Int, val bitmap: Bitmap)

@Composable
private fun MangaPdfReaderScreen(file: File, title: String, onBack: () -> Unit) {
    var pageIndex by remember(file) { mutableIntStateOf(0) }
    var pageCount by remember(file) { mutableIntStateOf(0) }
    var bitmap by remember(file) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(file) { mutableStateOf(true) }
    var error by remember(file) { mutableStateOf<String?>(null) }

    DisposableEffect(bitmap) {
        val displayed = bitmap
        onDispose { if (displayed != null && !displayed.isRecycled) displayed.recycle() }
    }
    LaunchedEffect(file, pageIndex) {
        loading = true
        error = null
        val result = withContext(Dispatchers.IO) {
            runCatching {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                    PdfRenderer(descriptor).use { renderer ->
                        check(renderer.pageCount > 0) { "ملف PDF لا يحتوي على صفحات." }
                        val safeIndex = pageIndex.coerceIn(0, renderer.pageCount - 1)
                        renderer.openPage(safeIndex).use { page ->
                            val scale = minOf(1.8f, 1800f / max(page.width, page.height).toFloat())
                            val rendered = Bitmap.createBitmap(
                                (page.width * scale).roundToInt().coerceAtLeast(1),
                                (page.height * scale).roundToInt().coerceAtLeast(1),
                                Bitmap.Config.ARGB_8888
                            )
                            page.render(rendered, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            RenderedPdfPage(renderer.pageCount, rendered)
                        }
                    }
                }
            }
        }
        result.onSuccess { pageCount = it.pageCount; bitmap = it.bitmap }
            .onFailure { error = it.message ?: "تعذر عرض صفحة PDF." }
        loading = false
    }

    Column(Modifier.fillMaxSize().background(Color(0xFF080D18)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("رجوع", color = Color(0xFF6FA0FF)) }
            Text(title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1)
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when {
                loading -> Text("جارٍ تحميل صفحة المانجا…", color = Color(0xFFB8C7DC))
                error != null -> Text(error ?: "تعذر عرض الصفحة.", color = Color(0xFFFF8A8A))
                bitmap != null -> Image(bitmap!!.asImageBitmap(), contentDescription = "صفحة المانجا ${pageIndex + 1}", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                else -> Text("لا توجد صفحة لعرضها.", color = Color(0xFFB8C7DC))
            }
        }
        Text(if (pageCount > 0) "صفحة ${pageIndex + 1} من $pageCount" else "جارٍ قراءة ملف PDF", color = Color(0xFFB8C7DC), modifier = Modifier.align(Alignment.CenterHorizontally))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { pageIndex = (pageIndex - 1).coerceAtLeast(0) }, enabled = !loading && pageIndex > 0) { Text("السابق") }
            Button(onClick = { pageIndex = (pageIndex + 1).coerceAtMost(pageCount - 1) }, enabled = !loading && pageCount > 0 && pageIndex < pageCount - 1) { Text("التالي") }
        }
    }
}
