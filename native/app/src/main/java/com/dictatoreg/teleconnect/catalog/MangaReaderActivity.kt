package com.dictatoreg.teleconnect.catalog

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.ParcelFileDescriptor
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.dictatoreg.teleconnect.telegram.TelegramSessionProvider
import com.dictatoreg.teleconnect.telegram.TelegramUserSession
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MangaReaderActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val chatId = intent.getLongExtra(EXTRA_CHAT_ID, 0L)
        val messageId = intent.getLongExtra(EXTRA_MESSAGE_ID, 0L)
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "قارئ المانجا" }
        val session = TelegramSessionProvider.get(this)
        if (chatId == 0L || messageId <= 0L || session.status.state != TelegramUserSession.AuthState.READY) {
            finish()
            return
        }

        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize(), color = Color(0xFF080D18), contentColor = Color.White) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator()
                            Text("جاري تحميل الفصل من تيليجرام…")
                        }
                    }
                }
            }
        }

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val media = session.resolveApprovedMessage(chatId, messageId)
                    require(
                        media.mimeType.equals("application/pdf", ignoreCase = true) ||
                            media.fileName.orEmpty().endsWith(".pdf", ignoreCase = true)
                    ) { "ملف الفصل ليس PDF." }
                    session.downloadApprovedMedia(media)
                }
            }
            result.onSuccess { file ->
                setContent {
                    MaterialTheme {
                        Surface(Modifier.fillMaxSize(), color = Color(0xFF080D18), contentColor = Color.White) {
                            MangaPdfReader(file, title, onBack = { finish() })
                        }
                    }
                }
            }.onFailure { error ->
                setContent {
                    MaterialTheme {
                        Surface(Modifier.fillMaxSize(), color = Color(0xFF080D18), contentColor = Color.White) {
                            Column(
                                Modifier.fillMaxSize().padding(24.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text("تعذر فتح الفصل", style = MaterialTheme.typography.headlineSmall)
                                Text(error.message ?: "حدث خطأ أثناء تحميل ملف PDF.", modifier = Modifier.padding(vertical = 14.dp))
                                Button(onClick = { finish() }) { Text("رجوع") }
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_CHAT_ID = "com.dictatoreg.teleconnect.manga.CHAT_ID"
        const val EXTRA_MESSAGE_ID = "com.dictatoreg.teleconnect.manga.MESSAGE_ID"
        const val EXTRA_TITLE = "com.dictatoreg.teleconnect.manga.TITLE"
    }
}

@Composable
private fun MangaPdfReader(file: File, title: String, onBack: () -> Unit) {
    val descriptor = remember(file) {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }
    val renderer = remember(descriptor) { PdfRenderer(descriptor) }
    DisposableEffect(renderer) {
        onDispose { runCatching { renderer.close() } }
    }

    var pageIndex by remember(file) { mutableIntStateOf(0) }
    var pageCount by remember(file) { mutableIntStateOf(renderer.pageCount) }
    var bitmap by remember(file) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(file) { mutableStateOf(true) }
    var zoom by remember(file, pageIndex) { mutableFloatStateOf(1f) }
    val transformState = rememberTransformableState { zoomChange, _, _ ->
        zoom = (zoom * zoomChange).coerceIn(1f, 4f)
    }

    LaunchedEffect(renderer, pageIndex) {
        loading = true
        bitmap = withContext(Dispatchers.IO) {
            val page = renderer.openPage(pageIndex)
            try {
                val targetWidth = minOf(1500, maxOf(page.width, 1) * 2)
                val ratio = targetWidth.toFloat() / maxOf(page.width, 1)
                val targetHeight = maxOf(1, (page.height * ratio).toInt())
                Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888).also {
                    page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                }
            } finally {
                page.close()
            }
        }
        pageCount = renderer.pageCount
        loading = false
    }

    Column(
        Modifier.fillMaxSize().background(Color(0xFF080D18)).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("رجوع", color = Color(0xFF8BB4FF)) }
            Spacer(Modifier.weight(1f))
            Text(title, color = Color.White, maxLines = 1)
        }
        Box(
            Modifier.weight(1f).fillMaxWidth().background(Color(0xFF17233A)),
            contentAlignment = Alignment.Center
        ) {
            if (loading || bitmap == null) {
                CircularProgressIndicator()
            } else {
                Image(
                    bitmap = bitmap!!.asImageBitmap(),
                    contentDescription = "صفحة ${pageIndex + 1}",
                    modifier = Modifier.fillMaxSize()
                        .transformable(transformState)
                        .graphicsLayer(scaleX = zoom, scaleY = zoom)
                )
            }
        }
        Text("صفحة ${pageIndex + 1} من $pageCount  •  تكبير: ${"%.1f".format(zoom)}×", color = Color(0xFFB9C5D8))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { if (pageIndex > 0) pageIndex-- },
                enabled = pageIndex > 0 && !loading,
                modifier = Modifier.weight(1f)
            ) { Text("السابق") }
            Button(
                onClick = { if (pageIndex < pageCount - 1) pageIndex++ },
                enabled = pageIndex < pageCount - 1 && !loading,
                modifier = Modifier.weight(1f)
            ) { Text("التالي") }
        }
        TextButton(onClick = { zoom = 1f }, modifier = Modifier.fillMaxWidth()) {
            Text("إعادة ضبط التكبير", color = Color(0xFF8BB4FF))
        }
    }
}
