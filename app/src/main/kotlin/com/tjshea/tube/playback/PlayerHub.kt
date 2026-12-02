package com.tjshea.tube.playback

import android.content.Context
import android.net.Uri
import android.os.Handler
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
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.DefaultDashChunkSource
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import com.tjshea.tube.data.PlayInfo
import com.tjshea.tube.net.Http
import java.io.ByteArrayInputStream

/** Process-wide single ExoPlayer, shared by the UI and the MediaSession service. Tuned for 2 GB RAM. */
@UnstableApi
object PlayerHub {
    @Volatile private var p: ExoPlayer? = null
    @Volatile private var trackSelector: DefaultTrackSelector? = null

    /** Hardware-synchronised A/V. Takes effect when the source is (re)prepared. */
    fun setTunneling(on: Boolean) { trackSelector?.let { it.setParameters(it.buildUponParameters().setTunnelingEnabled(on)) } }

    fun get(ctx: Context): ExoPlayer = p ?: synchronized(this) { p ?: create(ctx.applicationContext).also { p = it } }
    fun peek(): ExoPlayer? = p
    fun release() { synchronized(this) { p?.release(); p = null } }

    private fun create(ctx: Context): ExoPlayer {
        val load = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 40_000, 1_500, 3_000)
            .setTargetBufferBytes(24 * 1024 * 1024)            // default is ~125 MB for video: far too much for 2 GB
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()

        // Settings are read at the moment a codec is created, so toggles apply live (after Playback.reload()).
        val selector = MediaCodecSelector { mime, secure, tunneling ->
            val all = MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
            if (Prefs.hwDecoderOnly && mime.startsWith("video/")) all.filter { it.hardwareAccelerated && !it.softwareOnly } else all
        }
        val renderers = object : DefaultRenderersFactory(ctx) {
            override fun buildVideoRenderers(
                context: Context, extensionRendererMode: Int, mediaCodecSelector: MediaCodecSelector,
                enableDecoderFallback: Boolean, eventHandler: Handler, eventListener: VideoRendererEventListener,
                allowedVideoJoiningTimeMs: Long, out: ArrayList<Renderer>,
            ) {
                out.add(object : MediaCodecVideoRenderer(
                    Builder(context).setCodecAdapterFactory(codecAdapterFactory).setMediaCodecSelector(mediaCodecSelector)
                        .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs).setEnableDecoderFallback(enableDecoderFallback)
                        .setEventHandler(eventHandler).setEventListener(eventListener)
                        .setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY)
                ) {
                    // NewPipe's "always use ExoPlayer's setOutputSurface workaround": release+recreate the codec when the
                    // output surface changes (fixes freezes on many MediaTek devices).
                    override fun codecNeedsSetOutputSurfaceWorkaround(name: String): Boolean =
                        Prefs.surfaceWorkaround || super.codecNeedsSetOutputSurfaceWorkaround(name)
                })
            }
        }.setEnableDecoderFallback(true).setMediaCodecSelector(selector)

        val ts = DefaultTrackSelector(ctx).also { trackSelector = it }
        return ExoPlayer.Builder(ctx, renderers)
            .setTrackSelector(ts)
            .setLoadControl(load)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setUsePlatformDiagnostics(false)
            .build().also {
                // Inexact seeks snap to the nearest keyframe: instant on a slow decoder (EXACT must decode up to the target).
                it.setSeekParameters(SeekParameters.CLOSEST_SYNC)
                it.addAnalyticsListener(PlayerStats)
            }
    }

    // ---- data sources ---------------------------------------------------------------------------------------------
    private val ok by lazy { OkHttpDataSource.Factory(Http.client) }           // UA is set per request by YoutubeDataSource
    private val ytDash by lazy { YoutubeDataSource.Factory(ok, rangeAsQuery = true, addRn = true) }
    private val ytHls by lazy { YoutubeDataSource.Factory(ok, rangeAsQuery = false, addRn = false) }
    /** Progressive fallback: bounded 4 MB chunks (open-ended ranges are throttled by the CDN). */
    private val ytProgressive by lazy {
        DataSource.Factory { ChunkedDataSource(YoutubeDataSource(ok.createDataSource(), rangeAsQuery = false, addRn = true)) }
    }

    class Built(val source: MediaSource, val kind: String)

    fun buildSource(info: PlayInfo, plan: StreamPicker.Plan): Built? {
        val meta = MediaMetadata.Builder().setTitle(info.title).setArtist(info.channel).setArtworkUri(info.thumb?.toUri()).build()
        fun item(url: String) = MediaItem.Builder().setUri(url).setMediaId(info.id).setMediaMetadata(meta).build()

        if (info.isLive && info.hlsUrl != null) {
            return Built(HlsMediaSource.Factory(ytHls).createMediaSource(item(info.hlsUrl)), "HLS")
        }
        fun adaptive(url: String, manifest: String?): Pair<MediaSource, String> {
            if (manifest != null) try {
                val dash = DashManifestParser().parse(Uri.parse(url), ByteArrayInputStream(manifest.toByteArray()))
                return DashMediaSource.Factory(DefaultDashChunkSource.Factory(ytDash), ytDash).createMediaSource(dash, item(url)) to "DASH"
            } catch (e: Exception) { PlayerStats.log("DASH manifest failed ($e) -> progressive fallback") }
            return ProgressiveMediaSource.Factory(ytProgressive).createMediaSource(item(url)) to "PROG"
        }
        val v = plan.video?.let { if (it.videoOnly) adaptive(it.url, it.manifest)
            else ProgressiveMediaSource.Factory(ytProgressive).createMediaSource(item(it.url)) to "PROG(muxed)" }
        val a = plan.audio?.let { adaptive(it.url, it.manifest) }
        return when {
            v != null && a != null -> Built(MergingMediaSource(v.first, a.first), "${v.second}+${a.second}")
            v != null -> Built(v.first, v.second)
            a != null -> Built(a.first, a.second + "(audio)")
            else -> null
        }
    }
}
