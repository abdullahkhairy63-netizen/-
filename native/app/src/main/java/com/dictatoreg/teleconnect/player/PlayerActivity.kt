package com.dictatoreg.teleconnect.player

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.content.FileProvider
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import org.videolan.libvlc.util.VLCVideoLayout
import androidx.lifecycle.lifecycleScope
import com.dictatoreg.teleconnect.BuildConfig
import com.dictatoreg.teleconnect.telegram.fetchPlatformStorageChannel
import com.dictatoreg.teleconnect.player.stream.TelegramLocalMediaServer
import com.dictatoreg.teleconnect.telegram.TelegramSessionProvider
import com.dictatoreg.teleconnect.telegram.TelegramUserSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException

class PlayerActivity : ComponentActivity() {
    private var telegramMediaServer: TelegramLocalMediaServer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val chatId = intent.getLongExtra(EXTRA_TELEGRAM_CHAT_ID, 0L)
        val messageId = intent.getLongExtra(EXTRA_TELEGRAM_MESSAGE_ID, 0L)
        val rawUri = intent.getStringExtra(EXTRA_MEDIA_URI)
        val catalogItemId = intent.getStringExtra(EXTRA_CATALOG_ITEM_ID).orEmpty()
        if (chatId != 0L && messageId > 0L) {
            val session = TelegramSessionProvider.get(this)
            lifecycleScope.launch {
                // Restore a saved viewer session after process death, then wait for TDLib authorization.
                if (session.status.state == TelegramUserSession.AuthState.STOPPED && !session.startSavedSession()) {
                    Toast.makeText(this@PlayerActivity, "سجّل الدخول بحساب تيليجرام أولًا", Toast.LENGTH_LONG).show()
                    finish()
                    return@launch
                }
                try {
                    withTimeout(30_000L) {
                        while (session.status.state != TelegramUserSession.AuthState.READY) {
                            when (session.status.state) {
                                TelegramUserSession.AuthState.WAITING_FOR_PHONE,
                                TelegramUserSession.AuthState.WAITING_FOR_CODE,
                                TelegramUserSession.AuthState.WAITING_FOR_PASSWORD -> error("سجّل الدخول بحساب تيليجرام أولًا")
                                TelegramUserSession.AuthState.FAILED -> error(session.status.detail ?: "فشل اتصال تيليجرام")
                                TelegramUserSession.AuthState.CLOSED,
                                TelegramUserSession.AuthState.STOPPED -> error("جلسة تيليجرام غير متاحة")
                                else -> kotlinx.coroutines.delay(200L)
                            }
                        }
                    }
                } catch (error: Exception) {
                    val message = if (error is TimeoutCancellationException) "انتهت مهلة الاتصال بتيليجرام، حاول مرة أخرى" else (error.message ?: "تعذر الاتصال بتيليجرام")
                    Toast.makeText(this@PlayerActivity, message, Toast.LENGTH_LONG).show()
                    finish()
                    return@launch
                }
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val channel = fetchPlatformStorageChannel(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY)
                        session.ensurePrivateStorageChannelAccess(channel.chatId, channel.inviteLink)
                        check(channel.chatId == chatId) { "المحتوى مرتبط بقناة تخزين مختلفة." }
                        TelegramLocalMediaServer(session, chatId, messageId).also { it.prepare() }
                    }
                }
                result.onSuccess { server ->
                    telegramMediaServer = server
                    com.dictatoreg.teleconnect.catalog.ViewerLocalState.markWatched(this@PlayerActivity, catalogItemId)
                    setContent {
                        var askExternal by remember { mutableStateOf(false) }
                        MaterialTheme {
                            Surface(Modifier.fillMaxSize(), color = Color.Black, contentColor = Color.White) {
                                LibVlcPlayerScreen(Uri.parse(server.playbackUrl), catalogItemId, onPlaybackError = { askExternal = true })
                                if (askExternal) AlertDialog(
                                    onDismissRequest = { askExternal = false },
                                    title = { Text("تعذر التشغيل المباشر") },
                                    text = { Text("جرّب تنزيل الملف وفتحه بمشغّل خارجي؟") },
                                    confirmButton = {
                                        TextButton(onClick = {
                                            askExternal = false
                                            lifecycleScope.launch {
                                                Toast.makeText(this@PlayerActivity, "جارٍ تنزيل الملف…", Toast.LENGTH_LONG).show()
                                                val resultFile = withContext(Dispatchers.IO) {
                                                    runCatching {
                                                        val media = session.resolveApprovedMessage(chatId, messageId)
                                                        media to session.downloadApprovedMedia(media)
                                                    }
                                                }
                                                resultFile.onSuccess { pair ->
                                                    runCatching {
                                                        val uri = FileProvider.getUriForFile(this@PlayerActivity, "${BuildConfig.APPLICATION_ID}.fileprovider", pair.second)
                                                        val mime = pair.first.mimeType?.takeIf { it.startsWith("video/") } ?: when (pair.first.fileName?.substringAfterLast('.', "")?.lowercase()) {
                                                            "mp4", "m4v" -> "video/mp4"
                                                            "mkv" -> "video/x-matroska"
                                                            "webm" -> "video/webm"
                                                            "mov" -> "video/quicktime"
                                                            "avi" -> "video/x-msvideo"
                                                            "mpeg", "mpg" -> "video/mpeg"
                                                            "ts" -> "video/mp2t"
                                                            "3gp" -> "video/3gpp"
                                                            else -> "*/*"
                                                        }
                                                        val intent = Intent(Intent.ACTION_VIEW).apply { setDataAndType(uri, mime); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                                                        startActivity(Intent.createChooser(intent, "فتح باستخدام"))
                                                    }.onFailure { Toast.makeText(this@PlayerActivity, "تعذر فتح الملف: ${it.message}", Toast.LENGTH_LONG).show() }
                                                }.onFailure { Toast.makeText(this@PlayerActivity, "فشل التنزيل: ${it.message}", Toast.LENGTH_LONG).show() }
                                            }
                                        }) { Text("تنزيل وفتح خارجيًا") }
                                    },
                                    dismissButton = { TextButton(onClick = { askExternal = false }) { Text("إلغاء") } }
                                )
                            }
                        }
                    }
                }.onFailure { error ->
                    Toast.makeText(this@PlayerActivity, error.message ?: "تعذر تجهيز الفيديو من تيليجرام", Toast.LENGTH_LONG).show()
                    finish()
                }
            }
        } else if (!rawUri.isNullOrBlank()) {
            runCatching {
                val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(Uri.parse(rawUri), "video/*")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(viewIntent, "تشغيل باستخدام"))
                com.dictatoreg.teleconnect.catalog.ViewerLocalState.markWatched(this, catalogItemId)
                finish()
            }.onFailure {
                Toast.makeText(this, "تعذر فتح رابط الفيديو في مشغل خارجي: ${it.message ?: "خطأ"}", Toast.LENGTH_LONG).show()
                finish()
            }
        } else {
            finish()
            return
        }
    }

    override fun onDestroy() {
        telegramMediaServer?.close()
        telegramMediaServer = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_MEDIA_URI = "com.dictatoreg.teleconnect.player.MEDIA_URI"
        const val EXTRA_TELEGRAM_CHAT_ID = "com.dictatoreg.teleconnect.player.TELEGRAM_CHAT_ID"
        const val EXTRA_TELEGRAM_MESSAGE_ID = "com.dictatoreg.teleconnect.player.TELEGRAM_MESSAGE_ID"
        const val EXTRA_MEDIA_TITLE = "com.dictatoreg.teleconnect.player.MEDIA_TITLE"
        const val EXTRA_CATALOG_ITEM_ID = "com.dictatoreg.teleconnect.player.CATALOG_ITEM_ID"
    }
}

