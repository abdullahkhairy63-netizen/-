package com.dictatoreg.teleconnect.player

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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

class PlayerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val rawUri = intent.getStringExtra(EXTRA_MEDIA_URI)
        if (rawUri.isNullOrBlank()) {
            finish()
            return
        }
        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color.Black,
                    contentColor = Color.White
                ) {
                    LibVlcPlayerScreen(Uri.parse(rawUri))
                }
            }
        }
    }

    companion object {
        const val EXTRA_MEDIA_URI = "com.dictatoreg.teleconnect.player.MEDIA_URI"
    }
}

@androidx.compose.runtime.Composable
private fun LibVlcPlayerScreen(mediaUri: Uri) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val controller = remember { LibVlcPlaybackController(context) }
    var isPlaying by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var sliderPosition by remember { mutableFloatStateOf(0f) }
    var userSeeking by remember { mutableStateOf(false) }

    DisposableEffect(controller, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> controller.pause()
                Lifecycle.Event.ON_RESUME -> if (isPlaying) controller.resume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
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
            delay(500)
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
                    controller.play(mediaUri)
                }
            }
        )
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
        Spacer(Modifier.height(12.dp))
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
