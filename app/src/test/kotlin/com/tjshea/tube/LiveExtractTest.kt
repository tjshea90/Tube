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
}
