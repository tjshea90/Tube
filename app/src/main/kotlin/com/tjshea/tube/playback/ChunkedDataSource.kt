package com.tjshea.tube.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener

/**
 * YouTube's CDN throttles any request that is not a SMALL bounded range to ~0.25 MB/s (measured live: open-ended and
 * whole-file ranges = 0.24 MB/s, 6 MB bounded ranges = 5-12 MB/s). ExoPlayer normally asks for open-ended ranges, so this
 * wrapper turns every read into back-to-back bounded chunk requests, transparently to the player.
 */
@UnstableApi
class ChunkedDataSource(private val upstream: DataSource, private val chunk: Long = CHUNK_BYTES) : DataSource {
    private val unset = C.LENGTH_UNSET.toLong()
    private var spec: DataSpec? = null
    private var nextPos = 0L
    private var endPos = unset        // exclusive absolute end requested by the caller (or unset)
    private var chunkEnd = 0L
    private var total = unset         // total resource size, from clen= in the URL or Content-Range
    private var upstreamOpen = false

    override fun addTransferListener(transferListener: TransferListener) = upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        nextPos = dataSpec.position
        endPos = if (dataSpec.length == unset) unset else dataSpec.position + dataSpec.length
        total = dataSpec.uri.getQueryParameter("clen")?.toLongOrNull() ?: unset
        openChunk()
        val end = if (endPos != unset) endPos else total
        return if (end == unset) unset else end - dataSpec.position
    }

    private fun openChunk() {
        val s = spec!!
        var end = nextPos + chunk
        if (endPos != unset) end = minOf(end, endPos)
        if (total != unset) end = minOf(end, total)
        if (end <= nextPos) { upstreamOpen = false; return }   // nothing left
        upstream.open(s.buildUpon().setPosition(nextPos).setLength(end - nextPos).build())
        upstreamOpen = true
        chunkEnd = end
        if (total == unset) {
            upstream.responseHeaders.entries.firstOrNull { it.key.equals("Content-Range", true) }
                ?.value?.firstOrNull()?.substringAfterLast('/')?.toLongOrNull()?.let { total = it }
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        while (true) {
            if (!upstreamOpen) return C.RESULT_END_OF_INPUT
            val n = upstream.read(buffer, offset, length)
            if (n != C.RESULT_END_OF_INPUT) { nextPos += n; return n }
            upstream.close(); upstreamOpen = false
            val finalEnd = if (endPos != unset) endPos else total
            if (finalEnd != unset && nextPos >= finalEnd) return C.RESULT_END_OF_INPUT
            if (nextPos < chunkEnd) return C.RESULT_END_OF_INPUT   // server ended early => real EOF
            if (finalEnd == unset) return C.RESULT_END_OF_INPUT    // unknown size and a chunk ended: be safe
            openChunk()
        }
    }

    override fun getUri(): Uri? = upstream.uri
    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders
    override fun close() { if (upstreamOpen) upstream.close(); upstreamOpen = false }

    companion object { const val CHUNK_BYTES = 4L * 1024 * 1024 }
}
