package com.tjshea.tube.playback

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateOf

/** Tiny settings store. Playback toggles are applied live (see Playback.reload()). */
object Prefs {
    private lateinit var sp: SharedPreferences
    /** Compose-observable copy so the stats overlay appears instantly. */
    val statsState = mutableStateOf(false)

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("tube", Context.MODE_PRIVATE)
        statsState.value = sp.getBoolean("stats", false)
    }

    private fun bool(k: String, d: Boolean) = sp.getBoolean(k, d)
    private fun put(k: String, v: Boolean) = sp.edit().putBoolean(k, v).apply()

    /** Default 480p: safest on a 2 GB / Cortex-A53 tablet until the decoder is known to be hardware. Raise in the player. */
    var maxHeight: Int
        get() = sp.getInt("maxHeight", 480)
        set(v) = sp.edit().putInt("maxHeight", v).apply()
    var backgroundPlay: Boolean get() = bool("backgroundPlay", true); set(v) = put("backgroundPlay", v)
    var autoplayNext: Boolean get() = bool("autoplayNext", true); set(v) = put("autoplayNext", v)
    var speed: Float
        get() = sp.getFloat("speed", 1f)
        set(v) = sp.edit().putFloat("speed", v).apply()

    /** Hardware-synchronised A/V ("media tunneling"). Helps some MediaTek chips, freezes others -> off by default. */
    var tunneling: Boolean get() = bool("tunneling", false); set(v) = put("tunneling", v)
    /** Re-create the video codec on surface changes instead of MediaCodec.setOutputSurface (known MediaTek freeze fix). */
    var surfaceWorkaround: Boolean get() = bool("surfaceWorkaround", true); set(v) = put("surfaceWorkaround", v)
    /** Never fall back to a software video decoder (shows an error instead of lagging). For diagnosis. */
    var hwDecoderOnly: Boolean get() = bool("hwDecoderOnly", false); set(v) = put("hwDecoderOnly", v)
    var stats: Boolean
        get() = statsState.value
        set(v) { statsState.value = v; put("stats", v) }
}
