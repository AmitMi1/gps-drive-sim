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

    /** Largest file read; real tracks are far smaller. Beyond it the file is refused, not read into memory. */
    const val MAX_BYTES = 50L * 1024 * 1024
    /** Most points taken from one file (all kinds together). */
    const val MAX_POINTS = 200_000
    /** Longest text kept from one element (a name or an elevation). */
    private const val MAX_TEXT = 500

    @Throws(GpxException::class)
    fun parse(input: InputStream): GpxTrack {
        val stream = java.io.BufferedInputStream(LimitedStream(input, MAX_BYTES), PROLOG_BYTES)
        stream.mark(PROLOG_BYTES)
        val head = ByteArray(PROLOG_BYTES)
        var n = 0
        while (n < head.size) {
            val r = try { stream.read(head, n, head.size - n) } catch (e: java.io.IOException) { break }
            if (r < 0) break
            n += r
        }
        // UTF-8 and ASCII; other encodings are caught by the lexical handler.
        refuseDoctype(String(head, 0, n, Charsets.ISO_8859_1))
        stream.reset()
        return parse(InputSource(stream))
    }

    @Throws(GpxException::class)
    fun parse(text: String): GpxTrack {
        refuseDoctype(text.take(PROLOG_BYTES))
        return parse(InputSource(StringReader(text)))
    }

    /** How much of the start of a file is checked for a DOCTYPE (it must come before the root element). */
    private const val PROLOG_BYTES = 64 * 1024
    private val doctype = Regex("""<!\s*(DOCTYPE|ENTITY)""", RegexOption.IGNORE_CASE)
    private const val DOCTYPE_MESSAGE = "Not a valid GPX file: a DOCTYPE is not allowed in GPX files."

    private fun refuseDoctype(prolog: String) {
        val root = prolog.indexOf("<gpx").let { if (it < 0) prolog.length else it }
        if (doctype.containsMatchIn(prolog.substring(0, root))) throw GpxException(DOCTYPE_MESSAGE)
    }

    private object NoDoctype : org.xml.sax.ext.DefaultHandler2() {
        override fun startDTD(name: String?, publicId: String?, systemId: String?) =
            throw SAXException("a DOCTYPE is not allowed in GPX files")
    }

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
            // GPX never needs a DOCTYPE, and one can declare entities that expand to gigabytes from a tiny
            // file. Refuse it however the parser treats the feature above.
            try {
                reader.setProperty("http://xml.org/sax/properties/lexical-handler", NoDoctype)
            } catch (e: Exception) {
                // Not supported; the text check below still applies.
            }
            reader.parse(source)
        } catch (e: SAXException) {
            throw GpxException("Not a valid GPX file: ${e.message}", e)
        } catch (e: java.io.IOException) {
            if (e is TooLargeException) throw GpxException("The file is too large (over ${MAX_BYTES / 1024 / 1024} MB) for a GPX track.", e)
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
        val name: String? get() = metadataName ?: trackName
        private var trackName: String? = null
        private var metadataName: String? = null
        var sawGpxRoot = false
        /** Open elements, innermost last. */
        private val open = ArrayList<String>()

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
            val parent = open.lastOrNull()
            open.add(tag)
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
                    if (trackPoints.size + routePoints.size + waypoints.size >= MAX_POINTS) {
                        throw SAXException("more than $MAX_POINTS points; split the track into shorter files")
                    }
                    pointKind = tag
                    lat = la
                    lon = lo
                    ele = null
                }
                "ele" -> if (pointKind != null) startCapture(tag)
                // The file's own name (<metadata>, or <gpx> in GPX 1.0) names the drive, else the first
                // track's or route's. Names of authors, copyright holders, links and points are ignored.
                "name" -> if (pointKind == null) {
                    val fileLevel = parent == "metadata" || parent == "gpx"
                    when {
                        fileLevel && metadataName == null -> startCapture("metadataName")
                        (parent == "trk" || parent == "rte") && trackName == null -> startCapture("trackName")
                    }
                }
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (capturing != null && text.length < MAX_TEXT) {
                text.appendRange(ch, start, start + minOf(length, MAX_TEXT - text.length))
            }
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            val tag = tagName(localName, qName)
            depth--
            if (open.isNotEmpty()) open.removeAt(open.size - 1)
            when (tag) {
                // NaN, Infinity or 1e999 is no elevation: the point is kept without one.
                "ele" -> if (capturing == "ele") {
                    ele = text.toString().trim().toDoubleOrNull()?.takeIf { it.isFinite() }
                    capturing = null
                }
                "name" -> when (capturing) {
                    "trackName" -> { trackName = text.toString().trim().ifEmpty { null }; capturing = null }
                    "metadataName" -> { metadataName = text.toString().trim().ifEmpty { null }; capturing = null }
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

private class TooLargeException : java.io.IOException("file too large")

/** Reads [input] but fails once more than [max] bytes have come through. */
private class LimitedStream(private val input: InputStream, private val max: Long) : java.io.FilterInputStream(input) {
    private var count = 0L

    override fun read(): Int {
        val b = super.read()
        if (b >= 0) add(1)
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val n = super.read(b, off, len)
        if (n > 0) add(n.toLong())
        return n
    }

    private fun add(n: Long) {
        count += n
        if (count > max) throw TooLargeException()
    }
}
