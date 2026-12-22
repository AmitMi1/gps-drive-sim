package io.github.amitmi1.gpsdrivesim.route

import android.content.Context
import android.net.Uri
import io.github.amitmi1.gpsdrivesim.core.GeoPoint
import io.github.amitmi1.gpsdrivesim.core.GpxException
import io.github.amitmi1.gpsdrivesim.core.GpxParser
import io.github.amitmi1.gpsdrivesim.core.NominatimGeocoder
import io.github.amitmi1.gpsdrivesim.core.OsrmRouter
import io.github.amitmi1.gpsdrivesim.core.Route
import io.github.amitmi1.gpsdrivesim.core.RoutingError
import io.github.amitmi1.gpsdrivesim.core.RoutingResult
import io.github.amitmi1.gpsdrivesim.core.SearchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

sealed interface PlanResult {
    data class Ok(val route: PlannedRoute) : PlanResult
    /** [canFallBack] is true when a straight line or GPX file is a sensible next step. */
    data class Failed(val message: String, val canFallBack: Boolean) : PlanResult
}

/** Builds [PlannedRoute]s from the routing server, straight lines or GPX files. */
object RoutePlanner {
    private var router: OsrmRouter? = null
    private var routerBaseUrl: String? = null

    /** One router per base URL, so its rate limiting spans every request to that server. */
    @Synchronized
    private fun routerFor(baseUrl: String): OsrmRouter =
        router?.takeIf { routerBaseUrl == baseUrl }
            ?: OsrmRouter(baseUrl, UrlConnectionFetcher()).also { router = it; routerBaseUrl = baseUrl }

    private var geocoder: NominatimGeocoder? = null
    private var geocoderBaseUrl: String? = null

    /** One geocoder per base URL, so its one-request-per-second limit spans the whole app. */
    @Synchronized
    private fun geocoderFor(baseUrl: String): NominatimGeocoder =
        geocoder?.takeIf { geocoderBaseUrl == baseUrl }
            ?: NominatimGeocoder(baseUrl, UrlConnectionFetcher()).also { geocoder = it; geocoderBaseUrl = baseUrl }

    /** Place search. Called only when the user submits a query, never while typing. */
    suspend fun searchPlaces(baseUrl: String, query: String): SearchResult = withContext(Dispatchers.IO) {
        geocoderFor(baseUrl).search(query)
    }

    suspend fun byRoad(baseUrl: String, from: GeoPoint, to: GeoPoint): PlanResult = withContext(Dispatchers.IO) {
        guarded { byRoadUnguarded(baseUrl, from, to) }
    }

    private fun byRoadUnguarded(baseUrl: String, from: GeoPoint, to: GeoPoint): PlanResult =
        when (val r = routerFor(baseUrl).route(from, to)) {
            is RoutingResult.Success -> PlanResult.Ok(
                PlannedRoute(
                    name = "Road route " + label(from) + " → " + label(to),
                    source = RouteSource.Road,
                    points = r.path.points,
                    estimatedDurationSeconds = r.path.durationSeconds,
                ),
            )
            is RoutingResult.Failure -> PlanResult.Failed(
                r.error.userMessage,
                // A straight line between points this close has no length either.
                canFallBack = r.error !is RoutingError.InvalidBaseUrl && r.error !is RoutingError.SamePlace,
            )
        }

    /**
     * Backstop: whatever goes wrong while building a route becomes a message on screen. These run
     * in coroutines launched from the UI, where an exception would end the app.
     */
    private inline fun guarded(block: () -> PlanResult): PlanResult = try {
        block()
    } catch (e: IllegalArgumentException) {
        PlanResult.Failed("This route cannot be driven: ${e.message}", false)
    } catch (e: RuntimeException) {
        PlanResult.Failed("Could not make the route: ${e.message ?: e.javaClass.simpleName}", false)
    }

    /** Off the main thread: a long line has up to [Route.MAX_STRAIGHT_POINTS] points. */
    suspend fun straightLine(from: GeoPoint, to: GeoPoint): PlanResult = withContext(Dispatchers.Default) { straightLineNow(from, to) }

    fun straightLineNow(from: GeoPoint, to: GeoPoint): PlanResult = guarded {
        // The same rule as the route itself: points a centimetre apart are one point.
        if (!Route.hasLength(listOf(from, to))) return PlanResult.Failed("Start and destination are the same point.", false)
        PlanResult.Ok(
            PlannedRoute("Straight line " + label(from) + " → " + label(to), RouteSource.StraightLine, Route.straight(from, to).points),
        )
    }

    suspend fun fromGpx(context: Context, uri: Uri): PlanResult = withContext(Dispatchers.IO) {
        try {
            val stream = context.contentResolver.openInputStream(uri)
                ?: return@withContext PlanResult.Failed("Could not open the file.", false)
            val track = stream.use { GpxParser.parse(it) }
            PlanResult.Ok(PlannedRoute(track.name ?: displayName(context, uri) ?: "GPX route", RouteSource.Gpx, track.points))
        } catch (e: GpxException) {
            PlanResult.Failed(e.message ?: "Invalid GPX file.", false)
        } catch (e: IllegalArgumentException) {
            // Route() rejects tracks whose points are all identical.
            PlanResult.Failed("The GPX track has no length to drive along.", false)
        } catch (e: java.io.IOException) {
            PlanResult.Failed("Could not read the file: ${e.message}", false)
        } catch (e: SecurityException) {
            PlanResult.Failed("No permission to read the file.", false)
        }
    }

    private fun displayName(context: Context, uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }

    private fun label(p: GeoPoint) = String.format(Locale.US, "%.4f,%.4f", p.lat, p.lon)
}
