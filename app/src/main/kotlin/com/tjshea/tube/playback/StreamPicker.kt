package com.tjshea.tube.playback

import com.tjshea.tube.data.AudioStreamInfo
import com.tjshea.tube.data.PlayInfo
import com.tjshea.tube.data.VideoStreamInfo

/**
 * Chooses which streams to play. Pure Kotlin so it is unit-tested off-device.
 * The MT8168 hardware-decodes H.264 reliably; VP9/AV1 are not assumed. AAC (audio/mp4) is preferred over Opus.
 */
object StreamPicker {
    class Plan(val video: VideoStreamInfo?, val audio: AudioStreamInfo?) {
        val isEmpty get() = video == null && audio == null
    }

    private fun okVideo(v: VideoStreamInfo, vp9: Boolean) =
        v.codec.startsWith("avc1", true) || (vp9 && v.codec.startsWith("vp9", true))

    /** Distinct resolutions the device can play, high to low. */
    fun heights(info: PlayInfo, vp9: Boolean): List<Int> =
        (info.videoOnly + info.muxed).filter { okVideo(it, vp9) || it in info.muxed }.map { it.height }
            .filter { it > 0 }.distinct().sortedDescending()

    fun plan(info: PlayInfo, maxHeight: Int, vp9: Boolean, audioOnly: Boolean): Plan {
        val audio = pickAudio(info.audio)
        if (audioOnly && audio != null) return Plan(null, audio)

        val cands = info.videoOnly.filter { okVideo(it, vp9) }
        // best resolution <= limit; at equal resolution prefer <=30 fps (60 fps stutters on a Cortex-A53), then bitrate
        val best = cands.filter { it.height <= maxHeight }
            .maxWithOrNull(compareBy<VideoStreamInfo>({ it.height }, { if (it.fps <= 30) 1 else 0 }, { it.bitrate }))
            ?: cands.minByOrNull { it.height }
        if (best != null && audio != null) return Plan(best, audio)

        val muxed = info.muxed.filter { it.height <= maxHeight }.maxByOrNull { it.height }
            ?: info.muxed.minByOrNull { it.height }
        if (muxed != null) return Plan(muxed, null)
        return Plan(null, audio)
    }

    fun pickAudio(all: List<AudioStreamInfo>): AudioStreamInfo? {
        val original = all.filter { it.isOriginal }.ifEmpty { all }
        val aac = original.filter { it.mime.equals("audio/mp4", true) }
        val pool = aac.ifEmpty { original }
        return pool.filter { it.bitrate <= 160 }.maxByOrNull { it.bitrate } ?: pool.minByOrNull { it.bitrate }
    }
}
