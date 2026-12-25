package com.dictatoreg.teleconnect.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

data class PlayerTrack(val id: Int, val name: String)

class LibVlcPlaybackController(context: Context) {
    private val libVlc = LibVLC(
        context.applicationContext,
        arrayListOf("--audio-time-stretch", "--network-caching=2500", "--avcodec-hw=any", "--no-video-title-show")
    )
    private val mediaPlayer = MediaPlayer(libVlc)
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var onPlaybackError: (() -> Unit)? = null
    private var attached = false
    private var released = false

    init {
        mediaPlayer.setEventListener(object : MediaPlayer.EventListener {
            override fun onEvent(event: MediaPlayer.Event) {
                if (event.type == MediaPlayer.Event.EncounteredError) {
                    mainHandler.post { onPlaybackError?.invoke() }
                }
            }
        })
    }

    fun setOnPlaybackError(listener: (() -> Unit)?) { onPlaybackError = listener }

    fun attach(layout: VLCVideoLayout) {
        check(!released) { "Player has already been released" }
        if (!attached) {
            mediaPlayer.attachViews(layout, null, false, false)
            attached = true
        }
    }

    fun play(uri: Uri) {
        check(!released) { "Player has already been released" }
        val media = Media(libVlc, uri)
        media.setHWDecoderEnabled(true, false)
        media.addOption(":network-caching=2500")
        media.addOption(":http-reconnect")
        mediaPlayer.media = media
        media.release()
        mediaPlayer.play()
    }

    fun pause() { if (!released && mediaPlayer.isPlaying) mediaPlayer.pause() }
    fun resume() { if (!released && !mediaPlayer.isPlaying) mediaPlayer.play() }
    fun togglePlayback() { if (isPlaying()) pause() else resume() }
    fun isPlaying(): Boolean = !released && mediaPlayer.isPlaying
    fun positionMs(): Long = if (released) 0L else mediaPlayer.time.coerceAtLeast(0L)
    fun durationMs(): Long = if (released) 0L else mediaPlayer.length.coerceAtLeast(0L)

    fun seekTo(positionMs: Long) {
        if (!released && durationMs() > 0L) mediaPlayer.time = positionMs.coerceIn(0L, durationMs())
    }

    fun audioTracks(): List<PlayerTrack> = if (released) emptyList() else mediaPlayer.audioTracks?.map {
        PlayerTrack(it.id, it.name?.takeIf(String::isNotBlank) ?: "Audio \${it.id}")
    }.orEmpty()

    fun subtitleTracks(): List<PlayerTrack> = if (released) emptyList() else mediaPlayer.spuTracks?.map {
        PlayerTrack(it.id, it.name?.takeIf(String::isNotBlank) ?: "Subtitle \${it.id}")
    }.orEmpty()

    fun selectAudioTrack(trackId: Int) { if (!released) mediaPlayer.setAudioTrack(trackId) }
    fun selectSubtitleTrack(trackId: Int) { if (!released) mediaPlayer.setSpuTrack(trackId) }
    fun setPlaybackRate(rate: Float) { if (!released && rate in 0.25f..4f) mediaPlayer.setRate(rate) }
    fun playbackRate(): Float = if (released) 1f else mediaPlayer.rate
    fun setSubtitleDelayMs(delayMs: Long) { if (!released) mediaPlayer.setSpuDelay(delayMs * 1000L) }
    fun subtitleDelayMs(): Long = if (released) 0L else mediaPlayer.spuDelay / 1000L

    fun release() {
        if (released) return
        released = true
        onPlaybackError = null
        runCatching { mediaPlayer.stop() }
        if (attached) runCatching { mediaPlayer.detachViews() }
        runCatching { mediaPlayer.release() }
        runCatching { libVlc.release() }
    }
}
