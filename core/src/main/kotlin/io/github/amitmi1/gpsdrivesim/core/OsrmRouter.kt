package io.github.amitmi1.gpsdrivesim.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.util.Locale

/** A road-following route from a routing service. */
data class RoutedPath(val points: List<GeoPoint>, val distanceMeters: Double, val durationSeconds: Double)

sealed class RoutingError(val userMessage: String) {
    class NoRoute(detail: String?) :
        RoutingError("No road route found between these points" + (detail?.let { " ($it)" } ?: "") + ".")
    class InvalidInput(detail: String) : RoutingError("The routing server rejected the request: $detail")
    class RateLimited(val retryAfterSeconds: Long) :
        RoutingError("The routing server's rate limit was hit. Try again in $retryAfterSeconds s, or use your own OSRM server.")
    class ServerError(val status: Int) : RoutingError("The routing server failed (HTTP $status). Try again later.")
    class Network(detail: String?) :
        RoutingError("Could not reach the routing server" + (detail?.let { ": $it" } ?: "") + ". Check the connection and server URL.")
    class BadResponse(detail: String) : RoutingError("Unexpected answer from the routing server: $detail")
    /** The URL answered, but not like an OSRM server (for example an HTML 404 page). */
    class NotOsrm(val status: Int) :
        RoutingError("No OSRM route service answered at this URL (HTTP $status). Check the server URL.")
    /** Start and destination are at the same place on the road, so the route has no length. */
    object SamePlace :
        RoutingError("Start and destination are at the same place on the road. Move one of them further away.")
    class InvalidBaseUrl(url: String) : RoutingError("The routing server URL \"$url\" is not a valid http(s) URL.")
}

sealed interface RoutingResult {
    data class Success(val path: RoutedPath) : RoutingResult
    data class Failure(val error: RoutingError) : RoutingResult
}

/**
 * Client for the OSRM HTTP route service (https://project-osrm.org/docs/v5.24.0/api/).
 *
 * The public demo server forbids excessive use, so requests are spaced at least
 * [minIntervalMillis] apart (a conservative choice), and after an HTTP 429 no request is sent until
 * the server's Retry-After has passed. Calls block: run them off the main thread.
 */
class OsrmRouter(
    baseUrl: String,
    private val fetcher: HttpFetcher,
    private val profile: String = "driving",
    private val minIntervalMillis: Long = 1_100,
    private val clockMillis: () -> Long = { System.nanoTime() / 1_000_000 },
    private val sleepMillis: (Long) -> Unit = { Thread.sleep(it) },
) {
    private val baseUrl: String? = normalizeBaseUrl(baseUrl)
    private val rawBaseUrl = baseUrl
    private var lastRequestAt: Long? = null
    private var blockedUntil: Long? = null

    @Synchronized
    fun route(from: GeoPoint, to: GeoPoint): RoutingResult {
        val base = baseUrl ?: return RoutingResult.Failure(RoutingError.InvalidBaseUrl(rawBaseUrl))

        val now = clockMillis()
        blockedUntil?.let { until ->
            if (now < until) return RoutingResult.Failure(RoutingError.RateLimited(ceilSeconds(until - now)))
        }
        lastRequestAt?.let { last ->
            val wait = last + minIntervalMillis - now
            if (wait > 0) sleepMillis(wait)
        }
        lastRequestAt = clockMillis()

        val url = buildUrl(base, from, to)
        val response = try {
            fetcher.get(url)
        } catch (e: IOException) {
            return RoutingResult.Failure(RoutingError.Network(e.message))
        }

        if (response.status == 429) {
            val retry = (response.retryAfterSeconds ?: DEFAULT_RETRY_AFTER_S).coerceAtLeast(1)
            blockedUntil = clockMillis() + retry * 1000
            return RoutingResult.Failure(RoutingError.RateLimited(retry))
        }
        if (response.status >= 500) return RoutingResult.Failure(RoutingError.ServerError(response.status))
        return parse(response)
    }

    fun buildUrl(base: String, from: GeoPoint, to: GeoPoint): String =
        "$base/route/v1/$profile/${fmt(from.lon)},${fmt(from.lat)};${fmt(to.lon)},${fmt(to.lat)}" +
            "?overview=full&geometries=polyline6&alternatives=false&steps=false"

    private fun parse(response: HttpResponse): RoutingResult {
        val json: JsonObject = try {
            Json.parseToJsonElement(response.body).jsonObject
        } catch (e: Exception) {
            return RoutingResult.Failure(
                when (response.status) {
                    in 200..299 -> RoutingError.BadResponse("not JSON")
                    in 400..499 -> RoutingError.NotOsrm(response.status)
                    else -> RoutingError.ServerError(response.status)
                },
            )
        }
        // An unexpected type (an object or array where text belongs) reads as missing, never throws.
        val code = (json["code"] as? JsonPrimitive)?.contentOrNull
        val message = (json["message"] as? JsonPrimitive)?.contentOrNull
        if (code != "Ok") {
            val error = when (code) {
                "NoRoute" -> RoutingError.NoRoute(null)
                "NoSegment" -> RoutingError.NoRoute("start or destination is too far from a road")
                "InvalidQuery", "InvalidValue", "InvalidUrl", "InvalidOptions", "TooBig", "InvalidService", "InvalidVersion" ->
                    RoutingError.InvalidInput(message ?: code)
                null -> RoutingError.BadResponse("missing \"code\" (HTTP ${response.status})")
                else -> RoutingError.BadResponse("$code: ${message ?: "no message"}")
            }
            return RoutingResult.Failure(error)
        }
        return try {
            val route = json["routes"]!!.jsonArray.first().jsonObject
            val geometry = route["geometry"]!!.jsonPrimitive.content
            val points = Polyline.decode(geometry, precision = 6)
            if (points.any { !it.lat.isFinite() || !it.lon.isFinite() || it.lat !in -90.0..90.0 || it.lon !in -180.0..180.0 }) {
                return RoutingResult.Failure(RoutingError.BadResponse("coordinates out of range"))
            }
            // Both ends snapped to the same spot on the road: OSRM answers with one point, twice.
            if (!Route.hasLength(points)) return RoutingResult.Failure(RoutingError.SamePlace)
            RoutingResult.Success(
                RoutedPath(
                    points = points,
                    distanceMeters = route["distance"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                    durationSeconds = route["duration"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                ),
            )
        } catch (e: Exception) {
            RoutingResult.Failure(RoutingError.BadResponse(e.message ?: e.javaClass.simpleName))
        }
    }

    companion object {
        const val DEMO_SERVER = "https://router.project-osrm.org"
        private const val DEFAULT_RETRY_AFTER_S = 5L

        fun normalizeBaseUrl(url: String): String? {
            val trimmed = url.trim().trimEnd('/')
            val ok = Regex("""^https?://[^\s/?#]+(:\d+)?(/[^\s?#]*)?$""").matches(trimmed)
            return if (ok) trimmed else null
        }

        private fun fmt(v: Double) = String.format(Locale.ROOT, "%.6f", v)
        private fun ceilSeconds(ms: Long) = (ms + 999) / 1000
    }
}