@Composable
private fun LibVlcPlayerScreen(mediaUri: Uri, catalogItemId: String, onPlaybackError: () -> Unit = {}) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val controller = remember { LibVlcPlaybackController(context) }
    var isPlaying by remember { mutableStateOf(false) }
    var playerError by remember { mutableStateOf(false) }
    val latestIsPlaying by rememberUpdatedState(isPlaying)
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var sliderPosition by remember { mutableFloatStateOf(0f) }
    var userSeeking by remember { mutableStateOf(false) }
    var audioTracks by remember { mutableStateOf(emptyList<PlayerTrack>()) }
    var subtitleTracks by remember { mutableStateOf(emptyList<PlayerTrack>()) }
    var audioMenuOpen by remember { mutableStateOf(false) }
    var subtitleMenuOpen by remember { mutableStateOf(false) }
    var speedMenuOpen by remember { mutableStateOf(false) }
    var playbackRate by remember { mutableFloatStateOf(1f) }
    var subtitleDelayMs by remember { mutableLongStateOf(0L) }
    var lastProgressWriteMs by remember { mutableLongStateOf(0L) }

    DisposableEffect(controller, onPlaybackError) {
        controller.setOnPlaybackError {
            playerError = true
            onPlaybackError()
        }
        onDispose { controller.setOnPlaybackError(null) }
    }

    DisposableEffect(controller, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> controller.pause()
                Lifecycle.Event.ON_RESUME -> if (latestIsPlaying) controller.resume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            controller.setOnPlaybackError(null)
            controller.release()
        }
    }

    LaunchedEffect(controller) {
        while (true) {
            isPlaying = controller.isPlaying()
            positionMs = controller.positionMs()
            durationMs = controller.durationMs()
            if (!userSeeking && durationMs > 0L) {
                sliderPosition = positionMs.toFloat() / durationMs.toFloat()
            }
            if (catalogItemId.isNotBlank() && durationMs > 0L &&
                (kotlin.math.abs(positionMs - lastProgressWriteMs) >= 10_000L || positionMs >= durationMs * 0.9f)
            ) {
                com.dictatoreg.teleconnect.catalog.ViewerLocalState.saveProgress(
                    context, catalogItemId, positionMs, durationMs
                )
                lastProgressWriteMs = positionMs
            }
            audioTracks = controller.audioTracks()
            subtitleTracks = controller.subtitleTracks()
            playbackRate = controller.playbackRate().takeIf { it > 0f } ?: 1f
            subtitleDelayMs = controller.subtitleDelayMs()
            delay(750)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(12.dp),
        verticalArrangement = Arrangement.Center
    ) {
        AndroidView(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f),
            factory = { viewContext ->
                VLCVideoLayout(viewContext).also { layout ->
                    controller.attach(layout)
                }
            }
        )
        LaunchedEffect(controller, mediaUri) {
            delay(150L)
            runCatching { controller.play(mediaUri) }.onFailure {
                playerError = true
                onPlaybackError()
            }
        }
        LaunchedEffect(controller, mediaUri) {
            // A codec mismatch or stalled stream may not emit a VLC error event.
            // Offer external playback if the stream never starts.
            delay(30_000L)
            if (!controller.isPlaying() && controller.durationMs() <= 0L) {
                playerError = true
                onPlaybackError()
            }
        }
        if (playerError) {
            Text("تعذر تشغيل الحلقة. راجع اتصال تيليجرام وحاول مرة أخرى.", color = Color(0xFFFF8A8A))
        } else if (!isPlaying && durationMs <= 0L) {
            Text("جارٍ الاتصال بتيليجرام وتحميل بداية الحلقة…", color = Color(0xFFB8C7DC))
        }
        Spacer(Modifier.height(16.dp))
        Slider(
            value = sliderPosition.coerceIn(0f, 1f),
            onValueChange = {
                userSeeking = true
                sliderPosition = it
            },
            onValueChangeFinished = {
                if (durationMs > 0L) {
                    controller.seekTo((sliderPosition * durationMs).toLong())
                }
                userSeeking = false
            },
            enabled = durationMs > 0L
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(formatTime(positionMs))
            Text(formatTime(durationMs))
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(onClick = { controller.seekTo(positionMs - 10_000L) }) {
                Text("-10s")
            }
            Button(onClick = {
                controller.togglePlayback()
                isPlaying = controller.isPlaying()
            }) {
                Text(if (isPlaying) "Pause" else "Play")
            }
            Button(onClick = { controller.seekTo(positionMs + 10_000L) }) {
                Text("+10s")
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                TextButton(onClick = { audioMenuOpen = true }, enabled = audioTracks.isNotEmpty()) {
                    Text("Audio")
                }
                DropdownMenu(
                    expanded = audioMenuOpen,
                    onDismissRequest = { audioMenuOpen = false }
                ) {
                    audioTracks.forEach { track ->
                        DropdownMenuItem(
                            text = { Text(track.name) },
                            onClick = {
                                controller.selectAudioTrack(track.id)
                                audioMenuOpen = false
                            }
                        )
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                TextButton(onClick = { subtitleMenuOpen = true }) {
                    Text("Subtitles")
                }
                DropdownMenu(
                    expanded = subtitleMenuOpen,
                    onDismissRequest = { subtitleMenuOpen = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Off") },
                        onClick = {
                            controller.selectSubtitleTrack(-1)
                            subtitleMenuOpen = false
                        }
                    )
                    subtitleTracks.forEach { track ->
                        DropdownMenuItem(
                            text = { Text(track.name) },
                            onClick = {
                                controller.selectSubtitleTrack(track.id)
                                subtitleMenuOpen = false
                            }
                        )
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                TextButton(onClick = { speedMenuOpen = true }) {
                    Text("${"%.2f".format(playbackRate)}x")
                }
                DropdownMenu(
                    expanded = speedMenuOpen,
                    onDismissRequest = { speedMenuOpen = false }
                ) {
                    listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 3f, 4f).forEach { rate ->
                        DropdownMenuItem(
                            text = { Text("${"%.2f".format(rate)}x") },
                            onClick = {
                                controller.setPlaybackRate(rate)
                                playbackRate = rate
                                speedMenuOpen = false
                            }
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = {
                subtitleDelayMs -= 500L
                controller.setSubtitleDelayMs(subtitleDelayMs)
            }) {
                Text("Sub −0.5s")
            }
            Text("Subtitle ${subtitleDelayMs / 1000.0}s", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = {
                subtitleDelayMs += 500L
                controller.setSubtitleDelayMs(subtitleDelayMs)
            }) {
                Text("Sub +0.5s")
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = mediaUri.lastPathSegment ?: mediaUri.toString(),
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2
        )
    }
}

private fun formatTime(valueMs: Long): String {
    val totalSeconds = (valueMs / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}
