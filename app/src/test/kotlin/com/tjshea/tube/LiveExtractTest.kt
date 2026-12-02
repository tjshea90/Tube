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

    /**
     * Reproduces "plays then freezes": reads video+audio the way the player does (sequential bounded chunks, both
     * streams at once) and prints per-chunk speed. Shows whether later chunks get throttled / rejected.
     */
    @Test fun cdn_sequential_chunks() = runBlocking {
        val ids = listOf("dQw4w9WgXcQ", "9bZkp7q19f0", "kJQP7kiw5Fk")
        for (id in ids) {
            val p = YtRepo.play("https://www.youtube.com/watch?v=$id")
            val plan = com.tjshea.tube.playback.StreamPicker.plan(p, 720, false, false)
            val v = plan.video; val a = plan.audio
            fun q(u: String, k: String) = Regex("[?&]$k=([^&]*)").find(u)?.groupValues?.get(1)
            println("STREAMS '${p.title.take(30)}' ${p.durationSec}s video=${v?.height}p/${v?.fps}fps/${v?.codec?.take(9)}/${v?.bitrate}bps " +
                "audio=${a?.mime}/${a?.bitrate}k")
            for (s in listOfNotNull(v?.url, a?.url)) println("   PARAMS c=${q(s,"c")} pot=${q(s,"pot")?.take(6)} ratebypass=${q(s,"ratebypass")} source=${q(s,"source")} " +
                "mime=${q(s,"mime")} clen=${q(s,"clen")} dur=${q(s,"dur")} sabr=${q(s,"sabr")} n=${q(s,"n")?.take(6)} host=${java.net.URI(s).host.take(30)}")
            for (mode in listOf("header", "query+rn")) {
                val results = java.util.concurrent.ConcurrentHashMap<String, MutableList<String>>()
                val threads = listOfNotNull(v?.let { "video" to it.url }, a?.let { "audio" to it.url }).map { (name, url) ->
                    Thread {
                        var pos = 0L; val chunk = 4_000_000L; var rn = 1
                        val list = results.getOrPut(name) { java.util.Collections.synchronizedList(mutableListOf()) }
                        repeat(8) {
                            val t = System.nanoTime()
                            val rb = Request.Builder().header("User-Agent", Http.UA)
                            if (mode == "header") rb.url(url).header("Range", "bytes=$pos-${pos + chunk - 1}")
                            else rb.url("$url&range=$pos-${pos + chunk - 1}&rn=${rn++}")
                            try {
                                Http.client.newCall(rb.build()).execute().use { r ->
                                    val n = r.body.bytes().size
                                    val sec = (System.nanoTime() - t) / 1e9
                                    list += "HTTP${r.code} ${"%.2f".format(n / 1e6 / sec)}MB/s(${n / 1000}KB/${"%.1f".format(sec)}s)"
                                    pos += n
                                    if (n == 0 || r.code !in 200..206) return@repeat
                                }
                            } catch (e: Exception) { list += "ERR ${e.javaClass.simpleName}" }
                        }
                    }.also { it.start() }
                }
                threads.forEach { it.join() }
                for ((k, l) in results) println("   [$mode] $k: ${l.joinToString("  ")}")
            }
        }
    }

    /** Which request shape does googlevideo accept for c=VISIONOS URLs? (the 403 hunt) */
    @Test fun cdn_request_matrix() = runBlocking {
        val visionUa = org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper.getVisionOsUserAgent(null)
        println("VISION UA: $visionUa")
        val ids = listOf("dQw4w9WgXcQ", "9bZkp7q19f0", "kJQP7kiw5Fk")
        for (id in ids) {
            val p = YtRepo.play("https://www.youtube.com/watch?v=$id")
            val v = com.tjshea.tube.playback.StreamPicker.plan(p, 720, false, false).video!!
            val results = mutableListOf<String>()
            for (post in listOf(false, true)) for (ua in listOf("firefox", "vision")) for (rangeMode in listOf("header", "query")) for (rn in listOf(false, true)) {
                var url = v.url; if (rn) url += "&rn=1"
                if (rangeMode == "query") url += "&range=1000000-1999999"
                val body = if (post) byteArrayOf(0x78, 0).let { okhttp3.RequestBody.create(null, it) } else null
                val rb = Request.Builder().url(url).header("User-Agent", if (ua == "vision") visionUa else Http.UA)
                    .method(if (post) "POST" else "GET", body)
                if (rangeMode == "header") rb.header("Range", "bytes=1000000-1999999")
                val code = try { Http.client.newCall(rb.build()).execute().use { r -> r.body.bytes(); r.code } } catch (e: Exception) { -1 }
                results += "${if (post) "POST" else "GET "} ua=$ua $rangeMode rn=${if (rn) 1 else 0} -> $code"
            }
            println("MATRIX $id (${v.height}p c=${Regex("[?&]c=([^&]*)").find(v.url)?.groupValues?.get(1)}):\n   " + results.joinToString("\n   "))
        }
    }

    /** Is the 403 an IP-binding artifact of the sandbox proxy? Compare URL ip= with our egress IP; show 403 body. */
    @Test fun cdn_403_investigation() = runBlocking {
        fun egress(): String = try { Http.client.newCall(Request.Builder().url("https://api.ipify.org").build()).execute().use { it.body.string() } } catch (e: Exception) { "?" }
        println("EGRESS IPs (5 calls): " + (1..5).map { egress() })
        for (id in listOf("9bZkp7q19f0", "dQw4w9WgXcQ")) {
            for (attempt in 1..3) {
                val p = YtRepo.play("https://www.youtube.com/watch?v=$id")
                val v = com.tjshea.tube.playback.StreamPicker.plan(p, 720, false, false).video!!
                val ipParam = Regex("[?&]ip=([^&]*)").find(v.url)?.groupValues?.get(1)
                val req = Request.Builder().url(v.url).header("User-Agent", Http.UA).header("Range", "bytes=0-99999").build()
                Http.client.newCall(req).execute().use { r ->
                    val body = r.body.string().take(160).replace("\n", " ")
                    println("INVEST $id attempt$attempt: urlIp=$ipParam egress=${egress()} -> HTTP ${r.code} ${r.headers["x-youtube-error"] ?: ""} body='${body}'")
                }
            }
        }
    }

    /** The NewPipe DASH path end to end on the wire: manifest -> init/index -> first segments, with YoutubeDataSource's request shape. */
    @Test fun dash_path_on_the_wire() = runBlocking {
        val p = YtRepo.play("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        val plan = com.tjshea.tube.playback.StreamPicker.plan(p, 480, false, false)
        val ua = org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper.getVisionOsUserAgent(null)
        for ((label, url, manifest) in listOf(Triple("video", plan.video!!.url, plan.video!!.manifest), Triple("audio", plan.audio!!.url, plan.audio!!.manifest))) {
            assertTrue("no DASH manifest for $label", manifest != null)
            // well-formed XML?
            javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(java.io.ByteArrayInputStream(manifest!!.toByteArray()))
            val idx = Regex("indexRange=\"(\\d+)-(\\d+)\"").find(manifest)!!.groupValues.drop(1).map { it.toLong() }
            val init = Regex("<Initialization range=\"(\\d+)-(\\d+)\"").find(manifest)!!.groupValues.drop(1).map { it.toLong() }
            println("DASH $label: ${manifest.length} chars, init=${init} index=${idx}  mimeType=${Regex("mimeType=\"([^\"]*)\"").find(manifest)?.groupValues?.get(1)} " +
                "codecs=${Regex("codecs=\"([^\"]*)\"").find(manifest)?.groupValues?.get(1)}")
            var rn = 0
            fun get(a: Long, b: Long): ByteArray {
                val req = Request.Builder().url("$url&rn=${rn++}&range=$a-$b").header("User-Agent", ua).header("TE", "trailers")
                    .post(okhttp3.RequestBody.create(null, byteArrayOf(0x78, 0))).build()
                Http.client.newCall(req).execute().use { r ->
                    val body = r.body.bytes()
                    assertTrue("$label range $a-$b -> HTTP ${r.code}", r.code in 200..206)
                    return body
                }
            }
            val initBytes = get(init[0], init[1])
            val indexBytes = get(idx[0], idx[1])
            println("   init ${initBytes.size}B starts '${String(initBytes.copyOfRange(4, 8))}'; index ${indexBytes.size}B starts '${String(indexBytes.copyOfRange(4, 8))}'")
            // parse sidx: version/flags(4) refId(4) timescale(4) then v0: ept(4) first_offset(4) | v1: 8+8, reserved(2) refCount(2) then 12B refs
            val bb = java.nio.ByteBuffer.wrap(indexBytes); bb.position(8); val ver = bb.get().toInt(); bb.position(16); val timescale = bb.int
            val firstOffset = if (ver == 0) { bb.int; bb.int.toLong() } else { bb.long; bb.long }
            bb.short; val count = bb.short.toInt() and 0xffff
            var pos = idx[1] + 1 + firstOffset; var dur = 0.0
            val segs = ArrayList<Pair<Long, Long>>()
            repeat(count) { val size = (bb.int and 0x7fffffff).toLong(); val d = bb.int; bb.int; segs += pos to (pos + size - 1); pos += size; dur += d.toDouble() / timescale }
            println("   sidx: $count segments, total ${"%.1f".format(dur)}s (video says ${p.durationSec}s), first segs=${segs.take(3).map { "${it.first}-${it.second}(${(it.second - it.first + 1) / 1000}KB)" }}")
            assertTrue(count > 5)
            val t = System.nanoTime(); var bytes = 0L
            for ((a, b) in segs.take(4)) { val seg = get(a, b); bytes += seg.size; assertTrue("segment is not a fragment", String(seg.copyOfRange(4, 8)) in listOf("moof", "styp", "sidx")) }
            println("   first 4 segments: ${bytes / 1000} KB in ${"%.2f".format((System.nanoTime() - t) / 1e9)}s")
        }
    }
}
