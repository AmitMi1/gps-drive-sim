package io.github.amitmi1.gpsdrivesim.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.URLEncoder

data class Place(val name: String, val point: GeoPoint)

sealed interface SearchResult {
    data class Found(val places: List<Place>) : SearchResult
    data class Failed(val message: String) : SearchResult
}

/**
 * Place search with Nominatim (OpenStreetMap). The public server's usage policy
 * (https://operations.osmfoundation.org/policies/nominatim/) allows at most one request per second
 * for the whole app and requires an identifying User-Agent, so requests are spaced at least
 * [minIntervalMillis] apart and only sent when the user submits a search (no search-as-you-type).
 */
class NominatimGeocoder(
    baseUrl: String = PUBLIC_SERVER,
    private val fetcher: HttpFetcher,
    private val minIntervalMillis: Long = 1_100,
    private val clockMillis: () -> Long = { System.nanoTime() / 1_000_000 },
    private val sleepMillis: (Long) -> Unit = { Thread.sleep(it) },
) {
    private val base = baseUrl.trim().trimEnd('/')
    private var lastRequestAt: Long? = null

    @Synchronized
    fun search(query: String, limit: Int = 5): SearchResult {
        val q = query.trim()
        if (q.length < 2) return SearchResult.Failed("Type at least two characters.")
        lastRequestAt?.let { last ->
            val wait = last + minIntervalMillis - clockMillis()
            if (wait > 0) sleepMillis(wait)
        }
        lastRequestAt = clockMillis()
        val url = "$base/search?format=jsonv2&limit=$limit&q=" + URLEncoder.encode(q, "UTF-8")
        val response = try {
            fetcher.get(url)
        } catch (e: IOException) {
            return SearchResult.Failed("Could not reach the search server" + (e.message?.let { ": $it" } ?: "") + ".")
        }
        when {
            response.status == 429 -> return SearchResult.Failed("Search rate limit reached. Wait a moment and try again.")
            response.status == 403 -> return SearchResult.Failed("The search server refused the request (HTTP 403).")
            response.status !in 200..299 -> return SearchResult.Failed("The search server failed (HTTP ${response.status}).")
        }
        return try {
            val places = Json.parseToJsonElement(response.body).jsonArray.mapNotNull { el ->
                val o = el.jsonObject
                val lat = o["lat"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: return@mapNotNull null
                val lon = o["lon"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: return@mapNotNull null
                val name = o["display_name"]?.jsonPrimitive?.contentOrNull ?: String.format(java.util.Locale.ROOT, "%.5f, %.5f", lat, lon)
                Place(name, GeoPoint(lat, lon))
            }
            if (places.isEmpty()) SearchResult.Failed("No places found for \"$q\".") else SearchResult.Found(places)
        } catch (e: RuntimeException) {
            SearchResult.Failed("Unexpected answer from the search server.")
        }
    }

    companion object {
        const val PUBLIC_SERVER = "https://nominatim.openstreetmap.org"
    }
}
