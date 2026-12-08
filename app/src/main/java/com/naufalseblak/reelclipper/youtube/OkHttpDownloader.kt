package com.naufalseblak.reelclipper.youtube

import okhttp3.OkHttpClient
import okhttp3.Request as OkHttpRequest
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response

/**
 * Implementasi [Downloader] NewPipeExtractor memakai OkHttp.
 *
 * NewPipeExtractor hanya butuh HTTP client — tidak ada API key YouTube.
 * Semua request (ambil info video, ambil stream) lewat sini.
 */
class OkHttpDownloader(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
) : Downloader() {

    override fun execute(request: Request): Response {
        val builder = OkHttpRequest.Builder().url(request.url())
        request.headers().forEach { (name, values) ->
            values.forEach { builder.addHeader(name, it) }
        }
        // NewPipe memakai Accept-Language dari localization; kalau tidak ada,
        // pakai id-ID supaya konten Indonesia diprioritaskan.
        if (request.headers().keys.none { it.equals("Accept-Language", ignoreCase = true) }) {
            builder.addHeader("Accept-Language", "id-ID")
        }
        val data = request.dataToSend()
        val method = request.httpMethod()
        val body = when {
            data != null -> data.toRequestBody(null)
            method == "POST" || method == "PUT" || method == "PATCH" ->
                ByteArray(0).toRequestBody(null)
            else -> null
        }
        builder.method(method, body)

        client.newCall(builder.build()).execute().use { response ->
            val responseBody = response.body?.string() ?: ""
            val headers = mutableMapOf<String, List<String>>()
            for (name in response.headers.names()) {
                headers[name] = response.headers.values(name)
            }
            return Response(
                response.code,
                response.message,
                headers,
                responseBody,
                response.request.url.toString()
            )
        }
    }
}
