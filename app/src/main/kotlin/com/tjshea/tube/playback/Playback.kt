package com.tjshea.tube.playback

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import com.tjshea.tube.data.Item
import com.tjshea.tube.data.PlayInfo
import com.tjshea.tube.data.YtRepo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

/** What the UI shows about the current video. */
data class Now(
    val url: String? = null,
    val info: PlayInfo? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val heights: List<Int> = emptyList(),
    val maxHeight: Int = 720,
    val playingHeight: Int = 0,
    val audioOnly: Boolean = false,
    val sourceKind: String = "-",
)

/**
 * Process-wide playback controller. It outlives the Activity so background playback keeps recovering from
 * expired stream URLs (they last ~6 h) and can autoplay the next video with the screen off.
 */
@UnstableApi
object Playback : Player.Listener {
    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _now = MutableStateFlow(Now())
    val now: StateFlow<Now> = _now
    private var job: Job? = null
    private var retries = 0
    private const val VP9 = false     // MT8168: only H.264 is assumed hardware-decodable

    fun init(ctx: Context) { app = ctx.applicationContext }
    fun player() = PlayerHub.get(app)

    /** Start (or keep) playing [url]. A no-op if it is already the loaded video. */
    fun open(url: String, startMs: Long = 0L, force: Boolean = false) {
        val cur = _now.value
        if (!force && (cur.url == url || cur.info?.url == url) && (cur.info != null || cur.loading)) return
        job?.cancel()
        retries = 0
        _now.value = Now(url = url, loading = true, maxHeight = Prefs.maxHeight)
        val pl = player(); pl.removeListener(this); pl.addListener(this)
        job = scope.launch {
            try { val info = YtRepo.play(url); PlayerStats.newVideo(info.title); begin(info, startMs) }
            catch (c: CancellationException) { throw c }
            catch (e: Throwable) { _now.update { it.copy(loading = false, error = friendly(e)) } }
        }
    }

    private fun begin(info: PlayInfo, startMs: Long) {
        val st = _now.value
        val plan = StreamPicker.plan(info, st.maxHeight, VP9, st.audioOnly)
        val built = PlayerHub.buildSource(info, plan)
        if (built == null) { _now.update { it.copy(loading = false, error = "No playable stream found") }; return }
        val pl = player()
        PlayerHub.setTunneling(Prefs.tunneling)
        PlayerStats.sourceKind = built.kind
        PlayerStats.log("play ${plan.video?.height ?: 0}p ${plan.video?.codec?.take(9) ?: "-"} ${plan.video?.fps ?: 0}fps + audio ${plan.audio?.bitrate ?: 0}k via ${built.kind} " +
            "tunneling=${Prefs.tunneling} surfaceWA=${Prefs.surfaceWorkaround} hwOnly=${Prefs.hwDecoderOnly}")
        pl.setMediaSource(built.source, if (startMs > 0) startMs else C.TIME_UNSET)
        pl.setPlaybackSpeed(Prefs.speed)
        pl.prepare()
        pl.playWhenReady = true
        _now.value = st.copy(info = info, loading = false, error = null,
            heights = StreamPicker.heights(info, VP9), playingHeight = plan.video?.height ?: 0, sourceKind = built.kind)
    }

    fun setQuality(height: Int) {
        Prefs.maxHeight = height
        val info = _now.value.info ?: return
        _now.update { it.copy(maxHeight = height, audioOnly = false) }
        begin(info, player().currentPosition)
    }

    fun setAudioOnly(on: Boolean) {
        val info = _now.value.info ?: return
        _now.update { it.copy(audioOnly = on) }
        begin(info, player().currentPosition)
    }

    /** Re-apply playback settings (tunneling / decoder workarounds): rebuilds the source at the current position. */
    fun reload() {
        val info = _now.value.info ?: return
        begin(info, player().currentPosition)
    }

    fun setSpeed(s: Float) { Prefs.speed = s; PlayerHub.peek()?.setPlaybackSpeed(s) }

    /** Screen off / app in background: stop decoding video (saves CPU+data) but keep the audio going. */
    fun onBackgrounded() {
        val pl = PlayerHub.peek() ?: return
        if (!Prefs.backgroundPlay) { pl.pause(); return }
        pl.trackSelectionParameters = pl.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build()
    }

    fun onForegrounded() {
        val pl = PlayerHub.peek() ?: return
        pl.trackSelectionParameters = pl.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false).build()
    }

    fun stop() {
        job?.cancel()
        PlayerHub.peek()?.run { stop(); clearMediaItems() }
        _now.value = Now(maxHeight = Prefs.maxHeight)
    }

    // ---- Player.Listener -------------------------------------------------------------------------------------

    override fun onPlayerError(error: PlaybackException) {
        val cause = error.cause
        val expired = (cause is HttpDataSource.InvalidResponseCodeException && cause.responseCode in intArrayOf(403, 404, 410)) ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
        val info = _now.value.info
        if (expired && info != null && retries < 2) {
            retries++
            val pos = player().currentPosition
            job?.cancel()
            job = scope.launch {   // stream URL expired: re-extract and resume where we were
                try { begin(YtRepo.play(info.url), pos) }
                catch (c: CancellationException) { throw c }
                catch (e: Throwable) { _now.update { it.copy(error = friendly(e)) } }
            }
        } else {
            _now.update { it.copy(error = "Playback error: ${error.errorCodeName}") }
        }
    }

    override fun onPlaybackStateChanged(state: Int) {
        if (state == Player.STATE_READY) { retries = 0; _now.update { if (it.error != null) it.copy(error = null) else it } }
        if (state == Player.STATE_ENDED && Prefs.autoplayNext) {
            val next = _now.value.info?.related?.firstOrNull { it is Item.Video && !it.isLive } as? Item.Video ?: return
            open(next.url)
        }
    }

    private fun friendly(e: Throwable): String = when {
        e is IOException -> "No connection — check your network"
        e.javaClass.simpleName.contains("Age") -> "This video is age-restricted"
        e.javaClass.simpleName.contains("Geographic") -> "Not available in your country"
        e.javaClass.simpleName.contains("Private") -> "This video is private"
        e.javaClass.simpleName.contains("ReCaptcha") -> "YouTube is asking for a captcha — try again later"
        e.javaClass.simpleName.contains("ContentNotAvailable") -> e.message ?: "This video is unavailable"
        else -> e.message?.take(160) ?: e.javaClass.simpleName
    }
}
