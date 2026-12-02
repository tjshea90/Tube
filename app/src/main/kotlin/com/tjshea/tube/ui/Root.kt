package com.tjshea.tube.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import com.tjshea.tube.playback.Playback

sealed interface Route {
    data object Home : Route
    data class Watch(val url: String) : Route
}

/** Hand-rolled back stack: no Navigation library on a 2 GB device. */
class NavState {
    val stack = mutableStateListOf<Route>(Route.Home)
    fun push(r: Route) { if (stack.lastOrNull() != r) stack.add(r) }
    fun watch(url: String) { while (stack.lastOrNull() is Route.Watch) stack.removeAt(stack.lastIndex); stack.add(Route.Watch(url)) }
    fun pop(): Boolean = if (stack.size > 1) { stack.removeAt(stack.lastIndex); true } else false
}

@OptIn(UnstableApi::class)
@Composable
fun TubeRoot(nav: NavState) {
    val home: HomeVm = viewModel()
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        when (val r = nav.stack.last()) {
            Route.Home -> Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                HomeScreen(home, { nav.watch(it) }, Modifier.weight(1f))
                MiniBar { url -> nav.watch(url) }
            }
            is Route.Watch -> Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                WatchScreen(r.url, onBack = { nav.pop() }, onOpen = { nav.watch(it) })
            }
        }
    }
}

/** Shows what is playing when you are on the home screen. Tap to return to the video. */
@OptIn(UnstableApi::class)
@Composable
private fun MiniBar(onOpen: (String) -> Unit) {
    val now by Playback.now.collectAsStateWithLifecycle()
    val info = now.info ?: return
    val ps = rememberPlayerState(remember { Playback.player() })
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth().clickable { onOpen(info.url) }) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(info.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                Text(info.channel, maxLines = 1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val p = Playback.player()
            IconButton({ if (ps.playing) p.pause() else p.play() }) { Icon(if (ps.playing) TubeIcons.Pause else Icons.Filled.PlayArrow, "Play/Pause") }
            IconButton({ Playback.stop() }) { Icon(Icons.Filled.Close, "Close") }
        }
    }
}
