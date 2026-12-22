package io.github.amitmi1.gpsdrivesim.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GpxWriterTest {
    @Test
    fun exportedRouteReadsBackToTheSamePointsWithElevation() {
        val points = listOf(
            GeoPoint(32.0700123, 34.7800456, 12.5),
            GeoPoint(32.0712, 34.7811, 14.25),
            GeoPoint(32.0730, 34.7790, null),
            GeoPoint(-33.8688, 151.2093, -3.0),
        )
        val back = GpxParser.parse(GpxWriter.toString("Tel Aviv <test> & \"more\"", points))
        assertEquals("Tel Aviv <test> & \"more\"", back.name)
        assertEquals(GpxTrack.Source.Track, back.source)
        assertEquals(points.size, back.points.size)
        points.zip(back.points).forEach { (a, b) ->
            assertEquals(a.lat, b.lat, 1e-7)
            assertEquals(a.lon, b.lon, 1e-7)
            if (a.altitude == null) assertNull(b.altitude) else assertEquals(a.altitude!!, b.altitude!!, 0.01)
        }
    }

    @Test
    fun aRouteFromTheSimulatorSurvivesTheRoundTrip() {
        val route = Route.straight(GeoPoint(32.07, 34.78), GeoPoint(32.09, 34.80))
        val back = GpxParser.parse(GpxWriter.toString("Straight", route.points))
        assertEquals(route.lengthMeters, Route(back.points).lengthMeters, 0.05)
    }

    @Test
    fun controlCharactersAreDroppedAndFileNamesAreSafe() {
        val back = GpxParser.parse(GpxWriter.toString("a\u0001b", listOf(GeoPoint(1.0, 2.0), GeoPoint(1.1, 2.1))))
        assertEquals("ab", back.name)
        assertEquals("Savidor Station Ben Gurion Airport.gpx", GpxWriter.fileName("Savidor Station → Ben Gurion Airport"))
        assertEquals("route.gpx", GpxWriter.fileName("/../"))
    }
}
