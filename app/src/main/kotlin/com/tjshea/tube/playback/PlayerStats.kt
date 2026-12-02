package com.tjshea.tube.playback

import android.content.Context
import android.media.MediaCodecList
import android.os.Build
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import java.io.IOException

/**
 * Black-box recorder for playback problems. We cannot attach a debugger to the tablet, so the app records what the
 * player does (decoder in use, dropped frames, stalls, load errors) and can show/share it.
 */
@UnstableApi
object PlayerStats : AnalyticsListener {
    private val lines = ArrayDeque<String>()
    @Volatile var videoDecoder: String = "-"
    @Volatile var videoDecoderIsSoftware: Boolean? = null
    @Volatile var audioDecoder: String = "-"
    @Volatile var sourceKind: String = "-"
    @Volatile var loadErrors = 0
    @Volatile var stalls = 0
    private var startedAt = System.currentTimeMillis()

    fun log(msg: String) = synchronized(lines) {
        lines.addLast("%6.1fs %s".format((System.currentTimeMillis() - startedAt) / 1000.0, msg))
        while (lines.size > 80) lines.removeFirst()
    }

    fun newVideo(title: String) { loadErrors = 0; stalls = 0; log("--- open: ${title.take(40)}") }

    private fun stateName(s: Int) = when (s) { Player.STATE_IDLE -> "IDLE"; Player.STATE_BUFFERING -> "BUFFERING"
        Player.STATE_READY -> "READY"; Player.STATE_ENDED -> "ENDED"; else -> "?" }

    override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
        val sw = isSoftware(decoderName)
        videoDecoder = decoderName; videoDecoderIsSoftware = sw
        log("VIDEO DECODER $decoderName -> ${if (sw == true) "SOFTWARE" else if (sw == false) "hardware" else "?"} (init ${initializationDurationMs}ms)")
    }

    override fun onAudioDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
        audioDecoder = decoderName; log("audio decoder $decoderName")
    }

    override fun onVideoInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
        log("video format ${format.width}x${format.height} ${format.frameRate}fps ${format.codecs} ${format.averageBitrate / 1000}k")
    }

    override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
        log("DROPPED $droppedFrames frames in ${elapsedMs}ms")
    }

    override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) {
        if (state == Player.STATE_BUFFERING && eventTime.currentPlaybackPositionMs > 1000) stalls++
        log("state ${stateName(state)} @${eventTime.currentPlaybackPositionMs / 1000}s buffered ${eventTime.totalBufferedDurationMs / 1000}s")
    }

    override fun onPositionDiscontinuity(eventTime: AnalyticsListener.EventTime, oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        if (reason == Player.DISCONTINUITY_REASON_SEEK) log("seek ${oldPosition.positionMs / 1000}s -> ${newPosition.positionMs / 1000}s")
    }

    override fun onRenderedFirstFrame(eventTime: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) { log("first frame rendered") }

    override fun onLoadError(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo, mediaLoadData: MediaLoadData, error: IOException, wasCanceled: Boolean) {
        loadErrors++
        val code = (error as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        log("LOAD ERROR ${error.javaClass.simpleName} http=$code ${error.message?.take(60)} type=${mediaLoadData.dataType}")
    }

    override fun onPlayerError(eventTime: AnalyticsListener.EventTime, error: PlaybackException) {
        log("PLAYER ERROR ${error.errorCodeName}: ${error.message?.take(80)} cause=${error.cause?.javaClass?.simpleName}")
    }

    private fun isSoftware(name: String): Boolean? = try {
        MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.firstOrNull { it.name == name }?.isSoftwareOnly
    } catch (_: Throwable) { null }

    /** Human-readable report to paste/share when something misbehaves. */
    fun report(ctx: Context, player: ExoPlayer?, now: Now): String = buildString {
        appendLine("Tube debug report")
        appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}) hw=${Build.HARDWARE} board=${Build.BOARD}")
        appendLine("android: ${Build.VERSION.RELEASE} sdk ${Build.VERSION.SDK_INT}  abis=${Build.SUPPORTED_ABIS.joinToString()}")
        appendLine("settings: maxHeight=${Prefs.maxHeight} tunneling=${Prefs.tunneling} surfaceWorkaround=${Prefs.surfaceWorkaround} hwOnly=${Prefs.hwDecoderOnly}")
        appendLine("video: ${now.info?.title?.take(50)}  playing=${now.playingHeight}p audioOnly=${now.audioOnly} source=$sourceKind")
        appendLine("video decoder: $videoDecoder (software=${videoDecoderIsSoftware})  audio decoder: $audioDecoder")
        if (player != null) {
            val c = player.videoDecoderCounters?.also { it.ensureUpdated() }
            appendLine("position=${player.currentPosition / 1000}s buffered=${player.totalBufferedDuration / 1000}s state=${stateName(player.playbackState)} " +
                "rendered=${c?.renderedOutputBufferCount} dropped=${c?.droppedBufferCount} skipped=${c?.skippedOutputBufferCount} maxConsecutiveDropped=${c?.maxConsecutiveDroppedBufferCount}")
        }
        appendLine("loadErrors=$loadErrors stalls=$stalls error=${now.error}")
        appendLine("H.264 decoders on this device:")
        try {
            MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.filter { !it.isEncoder && "video/avc" in it.supportedTypes }.forEach {
                val v = it.getCapabilitiesForType("video/avc").videoCapabilities
                appendLine("  ${it.name} hw=${it.isHardwareAccelerated} swOnly=${it.isSoftwareOnly} max=${v?.supportedWidths?.upper}x${v?.supportedHeights?.upper} " +
                    "720p30=${v?.areSizeAndRateSupported(1280, 720, 30.0)} 1080p30=${v?.areSizeAndRateSupported(1920, 1080, 30.0)}")
            }
        } catch (e: Throwable) { appendLine("  (codec list failed: $e)") }
        appendLine("--- last events ---")
        synchronized(lines) { lines.forEach { appendLine(it) } }
    }
}
