package com.sonora.tv.player

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.sonora.tv.data.MusicTrack
import com.sonora.tv.data.NetworkClient

/** ExoPlayer with small buffers and per-track OkHttp headers for authenticated remote streams. */
class PlaybackController(context: Context, private val callbacks: Callbacks) {
    interface Callbacks {
        fun onPlayingChanged(playing: Boolean)
        fun onEnded()
        fun onPlayerError(message: String)
    }

    private val loadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(10_000, 30_000, 1_500, 3_500)
        .setTargetBufferBytes(4 * 1024 * 1024)
        .setPrioritizeTimeOverSizeThresholds(true)
        .build()

    val player: ExoPlayer = ExoPlayer.Builder(context.applicationContext)
        .setLoadControl(loadControl)
        .build().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true,
            )
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) = callbacks.onPlayingChanged(isPlaying)
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED) callbacks.onEnded()
                }
                override fun onPlayerError(error: PlaybackException) {
                    callbacks.onPlayerError(error.message ?: "Playback failed. Check the source and network.")
                }
            })
        }

    fun play(track: MusicTrack, requestHeaders: Map<String, String>) {
        val dataSource = OkHttpDataSource.Factory(NetworkClient.client)
            .setDefaultRequestProperties(requestHeaders)
        val sourceFactory = DefaultMediaSourceFactory(dataSource)
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .build()
        val item = MediaItem.Builder()
            .setUri(track.sourcePath)
            .setMimeType(track.mimeType)
            .setMediaMetadata(metadata)
            .build()
        player.setMediaSource(sourceFactory.createMediaSource(item))
        player.prepare()
        player.playWhenReady = true
    }

    fun togglePlayPause() {
        if (player.isPlaying || player.playWhenReady) player.pause() else player.play()
    }

    fun seekTo(positionMs: Long) = player.seekTo(positionMs.coerceAtLeast(0L))
    fun currentPosition(): Long = player.currentPosition.coerceAtLeast(0L)
    fun duration(): Long = player.duration.takeIf { it > 0L } ?: 0L
    fun release() = player.release()
}
