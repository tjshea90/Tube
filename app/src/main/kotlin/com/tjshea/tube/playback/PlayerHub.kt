package com.tjshea.tube.playback

import android.content.Context
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.tjshea.tube.data.PlayInfo
import com.tjshea.tube.net.Http

/** Process-wide single ExoPlayer, shared by the UI and the MediaSession service. Tuned for 2 GB RAM. */
@UnstableApi
object PlayerHub {
    @Volatile private var p: ExoPlayer? = null

    fun get(ctx: Context): ExoPlayer = p ?: synchronized(this) { p ?: create(ctx.applicationContext).also { p = it } }
    fun peek(): ExoPlayer? = p
    fun release() { synchronized(this) { p?.release(); p = null } }

    private fun create(ctx: Context): ExoPlayer {
        val load = DefaultLoadControl.Builder()
            .setBufferDurationsMs(20_000, 45_000, 1_500, 4_000)
            .setTargetBufferBytes(24 * 1024 * 1024)            // default is ~125 MB for video: far too much for 2 GB
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
        return ExoPlayer.Builder(ctx, DefaultRenderersFactory(ctx).setEnableDecoderFallback(true))
            .setLoadControl(load)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
    }

    private val okFactory by lazy { OkHttpDataSource.Factory(Http.client).setUserAgent(Http.UA) }
    private val chunked = DataSource.Factory { ChunkedDataSource(okFactory.createDataSource()) }

    fun buildSource(info: PlayInfo, plan: StreamPicker.Plan): MediaSource? {
        val meta = MediaMetadata.Builder().setTitle(info.title).setArtist(info.channel)
            .setArtworkUri(info.thumb?.toUri()).build()
        fun item(url: String) = MediaItem.Builder().setUri(url).setMediaId(info.id).setMediaMetadata(meta).build()
        if (info.isLive && info.hlsUrl != null) return HlsMediaSource.Factory(okFactory).createMediaSource(item(info.hlsUrl))
        val v = plan.video?.let { ProgressiveMediaSource.Factory(chunked).createMediaSource(item(it.url)) }
        val a = plan.audio?.let { ProgressiveMediaSource.Factory(chunked).createMediaSource(item(it.url)) }
        return when {
            v != null && a != null -> MergingMediaSource(v, a)
            v != null -> v
            else -> a
        }
    }
}
