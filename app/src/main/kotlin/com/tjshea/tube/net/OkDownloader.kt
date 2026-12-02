package com.tjshea.tube.net

import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException

/** Bridges NewPipeExtractor's HTTP needs to OkHttp. Pure JVM (no Android APIs) so JVM tests can use it. */
class OkDownloader(private val client: OkHttpClient = Http.client) : Downloader() {

    override fun execute(request: Request): Response {
        val method = request.httpMethod()
        val data = request.dataToSend()
        val body = when {
            data != null -> data.toRequestBody()
            method == "POST" || method == "PUT" || method == "PATCH" -> ByteArray(0).toRequestBody()
            else -> null
        }
        val rb = okhttp3.Request.Builder().url(request.url()).method(method, body)
        var hasUa = false
        request.headers().forEach { (name, values) ->
            if (name.equals("User-Agent", true)) hasUa = true
            rb.removeHeader(name)
            values.forEach { rb.addHeader(name, it) }
        }
        if (!hasUa) rb.header("User-Agent", Http.UA)

        client.newCall(rb.build()).execute().use { r ->
            if (r.code == 429) throw ReCaptchaException("reCaptcha challenge requested", request.url())
            val text = r.body.string()
            return Response(r.code, r.message, r.headers.toMultimap(), text, r.request.url.toString())
        }
    }
}
