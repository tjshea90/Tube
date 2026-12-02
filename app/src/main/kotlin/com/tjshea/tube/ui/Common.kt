package com.tjshea.tube.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.tjshea.tube.data.Item

private fun meta(v: Item.Video): String =
    listOfNotNull(v.channel.takeIf { it.isNotBlank() }, Fmt.views(v.views).takeIf { v.views >= 0 && !v.isLive },
        "LIVE".takeIf { v.isLive }, v.uploaded?.takeIf { it.isNotBlank() }).joinToString(" • ")

@Composable
fun Thumb(url: String?, duration: Long, isLive: Boolean, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        val badge = when { isLive -> "LIVE"; duration > 0 -> Fmt.duration(duration); else -> null }
        if (badge != null) Text(
            badge, color = Color.White, fontSize = 11.sp,
            modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(4.dp))
                .background(if (isLive) Color(0xCCE53935) else Color(0xCC000000)).padding(horizontal = 5.dp, vertical = 1.dp))
    }
}

/** Big card for the grid. */
@Composable
fun VideoCard(v: Item.Video, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(bottom = 6.dp)) {
        Thumb(v.thumb, v.durationSec, v.isLive, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
        Text(v.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp, start = 2.dp, end = 2.dp))
        Text(meta(v), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp))
    }
}

/** Compact row for related videos. */
@Composable
fun VideoRow(v: Item.Video, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 4.dp)) {
        Thumb(v.thumb, v.durationSec, v.isLive, Modifier.width(150.dp).aspectRatio(16f / 9f))
        Column(Modifier.padding(start = 10.dp).weight(1f)) {
            Text(v.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(meta(v), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
fun Loading(modifier: Modifier = Modifier) =
    Box(modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }

@Composable
fun ErrorView(message: String, onRetry: (() -> Unit)?, modifier: Modifier = Modifier) =
    Column(modifier.fillMaxSize().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Text(message, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (onRetry != null) Button(onRetry, Modifier.padding(top = 16.dp)) { Text("Retry") }
    }
