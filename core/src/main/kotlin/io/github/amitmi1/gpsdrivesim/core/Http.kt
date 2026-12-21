package io.github.amitmi1.gpsdrivesim.core

import java.io.IOException

/** Minimal blocking HTTP GET, implemented by the app (so core stays free of Android and HTTP libraries). */
fun interface HttpFetcher {
    /** @throws IOException on network failures (no connection, timeout, TLS error). */
    @Throws(IOException::class)
    fun get(url: String): HttpResponse
}

data class HttpResponse(
    val status: Int,
    val body: String,
    /** Value of a Retry-After header in seconds, when the server sent one. */
    val retryAfterSeconds: Long? = null,
)
