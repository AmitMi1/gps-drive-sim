package io.github.amitmi1.gpsdrivesim.core

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.InputStream
import java.io.StringReader
import javax.xml.parsers.SAXParserFactory

/** Points read from a GPX file, in order, with elevation when the file has it. */
data class GpxTrack(val name: String?, val points: List<GeoPoint>, val source: Source) {
    enum class Source { Track, Route, Waypoints }
}

class GpxException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Reads GPX 1.0/1.1. Uses track points (all segments of all tracks, in order) when present,
 * otherwise route points, otherwise waypoints. Timestamps are ignored: the drive is re-timed by
 * the speed profile.
 *
 * Uses the SAX parser that ships with both the JVM and Android. DTDs and external entities are
 * refused, so a crafted file cannot read local files or reach the network.
 */
object GpxParser {

    @Throws(GpxException::class)
    fun parse(input: InputStream): GpxTrack = parse(InputSource(input))

    @Throws(GpxException::class)
    fun parse(text: String): GpxTrack = parse(InputSource(StringReader(text)))

    private fun parse(source: InputSource): GpxTrack {
        val handler = Handler()
        try {
            val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = true }
            trySetFeature(factory, "http://apache.org/xml/features/disallow-doctype-decl", true)
            trySetFeature(factory, "http://xml.org/sax/features/external-general-entities", false)
            trySetFeature(factory, "http://xml.org/sax/features/external-parameter-entities", false)
            val reader = factory.newSAXParser().xmlReader
            reader.contentHandler = handler
            reader.errorHandler = handler
            // Backstop for parsers that ignore the features above: never resolve anything external.
            reader.setEntityResolver { _, _ -> throw SAXException("External entities are not allowed in GPX files") }
            reader.parse(source)
        } catch (e: SAXException) {
            throw GpxException("Not a valid GPX file: ${e.message}", e)
        } catch (e: java.io.IOException) {
            throw GpxException("Could not read the file: ${e.message}", e)
        }

        if (!handler.sawGpxRoot) throw GpxException("Not a GPX file (no <gpx> element).")
        val (points, kind) = when {
            handler.trackPoints.size >= 2 -> handler.trackPoints to GpxTrack.Source.Track
            handler.routePoints.size >= 2 -> handler.routePoints to GpxTrack.Source.Route
            handler.waypoints.size >= 2 -> handler.waypoints to GpxTrack.Source.Waypoints
            else -> throw GpxException("The GPX file has fewer than two points to drive along.")
        }
        return GpxTrack(handler.name, points, kind)
    }

    private fun trySetFeature(factory: SAXParserFactory, name: String, value: Boolean) {
        try {
            factory.setFeature(name, value)
        } catch (e: Exception) {
            // Not supported by this parser; the entity resolver still blocks external access.
        }
    }

    private class Handler : DefaultHandler() {
        val trackPoints = ArrayList<GeoPoint>()
        val routePoints = ArrayList<GeoPoint>()
        val waypoints = ArrayList<GeoPoint>()
        var name: String? = null
        var sawGpxRoot = false

        private var depth = 0
        private var pointKind: String? = null
        private var lat = 0.0
        private var lon = 0.0
        private var ele: Double? = null
        private val text = StringBuilder()
        private var capturing: String? = null

        override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
            val tag = tagName(localName, qName)
            depth++
            if (depth == 1) {
                sawGpxRoot = tag == "gpx"
                if (!sawGpxRoot) throw SAXException("root element is <$tag>, expected <gpx>")
            }
            when (tag) {
                "trkpt", "rtept", "wpt" -> {
                    val la = attributes.getValue("lat")?.trim()?.toDoubleOrNull()
                    val lo = attributes.getValue("lon")?.trim()?.toDoubleOrNull()
                    if (la == null || lo == null || la !in -90.0..90.0 || lo !in -180.0..180.0) {
                        throw SAXException("<$tag> with missing or invalid lat/lon")
                    }
                    pointKind = tag
                    lat = la
                    lon = lo
                    ele = null
                }
                "ele" -> if (pointKind != null) startCapture(tag)
                // First <name> of the file (metadata, track or route) names the drive; point names are ignored.
                "name" -> if (pointKind == null && name == null) startCapture(tag)
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (capturing != null) text.appendRange(ch, start, start + length)
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            val tag = tagName(localName, qName)
            depth--
            when (tag) {
                "ele" -> if (capturing == "ele") ele = text.toString().trim().toDoubleOrNull().also { capturing = null }
                "name" -> if (capturing == "name") {
                    name = text.toString().trim().ifEmpty { null }
                    capturing = null
                }
                "trkpt", "rtept", "wpt" -> {
                    val p = GeoPoint(lat, lon, ele)
                    when (tag) {
                        "trkpt" -> trackPoints.add(p)
                        "rtept" -> routePoints.add(p)
                        else -> waypoints.add(p)
                    }
                    pointKind = null
                }
            }
        }

        override fun fatalError(e: org.xml.sax.SAXParseException) = throw e

        private fun startCapture(tag: String) {
            capturing = tag
            text.setLength(0)
        }

        private fun tagName(localName: String?, qName: String?): String =
            (localName?.takeIf { it.isNotEmpty() } ?: qName.orEmpty().substringAfter(':'))
    }
}
