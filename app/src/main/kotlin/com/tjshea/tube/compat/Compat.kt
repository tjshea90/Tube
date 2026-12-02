package com.tjshea.tube.compat

import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.Charset

/**
 * Replacements for JDK methods newer than Android 10. Library calls to the originals are rewritten to these at build
 * time by buildSrc/ApiCompatFactory (signatures must match the originals exactly).
 */
object Compat {
    /** java.net.URLDecoder.decode(String, Charset) is Java 10 / API 33. */
    @JvmStatic fun urlDecode(s: String, charset: Charset): String = URLDecoder.decode(s, charset.name())

    /** java.net.URLEncoder.encode(String, Charset) is Java 10 / API 33. */
    @JvmStatic fun urlEncode(s: String, charset: Charset): String = URLEncoder.encode(s, charset.name())
}
