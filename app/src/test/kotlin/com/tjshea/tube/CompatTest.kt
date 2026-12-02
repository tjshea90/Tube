package com.tjshea.tube

import com.tjshea.tube.compat.Compat
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets.UTF_8

class CompatTest {
    @Test fun matches_the_jdk_methods_it_replaces() {
        for (s in listOf("a b&c=d/é€😀", "%E2%82%AC+x%20y", "plain", "")) {
            assertEquals(URLDecoder.decode(s, UTF_8), Compat.urlDecode(s, UTF_8))
            assertEquals(URLEncoder.encode(s, UTF_8), Compat.urlEncode(s, UTF_8))
        }
    }
}
