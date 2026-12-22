package io.github.amitmi1.gpsdrivesim.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Ignore
import org.junit.Test
import kotlin.random.Random

/**
 * Edge cases found in a QA pass. Tests marked [Ignore] reproduce open bugs: each one fails today.
 * Remove the annotation together with the fix.
 */
class EdgeCaseTest {

    private val telAviv = GeoPoint(32.07, 34.78)

    private fun fixAt(lat: Double, lon: Double) = SimFix(lat, lon, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, false)

    private fun answer(status: Int, body: String) =
        OsrmRouter("http://osrm.test", { HttpResponse(status, body) }, sleepMillis = {}).route(telAviv, GeoPoint(32.1, 34.8))

    private fun gpx(name: String = "", ele: String = "10", metadata: String = "") =
        "<gpx>$metadata<trk>$name<trkseg><trkpt lat='32' lon='34'><ele>$ele</ele></trkpt><trkpt lat='32.1' lon='34'/></trkseg></trk></gpx>"

    private fun assertValid(lat: Double, lon: Double) =
        assertTrue("invalid position $lat, $lon", lat in -90.0..90.0 && lon in -180.0..180.0)

    // ---- Holding today ----

    /** Random short, twisty routes at every speed, mode and tick length: the car always arrives, forwards only. */
    @Test
    fun everyDriveArrivesWithoutGoingBackwardsOrSpeeding() {
        val random = Random(42)
        repeat(1_500) {
            val points = ArrayList<GeoPoint>()
            var p = telAviv
            repeat(random.nextInt(2, 15)) {
                points += p
                p = Geo.destination(p, random.nextDouble(360.0), random.nextDouble(0.02, 120.0))
            }
            val kmh = listOf(1.0, 3.0, 30.0, 100.0, 250.0).random(random)
            val mode = Acceleration.entries.random(random)
            val dt = listOf(0.2, 1.0, 2.0, 10.0).random(random)
            val sim = Simulator(Route(points), kmh, mode.limits, slowInCurves = random.nextBoolean())
            var fix = sim.currentFix()
            var seconds = 0.0
            while (!fix.arrived && seconds < 50_000) {
                val before = fix.distanceDoneMeters
                fix = sim.advance(dt)
                seconds += dt
                assertTrue("went backwards", fix.distanceDoneMeters >= before - 1e-9)
                assertTrue("too fast: ${fix.speedMps}", fix.speedMps <= kmh / 3.6 + 1e-6)
                assertValid(fix.lat, fix.lon)
            }
            assertTrue("never arrived: $kmh km/h, $mode, dt $dt", fix.arrived)
        }
    }

    @Test
    fun brokenGpxFilesGiveAGpxException() {
        val files = listOf(
            ByteArray(0),
            Random(1).nextBytes(5_000),
            gpx().dropLast(20).toByteArray(),
            gpx().replace("lat='32'", "lat='NaN'").toByteArray(),
            gpx().replace("lat='32'", "lat='91'").toByteArray(),
        )
        for (bytes in files) {
            try {
                GpxParser.parse(bytes.inputStream())
                fail("accepted a broken file")
            } catch (expected: GpxException) {
                // The app shows this message.
            }
        }
    }

    @Test
    fun brokenServerAnswersAreFailuresNotCrashes() {
        for (body in listOf("", "[]", "null", "[".repeat(100_000), """{"code":"Ok","routes":[]}""", """{"code":"Ok","routes":[{"geometry":null}]}""")) {
            assertTrue(body.take(40), answer(200, body) is RoutingResult.Failure)
        }
    }

    // ---- Open bugs ----

    /** Both ends snap to the same spot on the road: OSRM answers with one point, twice. The app crashes on it. */
    @Ignore("Open bug: 'Route by road' crashes when both ends are at the same place on the road")
    @Test
    fun aRoadRouteWithoutLengthIsAFailure() {
        val result = answer(200, """{"code":"Ok","routes":[{"geometry":"_c`|{@_gvbaA??","distance":0,"duration":0}]}""")
        if (result is RoutingResult.Success) Route(result.path.points) // throws, as in the app
    }

    @Ignore("Open bug: an unexpected JSON type in the server's answer throws out of route()")
    @Test
    fun unexpectedJsonTypesAreFailures() {
        assertTrue(answer(200, """{"code":{"a":1}}""") is RoutingResult.Failure)
        assertTrue(answer(400, """{"code":"X","message":[1]}""") is RoutingResult.Failure)
    }

    @Ignore("Open bug: a huge accuracy drop publishes Infinity/NaN, and keeps doing so while noise is on")
    @Test
    fun aHugeAccuracyDropStillPublishesValidPositions() {
        val engine = ScenarioEngine(GpsJitter(1))
        engine.trigger(Scenario.AccuracyDegradation(2.0, Float.POSITIVE_INFINITY))
        repeat(10) { engine.shape(fixAt(32.0, 34.0), 1.0, 5f, 5.0).let { assertValid(it.lat, it.lon) } }
    }

    @Ignore("Open bug: noise at the 180° meridian or a pole gives coordinates out of range")
    @Test
    fun offsetsStayInRangeAtTheEdgesOfTheMap() {
        Geo.offset(GeoPoint(0.0, 179.99999), 20.0, 0.0).let { assertValid(it.lat, it.lon) }
        Geo.offset(GeoPoint(90.0, 0.0), 5.0, 5.0).let { assertValid(it.lat, it.lon) }
    }

    @Ignore("Open bug: a long straight line makes hundreds of thousands of points, built and saved on the main thread")
    @Test
    fun aLongStraightLineHasAReasonableNumberOfPoints() {
        val size = Route.straight(telAviv, GeoPoint(40.7, -74.0)).points.size
        assertTrue("$size points", size <= 20_000)
    }

    @Ignore("Open bug: opposite points on the globe give a route of about 800 million km")
    @Test
    fun aRouteToTheOppositeSideOfTheGlobeHasTheRightLength() {
        assertEquals(20_015_000.0, Route.straight(GeoPoint(0.0, 0.0), GeoPoint(0.0, 180.0)).lengthMeters, 10_000.0)
    }

    @Ignore("Open bug: a NaN elevation in a GPX file reaches the published location")
    @Test
    fun elevationsThatAreNotFiniteAreIgnored() {
        for (ele in listOf("NaN", "1e999")) {
            val altitude = GpxParser.parse(gpx(ele = ele)).points.first().altitude
            assertTrue("$ele -> $altitude", altitude == null || altitude.isFinite())
        }
    }

    @Ignore("Open bug: the file author's name is used as the route name")
    @Test
    fun theRouteIsNotNamedAfterTheAuthorOfTheFile() {
        val text = gpx(name = "<name>My track</name>", metadata = "<metadata><author><name>John Doe</name></author></metadata>")
        assertEquals("My track", GpxParser.parse(text).name)
    }

    /** Copying from a Hebrew or Arabic page often brings invisible direction marks along. */
    @Ignore("Open bug: pasted coordinates with invisible characters are rejected")
    @Test
    fun invisibleCharactersInPastedCoordinatesAreIgnored() {
        for (text in listOf("\u200f32.07, 34.78", "\u200e32.07, 34.78\u200e", "32.07,\u00a034.78")) assertNotNull(Coordinates.parse(text))
    }
}
