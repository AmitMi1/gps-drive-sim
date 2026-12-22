package io.github.amitmi1.gpsdrivesim.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GpxParserTest {
    @Test
    fun hugeFilesAndTooManyPointsAreRefusedWithoutReadingThemIntoMemory() {
        // A stream that never ends: refused at the size limit, not read until memory runs out.
        val endless = object : java.io.InputStream() {
            private val head = "<gpx><name>".toByteArray()
            private var i = 0
            override fun read(): Int = if (i < head.size) head[i++].toInt() else 'a'.code
        }
        val big = assertThrows(GpxException::class.java) { GpxParser.parse(endless) }
        assertTrue(big.message, big.message!!.contains("too large"))

        val many = buildString {
            append("<gpx><trk><trkseg>")
            repeat(GpxParser.MAX_POINTS + 1) { append("<trkpt lat=\"32.0\" lon=\"34.0\"/>") }
            append("</trkseg></trk></gpx>")
        }
        val e = assertThrows(GpxException::class.java) { GpxParser.parse(many.byteInputStream()) }
        assertTrue(e.message, e.message!!.contains("points"))
    }

    @Test
    fun aVeryLongNameIsCut() {
        val gpx = "<gpx><name>" + "x".repeat(100_000) + "</name><trk><trkseg>" +
            "<trkpt lat=\"32.0\" lon=\"34.0\"/><trkpt lat=\"32.01\" lon=\"34.0\"/></trkseg></trk></gpx>"
        assertTrue(GpxParser.parse(gpx.byteInputStream()).name!!.length <= 500)
    }

    @Test
    fun readsAllTrackSegmentsInOrderWithElevation() {
        val gpx = """<?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1" creator="test" xmlns="http://www.topografix.com/GPX/1/1">
              <metadata><name>Morning drive</name></metadata>
              <wpt lat="1" lon="1"><name>ignored waypoint</name></wpt>
              <trk><name>Track name</name>
                <trkseg>
                  <trkpt lat="32.0700" lon="34.7800"><ele>12.5</ele><time>2026-01-01T08:00:00Z</time></trkpt>
                  <trkpt lat="32.0710" lon="34.7805"><ele>13.0</ele></trkpt>
                </trkseg>
                <trkseg>
                  <trkpt lat="32.0720" lon="34.7810"/>
                </trkseg>
              </trk>
            </gpx>"""
        val track = GpxParser.parse(gpx)
        assertEquals(GpxTrack.Source.Track, track.source)
        assertEquals("Morning drive", track.name)
        assertEquals(3, track.points.size)
        assertEquals(32.0700, track.points[0].lat, 1e-9)
        assertEquals(12.5, track.points[0].altitude!!, 1e-9)
        assertEquals(13.0, track.points[1].altitude!!, 1e-9)
        assertNull(track.points[2].altitude)
    }

    @Test
    fun fallsBackToRoutePointsThenWaypoints() {
        val rte = GpxParser.parse("""<gpx version="1.1"><rte><rtept lat="1.0" lon="2.0"/><rtept lat="1.1" lon="2.1"/></rte></gpx>""")
        assertEquals(GpxTrack.Source.Route, rte.source)
        assertEquals(2, rte.points.size)

        val wpt = GpxParser.parse("""<gpx version="1.0"><wpt lat="1.0" lon="2.0"/><wpt lat="1.1" lon="2.1"/></gpx>""")
        assertEquals(GpxTrack.Source.Waypoints, wpt.source)
    }

    @Test
    fun acceptsPrefixedNamespaces() {
        val gpx = """<g:gpx xmlns:g="http://www.topografix.com/GPX/1/1"><g:trk><g:trkseg>
            <g:trkpt lat="1.0" lon="2.0"/><g:trkpt lat="1.1" lon="2.1"/></g:trkseg></g:trk></g:gpx>"""
        assertEquals(2, GpxParser.parse(gpx).points.size)
    }

    @Test
    fun rejectsFilesThatAreNotUsableGpx() {
        val notGpx = assertThrows(GpxException::class.java) { GpxParser.parse("<kml><Placemark/></kml>") }
        assertTrue(notGpx.message!!.contains("gpx"))
        val onePoint = assertThrows(GpxException::class.java) {
            GpxParser.parse("""<gpx><trk><trkseg><trkpt lat="1" lon="2"/></trkseg></trk></gpx>""")
        }
        assertTrue(onePoint.message!!.contains("fewer than two"))
        assertThrows(GpxException::class.java) { GpxParser.parse("""<gpx><trk><trkseg><trkpt lat="x" lon="2"/>""") }
        assertThrows(GpxException::class.java) { GpxParser.parse("""<gpx><trk><trkseg><trkpt lat="95" lon="2"/></trkseg></trk></gpx>""") }
        assertThrows(GpxException::class.java) { GpxParser.parse("not xml at all") }
    }

    @Test
    fun refusesExternalEntities() {
        val xxe = """<?xml version="1.0"?>
            <!DOCTYPE gpx [<!ENTITY secret SYSTEM "file:///etc/passwd">]>
            <gpx><metadata><name>&secret;</name></metadata>
            <trk><trkseg><trkpt lat="1" lon="2"/><trkpt lat="1.1" lon="2.1"/></trkseg></trk></gpx>"""
        assertThrows(GpxException::class.java) { GpxParser.parse(xxe) }
    }
}
