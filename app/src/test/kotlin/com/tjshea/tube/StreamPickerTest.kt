package com.tjshea.tube

import com.tjshea.tube.data.AudioStreamInfo
import com.tjshea.tube.data.PlayInfo
import com.tjshea.tube.data.VideoStreamInfo
import com.tjshea.tube.playback.StreamPicker
import com.tjshea.tube.ui.Fmt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class StreamPickerTest {
    private fun v(h: Int, codec: String = "avc1.640028", fps: Int = 30, br: Int = h * 1000, only: Boolean = true) =
        VideoStreamInfo("u$h$codec$fps", h, h * 16 / 9, fps, codec, "video/mp4", br, only, -1)
    private fun a(mime: String, br: Int, orig: Boolean = true) = AudioStreamInfo("a$mime$br", mime, "", br, -1, null, orig)
    private fun info(videoOnly: List<VideoStreamInfo> = emptyList(), muxed: List<VideoStreamInfo> = emptyList(), audio: List<AudioStreamInfo> = emptyList()) =
        PlayInfo("id", "https://www.youtube.com/watch?v=x", "t", "c", null, "", 0, 0, 0, null, null, false, null, muxed, videoOnly, audio, emptyList())

    private val audio = listOf(a("audio/mp4", 48), a("audio/mp4", 128), a("audio/webm", 160))

    @Test fun picks_best_h264_at_or_below_limit() {
        val i = info(listOf(v(1080), v(720), v(480), v(720, "vp9"), v(2160, "av01.0.12M.08")), audio = audio)
        val p = StreamPicker.plan(i, 720, vp9 = false, audioOnly = false)
        assertEquals(720, p.video!!.height); assertEquals("avc1.640028", p.video!!.codec)
        assertEquals("audio/mp4", p.audio!!.mime); assertEquals(128, p.audio!!.bitrate)
    }

    @Test fun prefers_30fps_over_60_at_same_height() {
        val i = info(listOf(v(720, fps = 60, br = 3_000_000), v(720, fps = 30, br = 1_500_000)), audio = audio)
        assertEquals(30, StreamPicker.plan(i, 720, false, false).video!!.fps)
    }

    @Test fun falls_back_to_lowest_when_everything_exceeds_limit() {
        val i = info(listOf(v(1080), v(720)), audio = audio)
        assertEquals(720, StreamPicker.plan(i, 480, false, false).video!!.height)
    }

    @Test fun audio_only_returns_no_video() {
        val p = StreamPicker.plan(info(listOf(v(720)), audio = audio), 720, false, true)
        assertNull(p.video); assertNotNull(p.audio)
    }

    @Test fun uses_muxed_when_no_adaptive_video() {
        val p = StreamPicker.plan(info(muxed = listOf(v(360, only = false), v(720, only = false)), audio = audio), 720, false, false)
        assertEquals(720, p.video!!.height); assertNull(p.audio)
    }

    @Test fun vp9_only_when_allowed() {
        val i = info(listOf(v(1440, "vp9"), v(720)), audio = audio)
        assertEquals(1440, StreamPicker.plan(i, 2000, vp9 = true, audioOnly = false).video!!.height)
        assertEquals(720, StreamPicker.plan(i, 2000, vp9 = false, audioOnly = false).video!!.height)
    }

    @Test fun skips_dubbed_audio_tracks() {
        val p = StreamPicker.pickAudio(listOf(a("audio/mp4", 128, orig = false), a("audio/mp4", 48, orig = true)))
        assertEquals(48, p!!.bitrate)
    }

    @Test fun formats() {
        assertEquals("1:05", Fmt.duration(65)); assertEquals("1:01:01", Fmt.duration(3661))
        assertEquals("999", Fmt.count(999)); assertEquals("1.2K", Fmt.count(1234)); assertEquals("15M", Fmt.count(15_000_000))
        assertEquals("1B", Fmt.count(1_000_000_000))
    }
}
