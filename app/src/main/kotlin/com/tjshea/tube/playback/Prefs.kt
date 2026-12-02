package com.tjshea.tube.playback

import android.content.Context
import android.content.SharedPreferences

/** Tiny settings store. */
object Prefs {
    private lateinit var sp: SharedPreferences
    fun init(ctx: Context) { sp = ctx.getSharedPreferences("tube", Context.MODE_PRIVATE) }

    var maxHeight: Int
        get() = sp.getInt("maxHeight", 720)
        set(v) = sp.edit().putInt("maxHeight", v).apply()
    var backgroundPlay: Boolean
        get() = sp.getBoolean("backgroundPlay", true)
        set(v) = sp.edit().putBoolean("backgroundPlay", v).apply()
    var autoplayNext: Boolean
        get() = sp.getBoolean("autoplayNext", true)
        set(v) = sp.edit().putBoolean("autoplayNext", v).apply()
    var speed: Float
        get() = sp.getFloat("speed", 1f)
        set(v) = sp.edit().putFloat("speed", v).apply()
}
