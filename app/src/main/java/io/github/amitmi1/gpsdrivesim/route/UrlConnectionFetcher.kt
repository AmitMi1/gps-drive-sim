package io.github.amitmi1.gpsdrivesim.route

import io.github.amitmi1.gpsdrivesim.BuildConfigInfo
import io.github.amitmi1.gpsdrivesim.core.HttpFetcher
import io.github.amitmi1.gpsdrivesim.core.HttpResponse
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Plain HttpURLConnection GET. Sends an identifying User-Agent, as the OSRM demo server's usage
 * policy asks. Blocking: call from a background dispatcher.
 */
class UrlConnectionFetcher(
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 20_000,
    private val maxBodyBytes: Int = 20 * 1024 * 1024,
) : HttpFetcher {

    override fun get(url: String): HttpResponse {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", BuildConfigInfo.USER_AGENT)
            connection.setRequestProperty("Accept", "application/json")
            val status = connection.responseCode
            val stream = if (status in 200..399) connection.inputStream else connection.errorStream
            val body = stream?.use { input ->
                val bytes = input.readNBytesCompat(maxBodyBytes)
                String(bytes, Charsets.UTF_8)
            } ?: ""
            val retryAfter = connection.getHeaderField("Retry-After")?.trim()?.toLongOrNull()
            return HttpResponse(status, body, retryAfter)
        } finally {
            connection.disconnect()
        }
    }

    private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > limit) throw IOException("Response larger than ${limit / 1024 / 1024} MB")
        }
        return out.toByteArray()
    }
}
