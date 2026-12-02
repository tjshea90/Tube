package com.tjshea.tube.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.tjshea.tube.net.Http
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper

/**
 * Makes googlevideo.com `/videoplayback` requests look like the real YouTube clients, following NewPipe's
 * `YoutubeHttpDataSource` (read from NewPipe master):
 *  - appends a running `&rn=N` request number (per data-source instance, from 0)
 *  - DASH: sends the byte range as the `&range=a-b` query parameter instead of a `Range` header
 *  - POST with the 2-byte body {0x78, 0x00} and `TE: trailers`
 *  - User-Agent: the visionOS app's UA for `c=VISIONOS` URLs (what extractor v0.27 hands out), else a browser UA
 *  - Origin/Referer/Sec-Fetch-* for WEB-client URLs
 * Other URLs (manifests, HLS playlists) only get the User-Agent.
 */
@UnstableApi
class YoutubeDataSource(
    private val upstream: DataSource,
    private val rangeAsQuery: Boolean,
    private val addRn: Boolean,
) : DataSource {
    private var requestNumber = 0L

    class Factory(
        private val upstream: DataSource.Factory,
        private val rangeAsQuery: Boolean,
        private val addRn: Boolean,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = YoutubeDataSource(upstream.createDataSource(), rangeAsQuery, addRn)
    }

    override fun addTransferListener(transferListener: TransferListener) = upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        val uri = dataSpec.uri
        val playback = uri.path?.startsWith("/videoplayback") == true
        val headers = HashMap(dataSpec.httpRequestHeaders)
        if (!playback) {
            headers["User-Agent"] = Http.UA
            return upstream.open(dataSpec.buildUpon().setHttpRequestHeaders(headers).build())
        }

        var url = uri.toString()
        if (addRn && !url.contains("&rn=")) url += "&rn=${requestNumber++}"
        val spec = dataSpec.buildUpon()
        if (rangeAsQuery && (dataSpec.position != 0L || dataSpec.length != C.LENGTH_UNSET.toLong())) {
            url += "&range=${dataSpec.position}-" + if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.position + dataSpec.length - 1 else ""
            spec.setPosition(0).setLength(C.LENGTH_UNSET.toLong())   // the server now owns the range
        }
        if (YoutubeParsingHelper.isWebStreamingUrl(url)) {
            headers["Origin"] = YOUTUBE; headers["Referer"] = YOUTUBE
            headers["Sec-Fetch-Dest"] = "empty"; headers["Sec-Fetch-Mode"] = "cors"; headers["Sec-Fetch-Site"] = "cross-site"
        }
        headers["TE"] = "trailers"
        headers["User-Agent"] = if (YoutubeParsingHelper.isVisionOsStreamingUrl(url)) YoutubeParsingHelper.getVisionOsUserAgent(null) else Http.UA
        return upstream.open(
            spec.setUri(Uri.parse(url)).setHttpRequestHeaders(headers)
                .setHttpMethod(DataSpec.HTTP_METHOD_POST).setHttpBody(POST_BODY).build())
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = upstream.read(buffer, offset, length)
    override fun getUri(): Uri? = upstream.uri
    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders
    override fun close() = upstream.close()

    private companion object {
        const val YOUTUBE = "https://www.youtube.com"
        val POST_BODY = byteArrayOf(0x78, 0)
    }
}
