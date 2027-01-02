package com.dictatoreg.teleconnect.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.dictatoreg.teleconnect.player.stream.Media3ByteSourceDataSource
import com.dictatoreg.teleconnect.player.stream.LocalStreamServer
import androidx.lifecycle.lifecycleScope
import com.dictatoreg.teleconnect.BuildConfig
import com.dictatoreg.teleconnect.telegram.fetchPlatformStorageChannel
import com.dictatoreg.teleconnect.telegram.TelegramSessionProvider
import com.dictatoreg.teleconnect.telegram.TelegramUserSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

class PlayerActivity : ComponentActivity() {
    private val localStreamServer by lazy { LocalStreamServer() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val chatId = intent.getLongExtra(EXTRA_TELEGRAM_CHAT_ID, 0L)
        val messageId = intent.getLongExtra(EXTRA_TELEGRAM_MESSAGE_ID, 0L)
        val rawUri = intent.getStringExtra(EXTRA_MEDIA_URI)
        val catalogItemId = intent.getStringExtra(EXTRA_CATALOG_ITEM_ID).orEmpty()
        val fallbackChatIds = intent.getLongArrayExtra(EXTRA_FALLBACK_TELEGRAM_CHAT_IDS) ?: longArrayOf()
        val fallbackMessageIds = intent.getLongArrayExtra(EXTRA_FALLBACK_TELEGRAM_MESSAGE_IDS) ?: longArrayOf()
        val fallbackLabels = intent.getStringArrayExtra(EXTRA_FALLBACK_TELEGRAM_LABELS) ?: emptyArray()
        if (chatId != 0L && messageId > 0L) {
            // Render immediately instead of leaving the Activity's blank theme window visible
            // while Telegram authorization and remote media validation are running.
            var preparationMessage by mutableStateOf("جارٍ تجهيز الفيديو…")
            var preparationError by mutableStateOf<String?>(null)
            setContent {
                MaterialTheme {
                    Surface(Modifier.fillMaxSize(), color = Color(0xFF080D19), contentColor = Color.White) {
                        Column(
                            Modifier.fillMaxSize().padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (preparationError == null) {
                                CircularProgressIndicator(color = Color(0xFF3984FF))
                                Spacer(Modifier.height(20.dp))
                                Text(preparationMessage)
                            } else {
                                Text("تعذر تجهيز الفيديو", color = Color(0xFFFF8A8A))
                                Spacer(Modifier.height(12.dp))
                                Text(preparationError.orEmpty())
                                Spacer(Modifier.height(20.dp))
                                Button(onClick = { finish() }) { Text("رجوع") }
                            }
                        }
                    }
                }
            }
            val session = TelegramSessionProvider.get(this)
            lifecycleScope.launch {
                preparationMessage = "جارٍ الاتصال بحساب تيليجرام…"
                // Restore a saved viewer session after process death, then wait for TDLib authorization.
                if (session.status.state == TelegramUserSession.AuthState.STOPPED && !session.startSavedSession()) {
                    preparationError = "سجّل الدخول بحساب تيليجرام أولًا"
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
                    preparationError = if (error is TimeoutCancellationException) "انتهت مهلة الاتصال بتيليجرام، حاول مرة أخرى" else (error.message ?: "تعذر الاتصال بتيليجرام")
                    return@launch
                }
                preparationMessage = "جارٍ التحقق من قناة التخزين ورسالة الفيديو…"
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val channel = fetchPlatformStorageChannel(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY)
                        session.ensurePrivateStorageChannelAccess(channel.chatId, channel.inviteLink)
                        check(channel.chatId == chatId) { "المحتوى مرتبط بقناة تخزين مختلفة." }
                        run {
                            val candidates = buildList {
                                add(Triple(chatId, messageId, ""))
                                for (index in fallbackMessageIds.indices) {
                                    val candidateChat = fallbackChatIds.getOrNull(index) ?: chatId
                                    val candidateMessage = fallbackMessageIds[index]
                                    if (candidateChat != 0L && candidateMessage > 0L &&
                                        (candidateChat != chatId || candidateMessage != messageId)) {
                                        add(Triple(candidateChat, candidateMessage, fallbackLabels.getOrNull(index).orEmpty()))
                                    }
                                }
                            }
                            var resolved: TelegramUserSession.RemoteMedia? = null
                            var firstFailure: Exception? = null
                            var usedFallbackLabel: String? = null
                            for ((candidateChat, candidateMessage, label) in candidates) {
                                try {
                                    check(candidateChat == channel.chatId) { "المحتوى مرتبط بقناة تخزين مختلفة." }
                                    val media = session.resolveApprovedMessage(candidateChat, candidateMessage)
                                    val source = session.openApprovedMediaByteSource(media)
                                    try {
                                        val size = source.size()
                                        check(size > 0L) { "تيليجرام لم يُرجع حجمًا صالحًا للفيديو." }
                                        val mime = media.mimeType?.lowercase().orEmpty()
                                        val ext = media.fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()
                                        check(mime.startsWith("video/") || ext in setOf("mp4","m4v","mkv","webm","mov","avi","mpeg","mpg","ts","3gp")) {
                                            "الملف الموجود في رسالة تيليجرام ليس فيديو."
                                        }
                                        check(source.read(0L, minOf(64L * 1024L, size).toInt()).isNotEmpty()) {
                                            "تعذر قراءة بداية الفيديو من تيليجرام."
                                        }
                                    } finally {
                                        source.close()
                                    }
                                    resolved = media
                                    usedFallbackLabel = label.takeIf { label.isNotBlank() }
                                    break
                                } catch (error: Exception) {
                                    if (firstFailure == null) firstFailure = error
                                }
                            }
                            val media = resolved ?: throw (firstFailure ?: IllegalStateException("تعذر العثور على ملف فيديو صالح."))
                            if (usedFallbackLabel != null) {
                                runOnUiThread {
                                    Toast.makeText(this@PlayerActivity, "الجودة المطلوبة غير متاحة؛ تم اختيار ${usedFallbackLabel}", Toast.LENGTH_LONG).show()
                                }
                            }
                            media
                        }
                    }
                }
                result.onSuccess { resolvedMedia ->
                    com.dictatoreg.teleconnect.catalog.ViewerLocalState.markWatched(this@PlayerActivity, catalogItemId)
                    setContent {
                        var askExternal by remember { mutableStateOf(false) }
                        MaterialTheme {
                            Surface(Modifier.fillMaxSize(), color = Color.Black, contentColor = Color.White) {
                                TeleDrivePlayerScreen(session, resolvedMedia, Uri.parse("teledrive://telegram/${chatId}/${messageId}"), catalogItemId, onPlaybackError = { askExternal = true })
                                if (askExternal) AlertDialog(
                                    onDismissRequest = { askExternal = false },
                                    title = { Text("تشغيل الفيديو بمشغّل خارجي") },
                                    text = { Text("سأفتح بثًا محليًا مباشرًا من تيليجرام. اختر VLC أو AST Player؛ لن ننتظر تنزيل الفيديو كاملًا.") },
                                    confirmButton = {
                                        TextButton(onClick = {
                                            askExternal = false
                                            lifecycleScope.launch {
                                                Toast.makeText(this@PlayerActivity, "جارٍ تجهيز بث تيليجرام…", Toast.LENGTH_LONG).show()
                                                runCatching {
                                                    val mime = resolvedMedia.mimeType?.takeIf { it.startsWith("video/") } ?: when (resolvedMedia.fileName?.substringAfterLast('.', "")?.lowercase()) {
                                                        "mp4", "m4v" -> "video/mp4"
                                                        "mkv" -> "video/x-matroska"
                                                        "webm" -> "video/webm"
                                                        "mov" -> "video/quicktime"
                                                        "avi" -> "video/x-msvideo"
                                                        "mpeg", "mpg" -> "video/mpeg"
                                                        "ts" -> "video/mp2t"
                                                        "3gp" -> "video/3gpp"
                                                        else -> "video/mp4"
                                                    }
                                                    val streamUrl = withContext(Dispatchers.IO) {
                                                        localStreamServer.serve(
                                                            resolvedMedia.fileName ?: "conan-video.mp4",
                                                            mime,
                                                            session.openApprovedMediaByteSource(resolvedMedia)
                                                        )
                                                    }
                                                    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                                        setDataAndType(Uri.parse(streamUrl), mime)
                                                    }
                                                    startActivity(Intent.createChooser(viewIntent, "اختر مشغّل الفيديو"))
                                                }.onFailure {
                                                    Toast.makeText(this@PlayerActivity, "تعذر فتح البث الخارجي: ${it.message}", Toast.LENGTH_LONG).show()
                                                }
                                            }
                                        }) { Text("فتح في VLC أو مشغّل آخر") }
                                    },
                                    dismissButton = { TextButton(onClick = { askExternal = false }) { Text("إلغاء") } }
                                )
                            }
                        }
                    }
                }.onFailure { error ->
                    preparationError = error.message ?: "تعذر تجهيز الفيديو من تيليجرام"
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

        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        runCatching { localStreamServer.close() }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_MEDIA_URI = "com.dictatoreg.teleconnect.player.MEDIA_URI"
        const val EXTRA_TELEGRAM_CHAT_ID = "com.dictatoreg.teleconnect.player.TELEGRAM_CHAT_ID"
        const val EXTRA_TELEGRAM_MESSAGE_ID = "com.dictatoreg.teleconnect.player.TELEGRAM_MESSAGE_ID"
        const val EXTRA_MEDIA_TITLE = "com.dictatoreg.teleconnect.player.MEDIA_TITLE"
        const val EXTRA_CATALOG_ITEM_ID = "com.dictatoreg.teleconnect.player.CATALOG_ITEM_ID"
        const val EXTRA_FALLBACK_TELEGRAM_CHAT_IDS = "com.dictatoreg.teleconnect.player.FALLBACK_TELEGRAM_CHAT_IDS"
        const val EXTRA_FALLBACK_TELEGRAM_MESSAGE_IDS = "com.dictatoreg.teleconnect.player.FALLBACK_TELEGRAM_MESSAGE_IDS"
        const val EXTRA_FALLBACK_TELEGRAM_LABELS = "com.dictatoreg.teleconnect.player.FALLBACK_TELEGRAM_LABELS"
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun TeleDrivePlayerScreen(session: TelegramUserSession, media: TelegramUserSession.RemoteMedia, mediaUri: Uri, catalogItemId: String, onPlaybackError: () -> Unit = {}) {
    val context = LocalContext.current
    val activity = context.findActivity()
    val lifecycleOwner = LocalLifecycleOwner.current
    var forcedLandscape by remember { mutableStateOf(false) }
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val failedDecoders = remember(session, media) { mutableSetOf<String>() }
    val player = remember(session, media) {
        val renderers = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
                MediaCodecSelector.DEFAULT
                    .getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
                    .filterNot { it.name in failedDecoders }
            }
        val factory = androidx.media3.datasource.DataSource.Factory {
            Media3ByteSourceDataSource {
                session.openApprovedMediaByteSource(media)
            }
        }
        val mediaSourceFactory = DefaultMediaSourceFactory(context).setDataSourceFactory(factory)
        ExoPlayer.Builder(context, renderers).setMediaSourceFactory(mediaSourceFactory).build()
    }
    var isPlaying by remember { mutableStateOf(false) }
    var playerError by remember { mutableStateOf(false) }
    var playerErrorMessage by remember { mutableStateOf<String?>(null) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var sliderPosition by remember { mutableFloatStateOf(0f) }
    var userSeeking by remember { mutableStateOf(false) }
    var playbackRate by remember { mutableFloatStateOf(1f) }
    var speedMenuOpen by remember { mutableStateOf(false) }
    var lastProgressWriteMs by remember { mutableLongStateOf(0L) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
            override fun onPlayerError(error: PlaybackException) {
                android.util.Log.e("Player", error.errorCodeName, error)
                val decoder = error.failedDecoderName()
                val decoderFailure = error.errorCode in setOf(
                    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED
                )
                if (decoderFailure && decoder != null && failedDecoders.add(decoder)) {
                    android.util.Log.w("ConanPlayer", "Retrying without failed decoder $decoder")
                    player.prepare()
                    player.play()
                } else {
                    val detail = generateSequence<Throwable>(error) { it.cause }
                        .mapNotNull { it.message?.takeIf(String::isNotBlank) }
                        .firstOrNull()
                    playerErrorMessage = "${error.errorCodeName}: ${detail ?: error.message ?: "خطأ غير معروف"}"
                    playerError = true
                    onPlaybackError()
                }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener); player.release() }
    }
    DisposableEffect(player, lifecycleOwner) {
        var resumeAfterForeground = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    resumeAfterForeground = player.isPlaying
                    player.pause()
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (resumeAfterForeground) player.play()
                    resumeAfterForeground = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(player, mediaUri) {
        val mimeType = media.mimeType?.takeIf { it.startsWith("video/") } ?: "video/mp4"
        player.setMediaItem(MediaItem.Builder().setUri(mediaUri).setMimeType(mimeType).build())
        player.prepare()
        player.playWhenReady = true
    }
    LaunchedEffect(player) {
        while (true) {
            positionMs = player.currentPosition.coerceAtLeast(0L)
            durationMs = player.duration.takeIf { it > 0L && it != androidx.media3.common.C.TIME_UNSET } ?: 0L
            isPlaying = player.isPlaying
            if (!userSeeking && durationMs > 0L) sliderPosition = positionMs.toFloat() / durationMs
            if (catalogItemId.isNotBlank() && durationMs > 0L &&
                (kotlin.math.abs(positionMs - lastProgressWriteMs) >= 10_000L || positionMs >= durationMs * 0.9f)
            ) {
                com.dictatoreg.teleconnect.catalog.ViewerLocalState.saveProgress(context, catalogItemId, positionMs, durationMs)
                lastProgressWriteMs = positionMs
            }
            playbackRate = player.playbackParameters.speed
            delay(500L)
        }
    }
    LaunchedEffect(player) {
        delay(60_000L)
        if (player.playbackState == Player.STATE_IDLE || (player.playbackState == Player.STATE_BUFFERING && player.currentPosition == 0L)) {
            playerErrorMessage = "لم تصل بيانات الفيديو من تيليجرام خلال 60 ثانية."
            playerError = true
            onPlaybackError()
        }
    }
    if (isLandscape) {
        Row(Modifier.fillMaxSize().background(Color.Black).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            AndroidView(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                factory = { viewContext -> PlayerView(viewContext).also { view -> view.useController = false; view.player = player } },
                update = { it.player = player }
            )
            Column(Modifier.width(224.dp).fillMaxHeight().padding(start = 10.dp), verticalArrangement = Arrangement.Center) {
                if (playerError) Text(playerErrorMessage ?: "تعذر تشغيل الفيديو.", color = Color(0xFFFF8A8A))
                else if (!isPlaying && durationMs <= 0L) Text("جارٍ جلب الفيديو…", color = Color(0xFFB8C7DC))
                Slider(value = sliderPosition.coerceIn(0f, 1f), onValueChange = { userSeeking = true; sliderPosition = it },
                    onValueChangeFinished = { if (durationMs > 0L) player.seekTo((sliderPosition * durationMs).toLong()); userSeeking = false },
                    enabled = durationMs > 0L)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatTime(positionMs), color = Color.White); Text(formatTime(durationMs), color = Color.White)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)) {
                    Button(onClick = { player.seekTo((player.currentPosition - 10_000L).coerceAtLeast(0L)) }) { Text("-10") }
                    Button(onClick = { if (player.isPlaying) player.pause() else player.play() }) { Text(if (isPlaying) "Ⅱ" else "▶") }
                    Button(onClick = { player.seekTo(player.currentPosition + 10_000L) }) { Text("+10") }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { speedMenuOpen = true }) { Text("${"%.2f".format(playbackRate)}x") }
                    TextButton(onClick = {
                        forcedLandscape = !forcedLandscape
                        activity?.requestedOrientation = if (forcedLandscape) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                            else ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                    }) { Text(if (forcedLandscape) "تلقائي" else "ملء الشاشة") }
                    DropdownMenu(expanded = speedMenuOpen, onDismissRequest = { speedMenuOpen = false }) {
                        listOf(0.5f,0.75f,1f,1.25f,1.5f,1.75f,2f,2.5f,3f).forEach { rate ->
                            DropdownMenuItem(text = { Text("${"%.2f".format(rate)}x") }, onClick = {
                                player.setPlaybackSpeed(rate); playbackRate = rate; speedMenuOpen = false
                            })
                        }
                    }
                }
            }
        }
    } else {
        Column(Modifier.fillMaxSize().background(Color.Black).padding(12.dp), verticalArrangement = Arrangement.Center) {
            AndroidView(
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                factory = { viewContext -> PlayerView(viewContext).also { view -> view.useController = false; view.player = player } },
                update = { it.player = player }
            )
            if (playerError) Text(
                playerErrorMessage ?: "تعذر تشغيل الفيديو من تيليجرام. يمكنك تنزيله وفتحه خارجيًا.",
                color = Color(0xFFFF8A8A)
            )
            else if (!isPlaying && durationMs <= 0L) Text("جارٍ جلب أجزاء الفيديو من تيليجرام…", color = Color(0xFFB8C7DC))
            Spacer(Modifier.height(16.dp))
            Slider(value = sliderPosition.coerceIn(0f, 1f), onValueChange = { userSeeking = true; sliderPosition = it },
                onValueChangeFinished = { if (durationMs > 0L) player.seekTo((sliderPosition * durationMs).toLong()); userSeeking = false },
                enabled = durationMs > 0L)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTime(positionMs), color = Color.White); Text(formatTime(durationMs), color = Color.White)
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
                Button(onClick = { player.seekTo((player.currentPosition - 10_000L).coerceAtLeast(0L)) }) { Text("-10s") }
                Button(onClick = { if (player.isPlaying) player.pause() else player.play() }) { Text(if (isPlaying) "Pause" else "Play") }
                Button(onClick = { player.seekTo(player.currentPosition + 10_000L) }) { Text("+10s") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                TextButton(onClick = { speedMenuOpen = true }) { Text("${"%.2f".format(playbackRate)}x") }
                TextButton(onClick = {
                    forcedLandscape = !forcedLandscape
                    activity?.requestedOrientation = if (forcedLandscape) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                        else ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                }) { Text(if (forcedLandscape) "تلقائي" else "ملء الشاشة") }
                DropdownMenu(expanded = speedMenuOpen, onDismissRequest = { speedMenuOpen = false }) {
                    listOf(0.5f,0.75f,1f,1.25f,1.5f,1.75f,2f,2.5f,3f).forEach { rate ->
                        DropdownMenuItem(text = { Text("${"%.2f".format(rate)}x") }, onClick = {
                            player.setPlaybackSpeed(rate); playbackRate = rate; speedMenuOpen = false
                        })
                    }
                }
            }
        }
    }
}

private fun PlaybackException.failedDecoderName(): String? =
    generateSequence<Throwable>(this) { it.cause }
        .firstNotNullOfOrNull { cause ->
            when (cause) {
                is MediaCodecRenderer.DecoderInitializationException -> cause.codecInfo?.name
                is MediaCodecDecoderException -> cause.codecInfo?.name
                else -> null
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
