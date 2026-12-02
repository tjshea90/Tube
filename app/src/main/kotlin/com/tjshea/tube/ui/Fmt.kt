package com.tjshea.tube.ui

import java.util.Locale

object Fmt {
    fun duration(sec: Long): String {
        if (sec < 0) return ""
        val h = sec / 3600; val m = (sec % 3600) / 60; val s = sec % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
    }

    fun ms(ms: Long): String = duration(ms.coerceAtLeast(0) / 1000)

    fun count(n: Long): String = when {
        n < 0 -> ""
        n < 1_000 -> n.toString()
        n < 1_000_000 -> trim(n / 1_000.0) + "K"
        n < 1_000_000_000 -> trim(n / 1_000_000.0) + "M"
        else -> trim(n / 1_000_000_000.0) + "B"
    }

    private fun trim(d: Double): String = (if (d < 10) String.format(Locale.US, "%.1f", d) else d.toLong().toString())
        .removeSuffix(".0")

    fun views(n: Long): String = if (n < 0) "" else "${count(n)} views"
}
