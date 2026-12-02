package com.tjshea.tube.ui

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import com.tjshea.tube.data.Item
import com.tjshea.tube.data.PlayInfo
import com.tjshea.tube.playback.Playback
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
fun WatchScreen(url: String, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val now by Playback.now.collectAsStateWithLifecycle()
    val player = remember { Playback.player() }
    var fullscreen by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(url) { Playback.open(url) }
    BackHandler { if (fullscreen) fullscreen = false else onBack() }
    FullscreenEffect(fullscreen)
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { Playback.onBackgrounded() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { Playback.onForegrounded() }

    val info = now.info
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 720.dp && maxWidth > maxHeight
        val playerBox: @Composable (Modifier) -> Unit = { m ->
            PlayerBox(player, now, fullscreen, { fullscreen = !fullscreen }, onBack, m)
        }
        when {
            fullscreen -> playerBox(Modifier.fillMaxSize().background(Color.Black))
            wide -> Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1.8f).verticalScroll(rememberScrollState())) {
                    playerBox(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                    info?.let { Details(it, now.error) } ?: StatusLine(now.error, now.loading)
                }
                LazyColumn(Modifier.weight(1f).padding(end = 12.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                    related(info, onOpen)
                }
            }
            else -> LazyColumn(Modifier.fillMaxSize()) {
                item(key = "player") { playerBox(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) }
                item(key = "details") { info?.let { Details(it, now.error) } ?: StatusLine(now.error, now.loading) }
                related(info, onOpen)
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.related(info: PlayInfo?, onOpen: (String) -> Unit) {
    val videos = info?.related?.filterIsInstance<Item.Video>().orEmpty()
    if (videos.isNotEmpty()) item("rh") { Text("Up next", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(16.dp, 12.dp, 16.dp, 4.dp)) }
    items(videos, key = { it.url }, contentType = { "row" }) { v -> VideoRow(v, { onOpen(v.url) }, Modifier.padding(horizontal = 12.dp)) }
}

@Composable
private fun StatusLine(error: String?, loading: Boolean) {
    Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) {
        if (error != null) Text(error, color = MaterialTheme.colorScheme.error) else if (loading) CircularProgressIndicator()
    }
}

@Composable
private fun Details(info: PlayInfo, error: String?) {
    val ctx = LocalContext.current
    var expanded by remember(info.url) { mutableStateOf(false) }
    Column(Modifier.padding(16.dp)) {
        Text(info.title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Text(listOfNotNull(Fmt.views(info.views).takeIf { info.views >= 0 && !info.isLive }, info.uploaded).joinToString(" • "),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(info.channel, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton({
                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, info.url), null))
            }) { Icon(Icons.Filled.Share, "Share") }
        }
        if (error != null) Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 4.dp))
        if (info.description.isNotBlank()) {
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.padding(top = 8.dp).fillMaxWidth().clickable { expanded = !expanded }) {
                Text(info.description, style = MaterialTheme.typography.bodySmall, maxLines = if (expanded) 200 else 3,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(12.dp))
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------------ player

@OptIn(UnstableApi::class)
@Composable
private fun PlayerBox(player: Player, now: com.tjshea.tube.playback.Now, fullscreen: Boolean, onFullscreen: () -> Unit,
                      onBack: () -> Unit, modifier: Modifier) {
    var controls by remember { mutableStateOf(true) }
    var tick by remember { mutableIntStateOf(0) }
    val ps = rememberPlayerState(player)
    LaunchedEffect(controls, ps.playing, tick) { if (controls && ps.playing) { delay(3500); controls = false } }

    Box(modifier.background(Color.Black).clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { controls = !controls; tick++ },
        contentAlignment = Alignment.Center) {
        if (now.audioOnly) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(TubeIcons.Headphones, null, tint = Color.White, modifier = Modifier.size(48.dp))
                Text("Audio only", color = Color.White, modifier = Modifier.padding(top = 8.dp))
            }
        } else {
            val ratio = if (ps.videoSize.width > 0 && ps.videoSize.height > 0)
                ps.videoSize.width * ps.videoSize.pixelWidthHeightRatio / ps.videoSize.height else 16f / 9f
            AndroidView(
                factory = { c -> SurfaceView(c).also { player.setVideoSurfaceView(it) } },
                onRelease = { player.clearVideoSurfaceView(it) },
                modifier = Modifier.then(if (fullscreen) Modifier.fillMaxSize() else Modifier.fillMaxSize())
                    .wrapContentSize().aspectRatio(ratio, matchHeightConstraintsFirst = false),
            )
        }
        if (now.loading || ps.buffering) CircularProgressIndicator(color = Color.White)
        if (controls) Controls(player, now, ps, fullscreen, onFullscreen, onBack)
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun Controls(player: Player, now: com.tjshea.tube.playback.Now, ps: PlayerUi, fullscreen: Boolean,
                     onFullscreen: () -> Unit, onBack: () -> Unit) {
    var qMenu by remember { mutableStateOf(false) }
    var sMenu by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(Color(0x66000000))) {
        IconButton(onBack, Modifier.align(Alignment.TopStart)) { Icon(Icons.Filled.ArrowBack, "Back", tint = Color.White) }
        Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            TextButton({ player.seekTo((player.currentPosition - 10_000).coerceAtLeast(0)) }) { Text("−10", color = Color.White) }
            FilledIconButton({ if (ps.playing) player.pause() else { if (player.playbackState == Player.STATE_ENDED) player.seekTo(0); player.play() } },
                Modifier.size(56.dp)) { Icon(if (ps.playing) TubeIcons.Pause else Icons.Filled.PlayArrow, "Play/Pause") }
            TextButton({ player.seekTo(player.currentPosition + 10_000) }) { Text("+10", color = Color.White) }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 8.dp)) {
            SeekBar(player)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box {
                    TextButton({ sMenu = true }) { Text("${"%.2g".format(ps.speed)}×", color = Color.White) }
                    DropdownMenu(sMenu, { sMenu = false }) {
                        listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { s ->
                            DropdownMenuItem({ Text("${s}×") }, { Playback.setSpeed(s); sMenu = false })
                        }
                    }
                }
                Box {
                    TextButton({ qMenu = true }) { Text(if (now.audioOnly) "Audio" else if (now.playingHeight > 0) "${now.playingHeight}p" else "Auto", color = Color.White) }
                    DropdownMenu(qMenu, { qMenu = false }) {
                        now.heights.forEach { h -> DropdownMenuItem({ Text("${h}p") }, { Playback.setQuality(h); qMenu = false }) }
                        DropdownMenuItem({ Text("Audio only") }, { Playback.setAudioOnly(true); qMenu = false })
                    }
                }
                if (now.audioOnly) TextButton({ Playback.setAudioOnly(false) }) { Text("Show video", color = Color.White) }
                Spacer(Modifier.weight(1f))
                IconButton(onFullscreen) { Icon(if (fullscreen) TubeIcons.FullscreenExit else TubeIcons.Fullscreen, "Fullscreen", tint = Color.White) }
            }
        }
    }
}

