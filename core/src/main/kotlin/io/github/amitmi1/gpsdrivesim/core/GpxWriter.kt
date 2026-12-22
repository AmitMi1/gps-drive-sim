package io.github.amitmi1.gpsdrivesim.core

import java.io.Writer
import java.util.Locale

/**
 * Writes a route as a GPX 1.1 track: one track, one segment, a point per route point, with its
 * elevation when known. [GpxParser] reads it back to the same points.
 */
object GpxWriter {
    fun write(name: String, points: List<GeoPoint>, out: Writer, creator: String = "GPS Drive Sim") {
        out.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        out.write("<gpx version=\"1.1\" creator=\"${escape(creator)}\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        out.write("  <metadata><name>${escape(name)}</name></metadata>\n")
        out.write("  <trk>\n    <name>${escape(name)}</name>\n    <trkseg>\n")
        for (p in points) {
            out.write(String.format(Locale.ROOT, "      <trkpt lat=\"%.7f\" lon=\"%.7f\"", p.lat, p.lon))
            if (p.altitude != null) {
                out.write(String.format(Locale.ROOT, "><ele>%.2f</ele></trkpt>\n", p.altitude))
            } else {
                out.write("/>\n")
            }
        }
        out.write("    </trkseg>\n  </trk>\n</gpx>\n")
    }

    fun toString(name: String, points: List<GeoPoint>): String =
        java.io.StringWriter().also { write(name, points, it) }.toString()

    /** A file name from the route name: letters, digits, spaces, dashes; never empty. */
    fun fileName(name: String): String {
        val base = name.map { if (it.isLetterOrDigit() || it == ' ' || it == '-' || it == '_') it else ' ' }
            .joinToString("").trim().replace(Regex("\\s+"), " ").take(60).trim()
        return (base.ifEmpty { "route" }) + ".gpx"
    }

    private fun escape(s: String): String = buildString {
        for (c in s) when {
            c == '&' -> append("&amp;")
            c == '<' -> append("&lt;")
            c == '>' -> append("&gt;")
            c == '"' -> append("&quot;")
            c == '\'' -> append("&apos;")
            // Characters XML 1.0 cannot carry at all are dropped.
            c.code < 0x20 && c != '\t' && c != '\n' && c != '\r' -> Unit
            else -> append(c)
        }
    }
}
