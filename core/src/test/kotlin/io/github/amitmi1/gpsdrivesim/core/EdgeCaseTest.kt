package io.github.amitmi1.gpsdrivesim.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.random.Random

/**
 * Edge cases found in a QA pass. Most reproduced bugs that are now fixed; they stay as regression tests.
 */
class EdgeCaseTest {

    private val telAviv = GeoPoint(32.07, 34.78)

    private fun fixAt(lat: Double, lon: Double) = SimFix(lat, lon, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, false)

    private fun answer(status: Int, body: String) =
        OsrmRouter("http://osrm.test", { HttpResponse(status, body) }, sleepMillis = {}).route(telAviv, GeoPoint(32.1, 34.8))

    private fun gpx(name: String = "", ele: String = "10", metadata: String = "") =
        "<gpx>$metadata<trk>$name<trkseg><trkpt lat='32' lon='34'><ele>$ele</ele></trkpt><trkpt lat='32.1' lon='34'/></trkseg></trk></gpx>"

    /** Google polyline encoding at precision 6, as OSRM sends it. */
    private fun encode(points: List<Pair<Double, Double>>): String = buildString {
        var lastLat = 0L; var lastLon = 0L
        fun put(v: Long) {
            var x = if (v < 0) (v shl 1).inv() else v shl 1
            while (x >= 0x20) { append(((0x20 or (x and 0x1f).toInt()) + 63).toChar()); x = x shr 5 }
            append((x + 63).toInt().toChar())
        }
        for ((lat, lon) in points) {
            val a = Math.round(lat * 1e6); val b = Math.round(lon * 1e6)
            put(a - lastLat); put(b - lastLon); lastLat = a; lastLon = b
        }
    }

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

    /** Both ends snap to the same spot on the road: OSRM answers with one point, twice. The app crashed on it. */
    @Test
    fun aRoadRouteWithoutLengthIsAFailure() {
        val result = answer(200, """{"code":"Ok","routes":[{"geometry":"_c`|{@_gvbaA??","distance":0,"duration":0}]}""")
        if (result is RoutingResult.Success) Route(result.path.points) // threw, as in the app
        assertTrue(result is RoutingResult.Failure && result.error is RoutingError.SamePlace)
    }

    /** Points under a centimetre apart are one point, for a straight line as for a road route. */
    @Test
    fun startAndDestinationACentimetreApartHaveNoLength() {
        assertTrue(!Route.hasLength(listOf(telAviv, Geo.destination(telAviv, 45.0, 0.005))))
        assertTrue(Route.hasLength(listOf(telAviv, Geo.destination(telAviv, 45.0, 0.05))))
    }

    @Test
    fun serverCoordinatesOutOfRangeAreAFailure() {
        // Polyline6 for (500, 34) then (500.001, 34): a latitude no place has.
        val geometry = encode(listOf(500.0 to 34.0, 500.001 to 34.0))
        val result = answer(200, """{"code":"Ok","routes":[{"geometry":"$geometry","distance":10,"duration":1}]}""")
        assertTrue(result is RoutingResult.Failure)
    }

    @Test
    fun unexpectedJsonTypesAreFailures() {
        assertTrue(answer(200, """{"code":{"a":1}}""") is RoutingResult.Failure)
        assertTrue(answer(400, """{"code":"X","message":[1]}""") is RoutingResult.Failure)
    }

    @Test
    fun aHugeAccuracyDropStillPublishesValidPositions() {
        val engine = ScenarioEngine(GpsJitter(1))
        engine.trigger(Scenario.AccuracyDegradation(2.0, Float.POSITIVE_INFINITY))
        repeat(10) { engine.shape(fixAt(32.0, 34.0), 1.0, 5f, 5.0).let { assertValid(it.lat, it.lon) } }
    }

    @Test
    fun offsetsStayInRangeAtTheEdgesOfTheMap() {
        Geo.offset(GeoPoint(0.0, 179.99999), 20.0, 0.0).let { assertValid(it.lat, it.lon) }
        Geo.offset(GeoPoint(90.0, 0.0), 5.0, 5.0).let { assertValid(it.lat, it.lon) }
    }

    @Test
    fun aLongStraightLineHasAReasonableNumberOfPoints() {
        val size = Route.straight(telAviv, GeoPoint(40.7, -74.0)).points.size
        assertTrue("$size points", size <= 20_000)
    }

    @Test
    fun aRouteToTheOppositeSideOfTheGlobeHasTheRightLength() {
        assertEquals(20_015_000.0, Route.straight(GeoPoint(0.0, 0.0), GeoPoint(0.0, 180.0)).lengthMeters, 10_000.0)
    }

    @Test
    fun elevationsThatAreNotFiniteAreIgnored() {
        for (ele in listOf("NaN", "1e999")) {
            val altitude = GpxParser.parse(gpx(ele = ele)).points.first().altitude
            assertTrue("$ele -> $altitude", altitude == null || altitude.isFinite())
        }
    }

    @Test
    fun theRouteIsNotNamedAfterTheAuthorOfTheFile() {
        val text = gpx(name = "<name>My track</name>", metadata = "<metadata><author><name>John Doe</name></author></metadata>")
        assertEquals("My track", GpxParser.parse(text).name)
    }

    /** Copying from a Hebrew or Arabic page often brings invisible direction marks along. */
    @Test
    fun aDoctypeIsRefused() {
        // A "billion laughs" file is tiny on disk and expands to gigabytes when entities are expanded.
        val bomb = "<?xml version='1.0'?><!DOCTYPE gpx [<!ENTITY a 'aaaaaaaaaa'><!ENTITY b '&a;&a;&a;&a;&a;&a;&a;&a;&a;&a;'>]>" +
            gpx(name = "<name>&b;</name>")
        for (parse in listOf({ GpxParser.parse(bomb) }, { GpxParser.parse(bomb.byteInputStream()) })) {
            try {
                parse()
                fail("accepted a DOCTYPE")
            } catch (expected: GpxException) {
            }
        }
    }

    @Test
    fun theFileNameIsUsedWhenTheTrackHasNone() {
        val text = gpx(metadata = "<metadata><author><name>John Doe</name></author><name>Saturday ride</name></metadata>")
        assertEquals("Saturday ride", GpxParser.parse(text).name)
        assertEquals("Saturday ride", GpxParser.parse(gpx(name = "<name>Track</name>", metadata = "<metadata><name>Saturday ride</name></metadata>")).name)
    }

    @Test
    fun aStraightLineKeepsItsEndsAndHeight() {
        val a = GeoPoint(32.07, 34.78, 10.0)
        val b = GeoPoint(32.08, 34.79, 30.0)
        val points = Route.straight(a, b).points
        assertEquals(b, points.last())
        assertEquals(a.lat, points.first().lat, 1e-12)
        assertEquals(20.0, points[points.size / 2].altitude!!, 1.0)
        assertEquals(Geo.distance(a, b), Route.straight(a, b).lengthMeters, 0.01)
    }

    @Test
    fun invisibleCharactersInPastedCoordinatesAreIgnored() {
        for (text in listOf("\u200f32.07, 34.78", "\u200e32.07, 34.78\u200e", "32.07,\u00a034.78")) assertNotNull(Coordinates.parse(text))
    }
}