/** Position polling lives only here, so the rest of the screen never recomposes on every tick. */
@Composable
private fun SeekBar(player: Player) {
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    var dragging by remember { mutableStateOf(false) }
    var drag by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(player) {
        while (true) {
            if (!dragging) { pos = player.currentPosition; dur = player.duration.takeIf { it != androidx.media3.common.C.TIME_UNSET } ?: 0L }
            delay(500)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(Fmt.ms(if (dragging) (drag * dur).toLong() else pos), color = Color.White, style = MaterialTheme.typography.labelSmall)
        Slider(
            value = if (dragging) drag else if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f,
            onValueChange = { dragging = true; drag = it },
            onValueChangeFinished = { player.seekTo((drag * dur).toLong()); pos = (drag * dur).toLong(); dragging = false },
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        Text(Fmt.ms(dur), color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}

@Stable
class PlayerUi { var playing by mutableStateOf(false); var buffering by mutableStateOf(false)
    var speed by mutableFloatStateOf(1f); var videoSize by mutableStateOf(VideoSize.UNKNOWN) }

@Composable
fun rememberPlayerState(player: Player): PlayerUi {
    val ui = remember(player) { PlayerUi() }
    DisposableEffect(player) {
        fun sync() { ui.playing = player.isPlaying; ui.buffering = player.playbackState == Player.STATE_BUFFERING
            ui.speed = player.playbackParameters.speed; ui.videoSize = player.videoSize }
        val l = object : Player.Listener {
            override fun onEvents(p: Player, e: Player.Events) = sync()
        }
        sync(); player.addListener(l)
        onDispose { player.removeListener(l) }
    }
    return ui
}

@Composable
private fun FullscreenEffect(fullscreen: Boolean) {
    val activity = LocalContext.current as? Activity ?: return
    val view = LocalView.current
    DisposableEffect(fullscreen) {
        val ctl = WindowCompat.getInsetsController(activity.window, view)
        if (fullscreen) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctl.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (fullscreen) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                ctl.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
}
