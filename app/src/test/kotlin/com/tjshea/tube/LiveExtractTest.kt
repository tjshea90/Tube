package com.tjshea.tube

import com.tjshea.tube.data.YtRepo
import com.tjshea.tube.net.Http
import com.tjshea.tube.net.OkDownloader
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** Hits real YouTube. Run with:  ./gradlew :app:testDebugUnitTest -Plive=true --tests '*LiveExtractTest*' -i */
class LiveExtractTest {
    @Before fun setUp() {
        assumeTrue("live tests off (pass -Plive=true)", System.getProperty("live") == "true")
        YtRepo.init(OkDownloader())
    }

    @Test fun search_returns_videos() = runBlocking {
        val t = System.currentTimeMillis()
        val r = YtRepo.search("lofi hip hop")
        println("SEARCH: ${r.items.size} items in ${System.currentTimeMillis() - t} ms; first=${r.items.firstOrNull()?.title}")
        assertTrue(r.items.isNotEmpty())
    }

    @Test fun suggestions_work() = runBlocking {
        val s = YtRepo.suggestions("android")
        println("SUGGEST: $s")
        assertTrue(s.isNotEmpty())
    }

    @Test fun home_feed() = runBlocking {
        val r = runCatching { YtRepo.home() }
        println("HOME: ${r.map { it.items.size }} ${r.exceptionOrNull()}")
        // Trending may no longer exist on YouTube; this test only reports, the app falls back to search.
    }

    @Test fun stream_urls_resolve_and_download() = runBlocking {
        val t = System.currentTimeMillis()
        val p = YtRepo.play("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        println("PLAY: '${p.title}' in ${System.currentTimeMillis() - t} ms; muxed=${p.muxed.map { it.height }} " +
            "videoOnly=${p.videoOnly.map { "${it.height}p/${it.codec.take(4)}" }} audio=${p.audio.map { "${it.mime}/${it.bitrate}" }}")
        assertTrue("no audio streams", p.audio.isNotEmpty())
        assertTrue("no video streams", p.muxed.isNotEmpty() || p.videoOnly.isNotEmpty())
        val aud = p.audio.first()
        val req = Request.Builder().url(aud.url).header("Range", "bytes=0-65535").header("User-Agent", Http.UA).build()
        Http.client.newCall(req).execute().use { r ->
            val n = r.body.bytes().size
            println("AUDIO RANGE GET: HTTP ${r.code}, $n bytes")
            assertTrue("audio stream not fetchable: HTTP ${r.code}", r.code == 200 || r.code == 206)
            assertTrue(n > 1000)
        }
        val vid = (p.videoOnly + p.muxed).first()
        val vreq = Request.Builder().url(vid.url).header("Range", "bytes=0-65535").header("User-Agent", Http.UA).build()
        Http.client.newCall(vreq).execute().use { r ->
            println("VIDEO RANGE GET (${vid.height}p ${vid.codec}): HTTP ${r.code}, ${r.body.bytes().size} bytes")
            assertTrue(r.code == 200 || r.code == 206)
        }
    }

    /** Is the CDN throttling plain Range requests? Prints MB/s for a header-range vs a `&range=` query-range fetch. */
    @Test fun cdn_throughput() = runBlocking {
        val p = YtRepo.play("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        val v = p.videoOnly.first { it.codec.startsWith("avc1") && it.height == 720 }
        val n = 6_000_000L
        fun fetch(label: String, url: String, header: String?) {
            val rb = Request.Builder().url(url).header("User-Agent", Http.UA)
            if (header != null) rb.header("Range", header)
            val t = System.nanoTime()
            Http.client.newCall(rb.build()).execute().use { r ->
                var total = 0L; val buf = ByteArray(65536); val src = r.body.byteStream()
                while (total < n) { val k = src.read(buf); if (k < 0) break; total += k }
                val sec = (System.nanoTime() - t) / 1e9
                println("THROUGHPUT $label: HTTP ${r.code} ${total / 1_000_000.0} MB in ${"%.2f".format(sec)} s = ${"%.2f".format(total / 1e6 / sec)} MB/s")
            }
        }
        fetch("header-range", v.url, "bytes=0-${n - 1}")
        fetch("query-range ", v.url + "&range=0-${n - 1}", null)
        fetch("no-range    ", v.url, null)
    }

    @Test fun cdn_open_ended_ranges() = runBlocking {
        val p = YtRepo.play("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        val v = p.videoOnly.first { it.codec.startsWith("avc1") && it.height == 720 }
        val clen = Regex("[?&]clen=(\\d+)").find(v.url)?.groupValues?.get(1)?.toLong() ?: v.contentLength
        println("CLEN url=${Regex("[?&]clen=(\\d+)").find(v.url)?.groupValues?.get(1)} itag=${v.contentLength}")
        val n = 6_000_000L
        fun fetch(label: String, header: String) {
            val t = System.nanoTime()
            Http.client.newCall(Request.Builder().url(v.url).header("User-Agent", Http.UA).header("Range", header).build()).execute().use { r ->
                var total = 0L; val buf = ByteArray(65536); val src = r.body.byteStream()
                while (total < n) { val k = src.read(buf); if (k < 0) break; total += k }
                val sec = (System.nanoTime() - t) / 1e9
                println("OPENRANGE $label [$header]: HTTP ${r.code} ${total / 1e6} MB in ${"%.2f".format(sec)} s = ${"%.2f".format(total / 1e6 / sec)} MB/s")
            }
        }
        fetch("open-ended ", "bytes=0-")
        fetch("full-bounded", "bytes=0-${clen - 1}")
        fetch("mid-open    ", "bytes=3000000-")
    }
}
