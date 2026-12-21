package io.github.amitmi1.gpsdrivesim.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class OsrmRouterTest {
    private val from = GeoPoint(32.07, 34.78)
    private val to = GeoPoint(32.095, 34.79)
    private val geometry = PolylineTest.encode(listOf(from, GeoPoint(32.08, 34.785), to), 6)

    private class FakeClock(var now: Long = 0) {
        val sleeps = mutableListOf<Long>()
        fun sleep(ms: Long) { sleeps.add(ms); now += ms }
    }

    private fun router(clock: FakeClock = FakeClock(), fetcher: HttpFetcher) =
        OsrmRouter("https://osrm.example/", fetcher, clockMillis = { clock.now }, sleepMillis = clock::sleep)

    // Polylines can contain backslashes, which JSON escapes, exactly as the real server does.
    private val geometryJson = geometry.replace("\\", "\\\\")

    private fun ok() = HttpResponse(200, """{"code":"Ok","routes":[{"geometry":"$geometryJson","distance":3123.4,"duration":301.2}],"waypoints":[]}""")

    @Test
    fun buildsOsrmUrlWithLonLatOrder() {
        val urls = mutableListOf<String>()
        router(fetcher = { urls.add(it); ok() }).route(from, to)
        assertEquals(
            "https://osrm.example/route/v1/driving/34.780000,32.070000;34.790000,32.095000?overview=full&geometries=polyline6&alternatives=false&steps=false",
            urls.single(),
        )
    }

    @Test
    fun parsesSuccessfulRoute() {
        val result = router(fetcher = { ok() }).route(from, to) as RoutingResult.Success
        assertEquals(3, result.path.points.size)
        assertEquals(32.08, result.path.points[1].lat, 1e-9)
        assertEquals(3123.4, result.path.distanceMeters, 1e-9)
        assertEquals(301.2, result.path.durationSeconds, 1e-9)
    }

    @Test
    fun mapsOsrmErrorCodes() {
        fun errorFor(status: Int, body: String) =
            (router(fetcher = { HttpResponse(status, body) }).route(from, to) as RoutingResult.Failure).error

        assertTrue(errorFor(400, """{"code":"NoRoute","message":"Impossible route"}""") is RoutingError.NoRoute)
        val noSegment = errorFor(400, """{"code":"NoSegment","message":"Could not find a matching segment"}""")
        assertTrue(noSegment is RoutingError.NoRoute && noSegment.userMessage.contains("too far from a road"))
        assertTrue(errorFor(400, """{"code":"InvalidQuery","message":"Query string malformed"}""") is RoutingError.InvalidInput)
        assertTrue(errorFor(502, "<html>Bad gateway</html>") is RoutingError.ServerError)
        val wrongUrl = errorFor(404, "<html>Not Found</html>")
        assertTrue(wrongUrl is RoutingError.NotOsrm && wrongUrl.userMessage.contains("Check the server URL"))
        assertTrue(errorFor(200, "<html>captive portal</html>") is RoutingError.BadResponse)
        assertTrue(errorFor(200, """{"code":"Ok","routes":[]}""") is RoutingError.BadResponse)
    }

    @Test
    fun networkFailureIsReported() {
        val r = router(fetcher = { throw IOException("timeout") }).route(from, to) as RoutingResult.Failure
        assertTrue(r.error is RoutingError.Network)
        assertTrue(r.error.userMessage.contains("timeout"))
    }

    @Test
    fun spacesRequestsForTheDemoServerLimit() {
        val clock = FakeClock()
        val r = router(clock) { ok() }
        r.route(from, to)
        clock.now += 300
        r.route(from, to)
        assertEquals(listOf(800L), clock.sleeps)
        clock.now += 5_000
        r.route(from, to)
        assertEquals(listOf(800L), clock.sleeps) // no wait after a long pause
    }

    @Test
    fun rateLimitHonoursRetryAfterWithoutCallingServerAgain() {
        val clock = FakeClock()
        var calls = 0
        val r = router(clock) { calls++; if (calls == 1) HttpResponse(429, "Too Many Requests", retryAfterSeconds = 30) else ok() }

        val first = (r.route(from, to) as RoutingResult.Failure).error as RoutingError.RateLimited
        assertEquals(30, first.retryAfterSeconds)

        clock.now += 10_000
        val second = (r.route(from, to) as RoutingResult.Failure).error as RoutingError.RateLimited
        assertEquals(20, second.retryAfterSeconds)
        assertEquals(1, calls)

        clock.now += 20_000
        assertTrue(r.route(from, to) is RoutingResult.Success)
        assertEquals(2, calls)
    }

    @Test
    fun invalidBaseUrlFailsWithoutRequest() {
        var calls = 0
        val r = OsrmRouter("router.example", { calls++; ok() })
        val e = (r.route(from, to) as RoutingResult.Failure).error
        assertTrue(e is RoutingError.InvalidBaseUrl)
        assertEquals(0, calls)
    }

    @Test
    fun normalizesBaseUrls() {
        assertEquals("https://router.project-osrm.org", OsrmRouter.normalizeBaseUrl(" https://router.project-osrm.org/ "))
        assertEquals("http://192.168.0.10:5000", OsrmRouter.normalizeBaseUrl("http://192.168.0.10:5000"))
        assertEquals("https://example.org/osrm", OsrmRouter.normalizeBaseUrl("https://example.org/osrm/"))
        assertEquals(null, OsrmRouter.normalizeBaseUrl("ftp://example.org"))
        assertEquals(null, OsrmRouter.normalizeBaseUrl("https://example.org/route?x=1"))
    }
}
