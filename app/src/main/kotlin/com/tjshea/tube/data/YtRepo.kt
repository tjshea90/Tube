package com.tjshea.tube.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.kiosk.KioskInfo
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.services.youtube.ItagItem
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeProgressiveDashManifestCreator
import kotlin.math.abs

/** All YouTube access. Pure JVM (no Android APIs) so it can be smoke-tested off-device. */
object YtRepo {
    private val yt get() = ServiceList.YouTube
    @Volatile private var inited = false

    fun init(downloader: Downloader) {
        if (inited) return
        NewPipe.init(downloader, Localization("en", "US"), ContentCountry("US"))
        inited = true
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    suspend fun suggestions(query: String): List<String> =
        if (query.isBlank()) emptyList() else io { yt.suggestionExtractor.suggestionList(query).take(8) }

    suspend fun search(query: String): Paged<Item> = io {
        val handler = yt.searchQHFactory.fromQuery(query, emptyList(), "")
        val info = SearchInfo.getInfo(yt, handler)
        Paged(info.relatedItems.mapNotNull(::map), info.nextPage, handler)
    }

    suspend fun searchMore(prev: Paged<Item>): Paged<Item> = io {
        val handler = prev.ctx as SearchQueryHandler
        val page = SearchInfo.getMoreItems(yt, handler, prev.next as Page)
        Paged(page.items.mapNotNull(::map), page.nextPage, handler)
    }

    /** Home feed: the service's default kiosk (Trending where YouTube still offers it). */
    suspend fun home(): Paged<Item> = io {
        val info = KioskInfo.getInfo(yt, yt.kioskList.getListLinkHandlerFactoryByType(yt.kioskList.defaultKioskId).fromId(yt.kioskList.defaultKioskId).url)
        Paged(info.relatedItems.mapNotNull(::map), info.nextPage)
    }

    suspend fun play(url: String): PlayInfo = io {
        val s = StreamInfo.getInfo(yt, url)
        PlayInfo(
            id = videoId(s.url) ?: videoId(url) ?: "",
            url = s.url,
            title = s.name,
            channel = s.uploaderName.orEmpty(),
            channelUrl = s.uploaderUrl,
            description = s.description?.content.orEmpty(),
            views = s.viewCount,
            likes = s.likeCount,
            durationSec = s.duration,
            uploaded = s.textualUploadDate,
            thumb = pickThumb(s.thumbnails),
            isLive = s.streamType == StreamType.LIVE_STREAM || s.streamType == StreamType.AUDIO_LIVE_STREAM,
            hlsUrl = s.hlsUrl.takeIf { !it.isNullOrBlank() },
            muxed = s.videoStreams.orEmpty().mapNotNull { vs(it, s.duration) },
            videoOnly = s.videoOnlyStreams.orEmpty().mapNotNull { vs(it, s.duration) },
            audio = s.audioStreams.orEmpty().mapNotNull { au(it, s.duration) },
            related = s.relatedItems.orEmpty().mapNotNull(::map),
        )
    }

    // ---- mapping -----------------------------------------------------------------------------------

    private fun map(i: InfoItem): Item? = when (i) {
        is StreamInfoItem -> Item.Video(
            url = i.url, title = i.name, thumb = pickThumb(i.thumbnails),
            id = videoId(i.url).orEmpty(), channel = i.uploaderName.orEmpty(), channelUrl = i.uploaderUrl,
            durationSec = i.duration, views = i.viewCount, uploaded = i.textualUploadDate,
            isLive = i.streamType == StreamType.LIVE_STREAM, isShort = i.isShortFormContent,
        )
        is ChannelInfoItem -> Item.Channel(i.url, i.name, pickThumb(i.thumbnails), i.subscriberCount)
        is PlaylistInfoItem -> Item.Playlist(i.url, i.name, pickThumb(i.thumbnails), i.streamCount, i.uploaderName)
        else -> null
    }

    /** Smallest decent thumbnail (~360 px tall) so image memory stays small. */
    private fun pickThumb(images: List<Image>?): String? =
        images?.minByOrNull { abs(it.height.takeIf { h -> h > 0 }?.minus(360) ?: 9999) }?.url

    private val idRegex = Regex("""(?:[?&]v=|youtu\.be/|/shorts/|/live/|/embed/)([\w-]{11})""")
    fun videoId(url: String?): String? = url?.let { idRegex.find(it)?.groupValues?.get(1) }

    /** DASH manifest for a progressive video-only/audio stream, exactly as NewPipe builds it. Null => fall back to progressive. */
    private fun dash(url: String, item: ItagItem?, durationSec: Long): String? = try {
        if (item == null) null else YoutubeProgressiveDashManifestCreator.fromProgressiveStreamingUrl(url, item, durationSec)
    } catch (e: Exception) { null }

    private fun vs(s: VideoStream, durationSec: Long): VideoStreamInfo? {
        if (!s.isUrl || s.content.isNullOrBlank()) return null
        val delivery = s.deliveryMethod.name
        if (delivery != "PROGRESSIVE_HTTP") return null
        return VideoStreamInfo(
            url = s.content, height = s.height, width = s.width, fps = s.fps,
            codec = s.codec.orEmpty(), mime = s.format?.mimeType.orEmpty(), bitrate = s.bitrate,
            videoOnly = s.isVideoOnly, contentLength = s.itagItem?.contentLength ?: -1,
            manifest = if (s.isVideoOnly) dash(s.content, s.itagItem, durationSec) else null,
        )
    }

    private fun au(s: AudioStream, durationSec: Long): AudioStreamInfo? {
        if (!s.isUrl || s.content.isNullOrBlank()) return null
        if (s.deliveryMethod.name != "PROGRESSIVE_HTTP") return null
        return AudioStreamInfo(
            url = s.content, mime = s.format?.mimeType.orEmpty(), codec = s.codec.orEmpty(),
            bitrate = s.averageBitrate.takeIf { it > 0 } ?: s.bitrate, contentLength = s.itagItem?.contentLength ?: -1,
            trackId = s.audioTrackId, isOriginal = s.audioTrackType?.name.let { it == null || it == "ORIGINAL" },
            manifest = dash(s.content, s.itagItem, durationSec),
        )
    }
}
