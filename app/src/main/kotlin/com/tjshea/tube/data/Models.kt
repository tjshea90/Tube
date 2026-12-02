package com.tjshea.tube.data

import androidx.compose.runtime.Immutable

/** Lightweight, UI-facing models (the extractor's objects are never held by the UI: keeps memory low). */
sealed interface Item {
    val url: String
    val title: String
    val thumb: String?

    @Immutable
    data class Video(
        override val url: String,
        override val title: String,
        override val thumb: String?,
        val id: String,
        val channel: String,
        val channelUrl: String?,
        val durationSec: Long,
        val views: Long,
        val uploaded: String?,
        val isLive: Boolean = false,
        val isShort: Boolean = false,
    ) : Item

    @Immutable
    data class Channel(
        override val url: String,
        override val title: String,
        override val thumb: String?,
        val subscribers: Long,
    ) : Item

    @Immutable
    data class Playlist(
        override val url: String,
        override val title: String,
        override val thumb: String?,
        val count: Long,
        val owner: String?,
    ) : Item
}

@Immutable
data class VideoStreamInfo(
    val url: String,
    val height: Int,
    val width: Int,
    val fps: Int,
    val codec: String,
    val mime: String,
    val bitrate: Int,
    val videoOnly: Boolean,
    val contentLength: Long,
    /** DASH manifest built by the extractor for this progressive stream (NewPipe plays YouTube this way). */
    val manifest: String? = null,
)

@Immutable
data class AudioStreamInfo(
    val url: String,
    val mime: String,
    val codec: String,
    val bitrate: Int,
    val contentLength: Long,
    val trackId: String?,
    val isOriginal: Boolean,
    val manifest: String? = null,
)

@Immutable
data class PlayInfo(
    val id: String,
    val url: String,
    val title: String,
    val channel: String,
    val channelUrl: String?,
    val description: String,
    val views: Long,
    val likes: Long,
    val durationSec: Long,
    val uploaded: String?,
    val thumb: String?,
    val isLive: Boolean,
    val hlsUrl: String?,
    val muxed: List<VideoStreamInfo>,        // audio+video in one file (e.g. 360p / 720p progressive)
    val videoOnly: List<VideoStreamInfo>,    // adaptive video-only
    val audio: List<AudioStreamInfo>,
    val related: List<Item>,
)

/** One page of results plus an opaque cursor for the next page. */
data class Paged<T>(val items: List<T>, val next: Any?, val ctx: Any? = null)
